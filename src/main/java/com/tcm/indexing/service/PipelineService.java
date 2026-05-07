package com.tcm.indexing.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tcm.indexing.entity.Chapter;
import com.tcm.indexing.repository.AnnotationRepository;
import com.tcm.indexing.repository.ChapterRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.io.File;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@Slf4j
@Service
public class PipelineService {

    private final ChapterRepository chapterRepository;
    private final AnnotationRepository annotationRepository;
    private final ChapterService chapterService;
    private final ArkService arkService;
    private final PipelineWriteService pipelineWriteService;
    private final ObjectMapper objectMapper;
    private final Executor pipelineExecutor;

    public PipelineService(ChapterRepository chapterRepository,
                           AnnotationRepository annotationRepository,
                           ChapterService chapterService,
                           ArkService arkService,
                           PipelineWriteService pipelineWriteService,
                           ObjectMapper objectMapper,
                           @Qualifier("pipelineExecutor") Executor pipelineExecutor) {
        this.chapterRepository = chapterRepository;
        this.annotationRepository = annotationRepository;
        this.chapterService = chapterService;
        this.arkService = arkService;
        this.pipelineWriteService = pipelineWriteService;
        this.objectMapper = objectMapper;
        this.pipelineExecutor = pipelineExecutor;
    }

    /**
     * 第1步：批量OCR识别
     */
    public Map<String, Object> step1BatchOcr(Long bookId, Long scopeVolumeId, boolean onlyEmpty) {
        List<Chapter> allChapters = chapterRepository.findByBookIdOrderByOrderNumAsc(bookId);
        if (allChapters.isEmpty()) {
            throw new IllegalStateException("该书籍没有章节");
        }

        // 收集目标页面
        List<Chapter> targetPages = collectTargetPages(allChapters, scopeVolumeId, 3);

        if (onlyEmpty) {
            targetPages = targetPages.stream()
                    .filter(c -> (c.getSimplifiedContent() == null || c.getSimplifiedContent().isEmpty())
                            && (c.getContent() == null || c.getContent().isEmpty()))
                    .collect(Collectors.toList());
        }

        if (targetPages.isEmpty()) {
            Map<String, Object> result = new HashMap<>();
            result.put("processed_count", 0);
            result.put("total_count", 0);
            result.put("failed_count", 0);
            result.put("failed_chapters", new ArrayList<>());
            return result;
        }

        AtomicInteger processedCount = new AtomicInteger();
        List<Long> failedChapters = Collections.synchronizedList(new ArrayList<>());

        String systemPrompt = "你是一个中医古籍页面结构化识别助手。请识别图片中的古籍文字，并返回严格 JSON 对象，不要输出解释，不要输出 Markdown 代码块。\n" +
                "输出格式：\n" +
                "{\n" +
                "  \"text\": \"转换为简体并补全标点后的正文\",\n" +
                "  \"title_candidate\": \"如果该页明显是目录/章节标题页，则填写最可能的标题，否则为空字符串\",\n" +
                "  \"heading_keywords\": [\"标题关键词1\", \"标题关键词2\"],\n" +
                "  \"is_heading_candidate\": true\n" +
                "}\n" +
                "要求：\n" +
                "1. text 保留原有段落换行，并将繁体转换为简体、补全中文标点；\n" +
                "2. 只有当该页明显像卷/篇/章/节/目录页或标题页时，is_heading_candidate 才设为 true；\n" +
                "3. title_candidate 和 heading_keywords 只保留标题关键信息，不要抄整页正文；\n" +
                "4. 如果无法判断标题信息，title_candidate 返回空字符串，heading_keywords 返回空数组，is_heading_candidate 返回 false。";

        List<CompletableFuture<Void>> futures = targetPages.stream()
                .map(chapter -> CompletableFuture.runAsync(() -> {
                    try {
                        String imagePath = chapterService.getImageFilePath(chapter);
                        if (imagePath == null || !new File(imagePath).exists()) {
                            log.warn("图片不存在: {}", imagePath);
                            failedChapters.add(chapter.getId());
                            return;
                        }

                        String result = arkService.callImageOcr(imagePath, systemPrompt);
                        if (result == null || result.isEmpty()) {
                            failedChapters.add(chapter.getId());
                            log.error("章节 {} OCR 失败：空输出", chapter.getId());
                            return;
                        }

                        Map<String, Object> extraction = parseOcrExtraction(result);
                        String normalizedText = stringValue(extraction.get("text"));
                        String titleCandidate = stringValue(extraction.get("title_candidate"));
                        @SuppressWarnings("unchecked")
                        List<String> headingKeywords = (List<String>) extraction.get("heading_keywords");
                        boolean headingCandidate = Boolean.TRUE.equals(extraction.get("is_heading_candidate"));

                        pipelineWriteService.saveOcrExtraction(
                                chapter.getId(),
                                normalizedText,
                                titleCandidate,
                                headingKeywords,
                                headingCandidate
                        );
                        processedCount.incrementAndGet();
                    } catch (Exception e) {
                        failedChapters.add(chapter.getId());
                        log.error("章节 {} 处理失败: {}", chapter.getId(), e.getMessage());
                    }
                }, pipelineExecutor))
                .collect(Collectors.toList());

        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

        Map<String, Object> result = new HashMap<>();
        result.put("processed_count", processedCount.get());
        result.put("total_count", targetPages.size());
        result.put("failed_count", failedChapters.size());
        result.put("failed_chapters", new ArrayList<>(failedChapters));
        return result;
    }

    /**
     * 第2步：构建层级结构
     */
    public Map<String, Object> step2BuildHierarchy(Long bookId, Long scopeVolumeId) {
        List<Chapter> allChapters = chapterRepository.findByBookIdOrderByOrderNumAsc(bookId);
        if (allChapters.isEmpty()) {
            throw new IllegalStateException("该书籍没有章节");
        }

        // 选择处理范围
        List<Chapter> chapters = allChapters;
        Chapter scopedVolume = null;

        if (scopeVolumeId != null) {
            scopedVolume = allChapters.stream()
                    .filter(c -> c.getId().equals(scopeVolumeId))
                    .findFirst().orElse(null);

            Set<Long> selectedIds = collectDescendantIds(allChapters, scopeVolumeId);
            chapters = allChapters.stream()
                    .filter(c -> selectedIds.contains(c.getId()))
                    .collect(Collectors.toList());
        }

        String candidateSummary = buildHierarchyCandidateSummary(chapters);
        if (candidateSummary.isBlank()) {
            Map<String, Object> result = new HashMap<>();
            result.put("titles", 0);
            result.put("candidate_pages", 0);
            return result;
        }

        String tocPrompt = "你是一个古籍目录结构分析专家。下面给出整本书按页整理后的目录候选摘要，每一行都带有页面 ID、页码，以及 OCR 阶段抽取出的标题候选和关键词。\n" +
                "请基于这些候选信息判断真正的目录/章节页，并返回严格 JSON 数组，不要输出解释，不要输出 Markdown 代码块。\n" +
                "返回格式：[{\"id\": 页面ID, \"page_no\": 页码, \"level\": 层级数字, \"title\": \"标题文本\"}, ...]\n" +
                "要求：\n" +
                "1. 只保留真正出现新标题的页面；\n" +
                "2. level 从 1 开始，表示目录层级深度；\n" +
                "3. title 只保留标题本身，不要带额外说明；\n" +
                "4. 如果某页只是正文续页，不要返回；\n" +
                "5. 如果当前输入只是整本书的候选摘要，请只根据摘要内容判断，不要猜测不存在的信息。";

        List<Map<String, Object>> tocList = new ArrayList<>();
        try {
            String response = arkService.callTextApi(tocPrompt, candidateSummary);
            tocList = deduplicateTocItems(parseJsonArray(response));
        } catch (Exception e) {
            log.error("解析目录结构失败: {}", e.getMessage());
        }

        if (!tocList.isEmpty()) {
            // 重置所有页面
            for (Chapter ch : chapters) {
                ch.setParent(null);
                ch.setLevel(99);
            }

            Map<Long, Chapter> chapterById = chapters.stream()
                    .collect(Collectors.toMap(Chapter::getId, c -> c, (a, b) -> a));

            // 构建ID到标题的映射
            Map<Long, Map<String, Object>> titleMap = new HashMap<>();
            for (Map<String, Object> item : tocList) {
                Long id = ((Number) item.get("id")).longValue();
                titleMap.put(id, item);
            }

            // 遍历所有页面，重建树结构
            Deque<long[]> parentStack = new ArrayDeque<>(); // [level, chapterId]
            if (scopedVolume != null) {
                int baseLevel = scopedVolume.getLevel() != null ? scopedVolume.getLevel() : 1;
                parentStack.push(new long[]{baseLevel, scopedVolume.getId()});
            }

            for (Chapter ch : chapters) {
                if (titleMap.containsKey(ch.getId())) {
                    Map<String, Object> item = titleMap.get(ch.getId());
                    int rawLevel = ((Number) item.get("level")).intValue();
                    String title = (String) item.get("title");

                    int currentLevel = scopedVolume != null ?
                            (scopedVolume.getLevel() != null ? scopedVolume.getLevel() : 1) + rawLevel : rawLevel;

                    ch.setLevel(currentLevel);
                    if (title != null && !title.isEmpty()) {
                        ch.setTitle(title);
                    }

                    // 维护栈
                    while (!parentStack.isEmpty() && parentStack.peek()[0] >= currentLevel) {
                        parentStack.pop();
                    }

                    if (!parentStack.isEmpty()) {
                        Long parentId = parentStack.peek()[1];
                        ch.setParent(chapterById.get(parentId));
                    } else {
                        ch.setParent(null);
                    }

                    parentStack.push(new long[]{currentLevel, ch.getId()});
                } else {
                    // 普通正文页
                    if (!parentStack.isEmpty()) {
                        Long parentId = parentStack.peek()[1];
                        ch.setParent(chapterById.get(parentId));
                        ch.setLevel((int) parentStack.peek()[0] + 1);
                    } else {
                        ch.setParent(null);
                        ch.setLevel(1);
                    }
                }
            }

            refreshPageRanges(chapters);
            pipelineWriteService.saveHierarchy(chapters);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("titles", tocList.size());
        result.put("candidate_pages", chapters.stream().filter(this::hasHeadingSignal).count());
        return result;
    }

    /**
     * 第3步：页级Top3关键词提取
     */
    public Map<String, Object> step3Top3Keywords(Long bookId, Long scopeVolumeId, boolean onlyEmpty) {
        List<Chapter> allChapters = chapterRepository.findByBookIdOrderByOrderNumAsc(bookId);
        if (allChapters.isEmpty()) {
            throw new IllegalStateException("该书籍没有章节");
        }

        // 收集目标页面（level=3）
        List<Chapter> targetPages = collectTargetPages(allChapters, scopeVolumeId, 3);

        if (onlyEmpty) {
            List<Long> pageIds = targetPages.stream().map(Chapter::getId).collect(Collectors.toList());
            List<Long> pagesWithKw = annotationRepository.findChapterIdsWithAnnotationType(pageIds, "页关键词");
            Set<Long> pagesWithKwSet = new HashSet<>(pagesWithKw);
            targetPages = targetPages.stream()
                    .filter(p -> !pagesWithKwSet.contains(p.getId()))
                    .collect(Collectors.toList());
        }

        // 构建父级映射
        Map<Long, Chapter> idToChapter = allChapters.stream()
                .collect(Collectors.toMap(Chapter::getId, c -> c));

        String systemPrompt = "你是一个中医古籍页面内容总结助手。请从提供的页面文本中抽取3个关键词（或短语），用以概括该页主要内容与所属的卷/章语义。" +
                "要求：\n" +
                "1) 输出严格JSON：{\"keywords\":[\"K1\",\"K2\",\"K3\"]}；按重要度排序。\n" +
                "2) 结合卷/章标题，但关键词需来自该页文本语义。";

        AtomicInteger processed = new AtomicInteger();
        AtomicInteger annotationsCreated = new AtomicInteger();
        AtomicInteger keywordsCreated = new AtomicInteger();

        List<CompletableFuture<Void>> futures = targetPages.stream()
                .map(ch -> CompletableFuture.runAsync(() -> {
                    String text = ch.getSimplifiedContent() != null ? ch.getSimplifiedContent() : ch.getContent();
                    if (text == null || text.trim().isEmpty()) {
                        return;
                    }

                    Map<String, String> ancestors = getAncestorTitles(ch, idToChapter);
                    String pageText = text.length() > 2000 ? text.substring(0, 2000) : text;

                    String userContent = String.format("卷: %s\n章: %s\n页面ID: %d\n\n页面文本:\n%s",
                            ancestors.get("volume"), ancestors.get("chapter"), ch.getId(), pageText);

                    try {
                        String response = arkService.callTextApi(systemPrompt, userContent);
                        List<String> keywords = parseKeywords(response);
                        if (keywords.isEmpty()) {
                            return;
                        }

                        PipelineWriteService.KeywordUpdateStats stats =
                                pipelineWriteService.replacePageKeywords(ch.getId(), keywords);
                        processed.incrementAndGet();
                        annotationsCreated.addAndGet(stats.getAnnotationsCreated());
                        keywordsCreated.addAndGet(stats.getKeywordsCreated());
                    } catch (Exception e) {
                        log.error("页 {} 关键词提取失败: {}", ch.getId(), e.getMessage());
                    }
                }, pipelineExecutor))
                .collect(Collectors.toList());

        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

        Map<String, Object> result = new HashMap<>();
        result.put("processed_pages", processed.get());
        result.put("total_pages", targetPages.size());
        result.put("annotations_created", annotationsCreated.get());
        result.put("keywords_created", keywordsCreated.get());
        return result;
    }

    /**
     * 单页Top3关键词提取
     */
    public List<String> extractTop3Keywords(Long chapterId) {
        Chapter ch = chapterRepository.findById(chapterId).orElseThrow();
        String text = ch.getSimplifiedContent() != null ? ch.getSimplifiedContent() : ch.getContent();
        if (text == null || text.trim().isEmpty()) {
            throw new IllegalStateException("该页暂无文本");
        }

        List<Chapter> allChapters = chapterRepository.findByBookIdOrderByOrderNumAsc(ch.getBookId());
        Map<Long, Chapter> idToChapter = allChapters.stream()
                .collect(Collectors.toMap(Chapter::getId, c -> c));

        Map<String, String> ancestors = getAncestorTitles(ch, idToChapter);
        String pageText = text.length() > 2000 ? text.substring(0, 2000) : text;

        String systemPrompt = "你是一个中医古籍页面内容总结助手。请从提供的页面文本中抽取3个关键词（或短语），用以概括该页主要内容与所属的卷/章语义。" +
                "要求：\n" +
                "1) 输出严格JSON：{\"keywords\":[\"K1\",\"K2\",\"K3\"]}；按重要度排序。\n" +
                "2) 结合卷/章标题，但关键词需来自该页文本语义。";

        String userContent = String.format("卷: %s\n章: %s\n页面ID: %d\n\n页面文本:\n%s",
                ancestors.get("volume"), ancestors.get("chapter"), ch.getId(), pageText);

        try {
            String response = arkService.callTextApi(systemPrompt, userContent);
            List<String> keywords = parseKeywords(response);

            if (!keywords.isEmpty()) {
                pipelineWriteService.replacePageKeywords(ch.getId(), keywords);
            }
            return keywords;
        } catch (Exception e) {
            throw new RuntimeException("关键词提取失败: " + e.getMessage());
        }
    }

    // ========== 辅助方法 ==========

    private List<Chapter> collectTargetPages(List<Chapter> allChapters, Long scopeVolumeId, Integer targetLevel) {
        if (scopeVolumeId == null) {
            return allChapters.stream()
                    .filter(c -> c.getLevel() != null && c.getLevel().equals(targetLevel) && c.getImagePath() != null)
                    .collect(Collectors.toList());
        }

        Set<Long> descendantIds = collectDescendantIds(allChapters, scopeVolumeId);
        return allChapters.stream()
                .filter(c -> descendantIds.contains(c.getId()))
                .filter(c -> c.getLevel() != null && c.getLevel().equals(targetLevel) && c.getImagePath() != null)
                .collect(Collectors.toList());
    }

    private Set<Long> collectDescendantIds(List<Chapter> allChapters, Long rootId) {
        Map<Long, List<Chapter>> childrenMap = new HashMap<>();
        for (Chapter c : allChapters) {
            childrenMap.computeIfAbsent(c.getParentId(), k -> new ArrayList<>()).add(c);
        }

        Set<Long> result = new HashSet<>();
        Deque<Long> stack = new ArrayDeque<>();
        stack.push(rootId);

        while (!stack.isEmpty()) {
            Long id = stack.pop();
            List<Chapter> children = childrenMap.get(id);
            if (children != null) {
                for (Chapter child : children) {
                    result.add(child.getId());
                    stack.push(child.getId());
                }
            }
        }
        return result;
    }

    private Map<String, String> getAncestorTitles(Chapter ch, Map<Long, Chapter> idToChapter) {
        Map<String, String> titles = new HashMap<>();
        titles.put("volume", "");
        titles.put("chapter", "");

        Chapter current = ch;
        int depth = 0;
        while (current != null && depth < 10) {
            Long parentId = current.getParentId();
            current = parentId != null ? idToChapter.get(parentId) : null;
            if (current == null) break;

            if (current.getLevel() != null && current.getLevel() == 1 && titles.get("volume").isEmpty()) {
                titles.put("volume", current.getTitle() != null ? current.getTitle() : "");
            } else if (current.getLevel() != null && current.getLevel() == 2 && titles.get("chapter").isEmpty()) {
                titles.put("chapter", current.getTitle() != null ? current.getTitle() : "");
            }
            depth++;
        }
        return titles;
    }

    private List<Map<String, Object>> parseJsonArray(String response) {
        try {
            int start = response.indexOf('[');
            int end = response.lastIndexOf(']') + 1;
            if (start >= 0 && end > start) {
                String json = response.substring(start, end);
                return objectMapper.readValue(json, new TypeReference<List<Map<String, Object>>>() {});
            }
        } catch (Exception e) {
            log.error("解析JSON数组失败: {}", e.getMessage());
        }
        return new ArrayList<>();
    }

    private Map<String, Object> parseOcrExtraction(String response) {
        Map<String, Object> result = new HashMap<>();
        result.put("text", response == null ? "" : response.trim());
        result.put("title_candidate", "");
        result.put("heading_keywords", new ArrayList<String>());
        result.put("is_heading_candidate", false);

        if (response == null || response.isBlank()) {
            return result;
        }

        try {
            int start = response.indexOf('{');
            int end = response.lastIndexOf('}') + 1;
            if (start >= 0 && end > start) {
                String json = response.substring(start, end);
                Map<String, Object> obj = objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});

                String text = stringValue(obj.get("text"));
                String titleCandidate = stringValue(obj.get("title_candidate"));
                List<String> headingKeywords = normalizeStringList(obj.get("heading_keywords"));
                boolean headingCandidate = toBoolean(obj.get("is_heading_candidate"))
                        || !titleCandidate.isBlank()
                        || !headingKeywords.isEmpty();

                result.put("text", text.isBlank() ? response.trim() : text.trim());
                result.put("title_candidate", titleCandidate.trim());
                result.put("heading_keywords", headingKeywords);
                result.put("is_heading_candidate", headingCandidate);
            }
        } catch (Exception e) {
            log.warn("OCR结构化解析失败，回退为纯文本模式: {}", e.getMessage());
        }

        return result;
    }

    private String buildHierarchyCandidateSummary(List<Chapter> chapters) {
        StringBuilder summary = new StringBuilder();
        List<Chapter> candidates = chapters.stream()
                .filter(this::hasHeadingSignal)
                .collect(Collectors.toList());

        if (candidates.isEmpty()) {
            candidates = chapters.stream()
                    .filter(ch -> !headingPreview(ch).isBlank())
                    .collect(Collectors.toList());
        }

        for (Chapter ch : candidates) {
            summary.append("[PAGE_START:")
                    .append(ch.getId())
                    .append("][PAGE_NO:")
                    .append(ch.getOrderNum() == null ? 0 : ch.getOrderNum())
                    .append("]\n")
                    .append("title_candidate=")
                    .append(safeSummaryValue(ch.getTitleCandidate()))
                    .append("\n")
                    .append("heading_keywords=")
                    .append(safeSummaryValue(ch.getHeadingKeywords()))
                    .append("\n")
                    .append("heading_candidate=")
                    .append(Boolean.TRUE.equals(ch.getHeadingCandidate()))
                    .append("\n")
                    .append("text_preview=")
                    .append(safeSummaryValue(headingPreview(ch)))
                    .append("\n\n");
        }

        return summary.toString();
    }

    private List<Map<String, Object>> deduplicateTocItems(List<Map<String, Object>> tocList) {
        Map<Long, Map<String, Object>> dedup = new LinkedHashMap<>();
        for (Map<String, Object> item : tocList) {
            Object idValue = item.get("id");
            if (!(idValue instanceof Number)) {
                continue;
            }
            Long id = ((Number) idValue).longValue();
            dedup.putIfAbsent(id, item);
        }
        return new ArrayList<>(dedup.values());
    }

    private void refreshPageRanges(List<Chapter> chapters) {
        Set<Long> ids = chapters.stream().map(Chapter::getId).collect(Collectors.toSet());
        Map<Long, List<Chapter>> childrenMap = new HashMap<>();
        for (Chapter ch : chapters) {
            childrenMap.computeIfAbsent(ch.getParentId(), k -> new ArrayList<>()).add(ch);
        }
        childrenMap.values().forEach(list ->
                list.sort(Comparator.comparing(Chapter::getOrderNum, Comparator.nullsLast(Integer::compareTo))));

        for (Chapter ch : chapters) {
            if (ch.getParentId() == null || !ids.contains(ch.getParentId())) {
                calculatePageRange(ch, childrenMap);
            }
        }
    }

    private int[] calculatePageRange(Chapter chapter, Map<Long, List<Chapter>> childrenMap) {
        int min = chapter.getOrderNum() != null ? chapter.getOrderNum() : Integer.MAX_VALUE;
        int max = chapter.getOrderNum() != null ? chapter.getOrderNum() : Integer.MIN_VALUE;

        for (Chapter child : childrenMap.getOrDefault(chapter.getId(), Collections.emptyList())) {
            int[] childRange = calculatePageRange(child, childrenMap);
            min = Math.min(min, childRange[0]);
            max = Math.max(max, childRange[1]);
        }

        if (min == Integer.MAX_VALUE) {
            min = chapter.getPageStart() != null ? chapter.getPageStart() : 0;
        }
        if (max == Integer.MIN_VALUE) {
            max = chapter.getPageEnd() != null ? chapter.getPageEnd() : min;
        }

        chapter.setPageStart(min);
        chapter.setPageEnd(max);
        return new int[]{min, max};
    }

    private boolean hasHeadingSignal(Chapter chapter) {
        return Boolean.TRUE.equals(chapter.getHeadingCandidate())
                || !stringValue(chapter.getTitleCandidate()).isBlank()
                || !stringValue(chapter.getHeadingKeywords()).isBlank();
    }

    private String headingPreview(Chapter chapter) {
        String text = stringValue(chapter.getSimplifiedContent());
        if (text.isBlank()) {
            text = stringValue(chapter.getContent());
        }
        if (text.isBlank()) {
            return "";
        }

        String[] lines = text.split("\\R");
        for (String line : lines) {
            String candidate = line.trim().replaceAll("\\s+", " ");
            if (!candidate.isBlank()) {
                return candidate.length() > 40 ? candidate.substring(0, 40) : candidate;
            }
        }
        return "";
    }

    private String safeSummaryValue(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return value.replace("\n", " ").replace("\r", " ").trim();
    }

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private boolean toBoolean(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String str) {
            return "true".equalsIgnoreCase(str.trim());
        }
        return false;
    }

    private List<String> normalizeStringList(Object value) {
        if (value instanceof List<?> rawList) {
            return rawList.stream()
                    .filter(Objects::nonNull)
                    .map(Object::toString)
                    .map(String::trim)
                    .filter(s -> !s.isBlank())
                    .distinct()
                    .limit(5)
                    .collect(Collectors.toList());
        }

        String text = stringValue(value);
        if (text.isBlank()) {
            return new ArrayList<>();
        }

        return Arrays.stream(text.split("[,，;；|、]"))
                .map(String::trim)
                .filter(s -> !s.isBlank())
                .distinct()
                .limit(5)
                .collect(Collectors.toList());
    }

    private List<String> parseKeywords(String response) {
        try {
            int start = response.indexOf('{');
            int end = response.lastIndexOf('}') + 1;
            if (start >= 0 && end > start) {
                String json = response.substring(start, end);
                Map<String, Object> obj = objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
                @SuppressWarnings("unchecked")
                List<String> keywords = (List<String>) obj.get("keywords");
                if (keywords != null) {
                    return keywords.stream()
                            .filter(k -> k != null && !k.trim().isEmpty())
                            .map(String::trim)
                            .limit(3)
                            .collect(Collectors.toList());
                }
            }
        } catch (Exception e) {
            log.error("解析关键词失败: {}", e.getMessage());
        }
        return new ArrayList<>();
    }
}

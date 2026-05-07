package com.tcm.indexing.controller;

import com.tcm.indexing.dto.ApiResponse;
import com.tcm.indexing.entity.Chapter;
import com.tcm.indexing.service.ArkService;
import com.tcm.indexing.service.ChapterService;
import com.tcm.indexing.service.PipelineWriteService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequiredArgsConstructor
public class ChapterController {

    private final ChapterService chapterService;
    private final ArkService arkService;
    private final PipelineWriteService pipelineWriteService;

    @GetMapping("/api/books/{bookId}/chapters")
    public ApiResponse<List<Map<String, Object>>> getChapters(@PathVariable Long bookId) {
        List<Map<String, Object>> tree = chapterService.buildChapterTree(bookId);
        return ApiResponse.success(tree);
    }

    @PostMapping("/api/chapters")
    public ApiResponse<Map<String, Object>> createChapter(@RequestBody Map<String, Object> request) {
        Long bookId = ((Number) request.get("book_id")).longValue();
        Long parentId = request.get("parent_id") != null ? ((Number) request.get("parent_id")).longValue() : null;
        String title = (String) request.get("title");
        Integer level = request.get("level") != null ? ((Number) request.get("level")).intValue() : 1;
        Integer orderNum = request.get("order_num") != null ? ((Number) request.get("order_num")).intValue() : 0;
        String content = (String) request.get("content");
        Integer pageStart = request.get("page_start") != null ? ((Number) request.get("page_start")).intValue() : null;
        Integer pageEnd = request.get("page_end") != null ? ((Number) request.get("page_end")).intValue() : null;
        String imagePath = (String) request.get("image_path");

        Chapter chapter = chapterService.create(bookId, parentId, title, level, orderNum, content, pageStart, pageEnd, imagePath);
        Map<String, Object> data = new HashMap<>();
        data.put("id", chapter.getId());
        return ApiResponse.success("章节创建成功", data);
    }

    @GetMapping("/api/chapters/{id}")
    public ApiResponse<Map<String, Object>> getChapter(@PathVariable Long id) {
        return chapterService.findById(id)
                .map(ch -> ApiResponse.success(toChapterDto(ch)))
                .orElse(ApiResponse.error("章节不存在"));
    }

    @PutMapping("/api/chapters/{id}")
    public ApiResponse<Void> updateChapter(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        return chapterService.findById(id).map(ch -> {
            if (request.containsKey("title")) ch.setTitle((String) request.get("title"));
            if (request.containsKey("content")) ch.setContent((String) request.get("content"));
            if (request.containsKey("simplified_content")) ch.setSimplifiedContent((String) request.get("simplified_content"));
            if (request.containsKey("title_candidate")) ch.setTitleCandidate((String) request.get("title_candidate"));
            if (request.containsKey("heading_keywords")) ch.setHeadingKeywords((String) request.get("heading_keywords"));
            if (request.containsKey("heading_candidate")) ch.setHeadingCandidate(request.get("heading_candidate") != null && Boolean.parseBoolean(String.valueOf(request.get("heading_candidate"))));
            if (request.containsKey("level")) ch.setLevel(((Number) request.get("level")).intValue());
            if (request.containsKey("order_num")) ch.setOrderNum(((Number) request.get("order_num")).intValue());
            if (request.containsKey("page_start")) ch.setPageStart(request.get("page_start") != null ? ((Number) request.get("page_start")).intValue() : null);
            if (request.containsKey("page_end")) ch.setPageEnd(request.get("page_end") != null ? ((Number) request.get("page_end")).intValue() : null);
            if (request.containsKey("parent_id")) {
                Long parentId = request.get("parent_id") != null ? ((Number) request.get("parent_id")).longValue() : null;
                Chapter parent = parentId != null ? chapterService.findById(parentId).orElse(null) : null;
                ch.setParent(parent);
            }
            if (request.containsKey("image_path")) ch.setImagePath((String) request.get("image_path"));
            chapterService.save(ch);
            return ApiResponse.<Void>success("章节更新成功");
        }).orElse(ApiResponse.error("章节不存在"));
    }

    @DeleteMapping("/api/chapters/{id}")
    public ApiResponse<Map<String, Object>> deleteChapter(@PathVariable Long id) {
        try {
            chapterService.deleteWithChildren(id);
            Map<String, Object> data = new HashMap<>();
            data.put("deleted_count", 1);
            return ApiResponse.success(data);
        } catch (Exception e) {
            return ApiResponse.error("章节不存在");
        }
    }

    @PostMapping("/api/chapters/batch-move")
    public ApiResponse<Void> batchMoveChapters(@RequestBody Map<String, Object> request) {
        @SuppressWarnings("unchecked")
        List<Number> chapterIds = (List<Number>) request.get("chapter_ids");
        Long targetParentId = request.get("target_parent_id") != null ? ((Number) request.get("target_parent_id")).longValue() : null;
        List<Long> ids = chapterIds.stream().map(Number::longValue).collect(java.util.stream.Collectors.toList());
        int count = chapterService.batchMove(ids, targetParentId);
        return ApiResponse.success("已移动 " + count + " 个节点");
    }

    @GetMapping("/api/chapters/{id}/image")
    public ResponseEntity<Resource> getChapterImage(@PathVariable Long id) {
        return chapterService.findById(id)
                .map(ch -> {
                    String filePath = chapterService.getImageFilePath(ch);
                    if (filePath == null || !new File(filePath).exists()) {
                        return ResponseEntity.notFound().<Resource>build();
                    }
                    Resource resource = new FileSystemResource(filePath);
                    return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(resource);
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/api/chapters/{id}/process-image")
    public ApiResponse<Map<String, Object>> processImage(@PathVariable Long id) {
        return chapterService.findById(id).map(ch -> {
            if (ch.getImagePath() == null) {
                return ApiResponse.<Map<String, Object>>error("该章节没有图片");
            }

            String filePath = chapterService.getImageFilePath(ch);
            if (filePath == null || !new File(filePath).exists()) {
                return ApiResponse.<Map<String, Object>>error("图片文件不存在");
            }

            try {
                String prompt = "将图片中的繁体中文转换成简体中文并加标点，不要输出多余内容，注意都要加上标点。";
                String result = arkService.callImageOcr(filePath, prompt);
                if (result != null && !result.isEmpty()) {
                    String normalizedText = result.trim();
                    pipelineWriteService.saveChapterText(ch.getId(), normalizedText);

                    Map<String, Object> data = new HashMap<>();
                    data.put("id", ch.getId());
                    data.put("title", ch.getTitle());
                    data.put("content", normalizedText);
                    data.put("simplified_content", normalizedText);
                    data.put("image_url", chapterService.getImageUrl(ch));
                    return ApiResponse.success("OCR识别、繁简转换和标点完成", data);
                }
                return ApiResponse.<Map<String, Object>>error("OCR识别失败：空输出");
            } catch (Exception e) {
                log.error("OCR处理失败", e);
                return ApiResponse.<Map<String, Object>>error("OCR处理失败: " + e.getMessage());
            }
        }).orElse(ApiResponse.error("章节不存在"));
    }

    private Map<String, Object> toChapterDto(Chapter ch) {
        Map<String, Object> dto = new HashMap<>();
        dto.put("id", ch.getId());
        dto.put("title", ch.getTitle());
        dto.put("level", ch.getLevel());
        dto.put("content", ch.getSimplifiedContent() != null ? ch.getSimplifiedContent() : ch.getContent());
        dto.put("simplified_content", ch.getSimplifiedContent());
        dto.put("title_candidate", ch.getTitleCandidate());
        dto.put("heading_keywords", ch.getHeadingKeywords());
        dto.put("heading_candidate", ch.getHeadingCandidate());
        dto.put("sentences", ch.getSentences());
        dto.put("page_start", ch.getPageStart());
        dto.put("page_end", ch.getPageEnd());
        dto.put("image_url", chapterService.getImageUrl(ch));
        dto.put("image_path", ch.getImagePath());
        return dto;
    }
}

package com.tcm.indexing.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tcm.indexing.config.FileConfig;
import com.tcm.indexing.dto.ApiResponse;
import com.tcm.indexing.entity.Book;
import com.tcm.indexing.entity.Chapter;
import com.tcm.indexing.entity.OCRTask;
import com.tcm.indexing.repository.BookRepository;
import com.tcm.indexing.repository.ChapterRepository;
import com.tcm.indexing.repository.OCRTaskRepository;
import com.tcm.indexing.service.ArkService;
import com.tcm.indexing.service.BookOrderService;
import com.tcm.indexing.service.ChapterService;
import com.tcm.indexing.service.OcrTaskService;
import com.tcm.indexing.service.PipelineWriteService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

@Slf4j
@RestController
public class OcrController {

    private static final String OCR_PROMPT = "将图片中的繁体中文转换成简体中文并加标点，不要输出多余内容，注意都要加上标点。";
    private final Set<Long> processingTasks = ConcurrentHashMap.newKeySet();

    private final FileConfig fileConfig;
    private final OCRTaskRepository ocrTaskRepository;
    private final ChapterRepository chapterRepository;
    private final BookRepository bookRepository;
    private final ChapterService chapterService;
    private final ArkService arkService;
    private final OcrTaskService ocrTaskService;
    private final BookOrderService bookOrderService;
    private final PipelineWriteService pipelineWriteService;
    private final ObjectMapper objectMapper;
    private final Executor pipelineExecutor;

    public OcrController(FileConfig fileConfig,
                         OCRTaskRepository ocrTaskRepository,
                         ChapterRepository chapterRepository,
                         BookRepository bookRepository,
                         ChapterService chapterService,
                         ArkService arkService,
                         OcrTaskService ocrTaskService,
                         BookOrderService bookOrderService,
                         PipelineWriteService pipelineWriteService,
                         ObjectMapper objectMapper,
                         @Qualifier("pipelineExecutor") Executor pipelineExecutor) {
        this.fileConfig = fileConfig;
        this.ocrTaskRepository = ocrTaskRepository;
        this.chapterRepository = chapterRepository;
        this.bookRepository = bookRepository;
        this.chapterService = chapterService;
        this.arkService = arkService;
        this.ocrTaskService = ocrTaskService;
        this.bookOrderService = bookOrderService;
        this.pipelineWriteService = pipelineWriteService;
        this.objectMapper = objectMapper;
        this.pipelineExecutor = pipelineExecutor;
    }

    @PostMapping(value = "/api/ocr/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Object>> upload(@RequestParam("file") MultipartFile file,
                                                   @RequestParam(value = "book_id", required = false) Long bookId) {
        try {
            String savedName = saveUpload(file);
            OCRTask task = new OCRTask();
            task.setBookId(bookId);
            task.setFilePath(new File(fileConfig.getUploadDir(), savedName).getAbsolutePath());
            task.setStatus("pending");
            OCRTask saved = ocrTaskRepository.save(task);

            Map<String, Object> data = new HashMap<>();
            data.put("task_id", saved.getId());
            data.put("file_name", savedName);
            return ApiResponse.success("文件上传成功", data);
        } catch (Exception e) {
            return ApiResponse.error("文件上传失败: " + e.getMessage());
        }
    }

    @PostMapping("/api/ocr/process/{taskId}")
    public ApiResponse<Map<String, Object>> processTask(@PathVariable Long taskId) {
        Optional<OCRTask> optionalTask = ocrTaskService.findById(taskId);
        if (optionalTask.isEmpty()) {
            return ApiResponse.error("OCR任务不存在");
        }
        if (!processingTasks.add(taskId)) {
            return ApiResponse.error("OCR任务正在处理中");
        }

        Map<String, Object> data = new HashMap<>();
        try {
            Optional<OCRTask> claimedTask = ocrTaskService.claimTask(taskId);
            if (claimedTask.isEmpty()) {
                OCRTask currentTask = ocrTaskService.findById(taskId).orElse(optionalTask.get());
                if ("processing".equalsIgnoreCase(currentTask.getStatus())) {
                    return ApiResponse.error("OCR任务正在处理中");
                }
                if ("completed".equalsIgnoreCase(currentTask.getStatus())) {
                    return ApiResponse.error("OCR任务已完成");
                }
                return ApiResponse.error("OCR任务当前状态不允许处理: " + currentTask.getStatus());
            }

            OCRTask task = claimedTask.get();

            String text = arkService.callImageOcr(task.getFilePath(), OCR_PROMPT);
            Map<String, Object> result = buildTaskResult(text);
            ocrTaskService.markCompleted(taskId, objectMapper.writeValueAsString(result));
            data.put("status", "completed");
        } catch (Exception e) {
            ocrTaskService.markFailed(taskId, e.getMessage());
            data.put("status", "failed");
            data.put("error_message", e.getMessage());
            log.warn("OCR任务 {} 处理失败: {}", taskId, e.getMessage());
        } finally {
            processingTasks.remove(taskId);
        }
        return ApiResponse.success(data);
    }

    @GetMapping("/api/ocr/tasks/{taskId}")
    public ApiResponse<Map<String, Object>> getTask(@PathVariable Long taskId) {
        return ocrTaskService.findById(taskId)
                .map(task -> {
                    Map<String, Object> data = new HashMap<>();
                    data.put("id", task.getId());
                    data.put("status", task.getStatus());
                    data.put("error_message", task.getErrorMessage());
                    data.put("result", parseResult(task.getResult()));
                    return ApiResponse.success(data);
                })
                .orElse(ApiResponse.error("OCR任务不存在"));
    }

    @PostMapping(value = "/api/chapters/{chapterId}/ocr-image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Object>> uploadChapterImage(@PathVariable Long chapterId,
                                                               @RequestParam("file") MultipartFile file) {
        Optional<Chapter> optionalChapter = chapterRepository.findById(chapterId);
        if (optionalChapter.isEmpty()) {
            return ApiResponse.error("章节不存在");
        }

        Chapter chapter = optionalChapter.get();
        try {
            String savedName = saveUpload(file);
            chapter.setImagePath(savedName);
            chapterRepository.save(chapter);

            if (!arkService.isConfigured()) {
                Map<String, Object> data = new HashMap<>();
                data.put("id", chapter.getId());
                data.put("image_url", chapterService.getImageUrl(chapter));
                data.put("sentences", Collections.emptyList());
                data.put("annotations_count", 0);
                return ApiResponse.success("图片上传成功，请配置 ARK_API_KEY 后再执行 OCR", data);
            }

            return processChapterOcr(chapter);
        } catch (Exception e) {
            return ApiResponse.error("图片上传失败: " + e.getMessage());
        }
    }

    @PostMapping(value = "/api/books/{bookId}/batch-ocr", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Object>> batchUpload(@PathVariable Long bookId,
                                                        @RequestParam("file") List<MultipartFile> files) {
        Optional<Book> optionalBook = bookRepository.findById(bookId);
        if (optionalBook.isEmpty()) {
            return ApiResponse.error("书目不存在");
        }

        Book book = optionalBook.get();
        List<MultipartFile> validFiles = files.stream()
                .filter(Objects::nonNull)
                .filter(file -> !file.isEmpty())
                .collect(Collectors.toList());
        List<Integer> reservedOrders = bookOrderService.reserveNextOrderNumbers(bookId, validFiles.size());
        int created = 0;
        int processed = 0;
        int failed = 0;
        List<Chapter> createdChapters = new ArrayList<>(validFiles.size());

        for (int i = 0; i < validFiles.size(); i++) {
            MultipartFile file = validFiles.get(i);
            try {
                String savedName = saveUpload(file);
                Chapter chapter = new Chapter();
                chapter.setBook(book);
                chapter.setTitle(stripExtension(file.getOriginalFilename()));
                chapter.setLevel(3);
                chapter.setOrderNum(reservedOrders.get(i));
                chapter.setContent("");
                chapter.setSimplifiedContent("");
                chapter.setImagePath(savedName);
                chapterRepository.save(chapter);
                created++;
                createdChapters.add(chapter);
            } catch (Exception e) {
                failed++;
                log.warn("批量上传处理失败: {}", e.getMessage());
            }
        }

        if (arkService.isConfigured() && !createdChapters.isEmpty()) {
            List<CompletableFuture<Boolean>> futures = createdChapters.stream()
                    .map(chapter -> CompletableFuture.supplyAsync(() -> processChapterOcr(chapter).isSuccess(), pipelineExecutor)
                            .exceptionally(ex -> {
                                log.warn("批量OCR处理失败: {}", ex.getMessage());
                                return false;
                            }))
                    .collect(Collectors.toList());

            for (CompletableFuture<Boolean> future : futures) {
                if (future.join()) {
                    processed++;
                } else {
                    failed++;
                }
            }
        }

        Map<String, Object> data = new HashMap<>();
        data.put("count", created);
        data.put("processed_count", processed);
        data.put("failed_count", failed);
        return ApiResponse.success("批量上传完成", data);
    }

    private ApiResponse<Map<String, Object>> processChapterOcr(Chapter chapter) {
        try {
            String filePath = chapterService.getImageFilePath(chapter);
            String result = arkService.callImageOcr(filePath, OCR_PROMPT);
            if (result == null || result.isBlank()) {
                return ApiResponse.error("OCR识别失败：空输出");
            }

            String normalizedText = result.trim();
            pipelineWriteService.saveChapterText(chapter.getId(), normalizedText);

            List<String> sentences = Arrays.stream(result.split("\\R+"))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .collect(Collectors.toList());

            Map<String, Object> data = new HashMap<>();
            data.put("id", chapter.getId());
            data.put("content", normalizedText);
            data.put("simplified_content", normalizedText);
            data.put("image_url", chapterService.getImageUrl(chapter));
            data.put("sentences", sentences);
            data.put("annotations_count", 0);
            return ApiResponse.success("OCR识别完成", data);
        } catch (Exception e) {
            return ApiResponse.error("OCR处理失败: " + e.getMessage());
        }
    }

    private String saveUpload(MultipartFile file) throws IOException {
        Path uploadDir = Path.of(fileConfig.getUploadDir());
        Files.createDirectories(uploadDir);

        String originalName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "upload.bin";
        String ext = "";
        int dot = originalName.lastIndexOf('.');
        if (dot >= 0) {
            ext = originalName.substring(dot);
        }
        String savedName = System.currentTimeMillis() + "-" + UUID.randomUUID() + ext;
        Path target = uploadDir.resolve(savedName);
        file.transferTo(target);
        return savedName;
    }

    private Map<String, Object> buildTaskResult(String text) {
        List<String> texts = Arrays.stream(text.split("\\R+"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
        Map<String, Object> page = new HashMap<>();
        page.put("texts", texts);
        Map<String, Object> result = new HashMap<>();
        result.put("ocr_results", Collections.singletonList(page));
        return result;
    }

    private Object parseResult(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(raw, Map.class);
        } catch (Exception e) {
            return raw;
        }
    }

    private String stripExtension(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return "未命名页面";
        }
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }
}

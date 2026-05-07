package com.tcm.indexing.controller;

import com.tcm.indexing.dto.ApiResponse;
import com.tcm.indexing.entity.Book;
import com.tcm.indexing.service.BookService;
import com.tcm.indexing.service.PipelineService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/books")
@RequiredArgsConstructor
public class BookController {

    private final BookService bookService;
    private final PipelineService pipelineService;

    @GetMapping
    public ApiResponse<List<Map<String, Object>>> getBooks() {
        List<Map<String, Object>> data = bookService.findAll().stream()
                .map(this::toBookDto)
                .collect(Collectors.toList());
        return ApiResponse.success(data);
    }

    @GetMapping("/{id}")
    public ApiResponse<Map<String, Object>> getBook(@PathVariable Long id) {
        return bookService.findById(id)
                .map(book -> ApiResponse.success(toBookDetailDto(book)))
                .orElse(ApiResponse.error("书目不存在"));
    }

    @PostMapping
    public ApiResponse<Map<String, Object>> createBook(@RequestBody Map<String, Object> request) {
        Book book = new Book();
        book.setTitle((String) request.get("title"));
        book.setCategory((String) request.getOrDefault("category", ""));
        book.setAuthor((String) request.getOrDefault("author", ""));
        book.setDynasty((String) request.get("dynasty"));
        book.setPublishYear((String) request.get("publish_year"));
        book.setPublisher((String) request.get("publisher"));
        book.setIsbn((String) request.get("isbn"));
        book.setDescription((String) request.get("description"));

        Book saved = bookService.save(book);
        Map<String, Object> data = new HashMap<>();
        data.put("id", saved.getId());
        return ApiResponse.success("书目创建成功", data);
    }

    @PutMapping("/{id}")
    public ApiResponse<Void> updateBook(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        return bookService.findById(id).map(book -> {
            if (request.containsKey("title")) book.setTitle((String) request.get("title"));
            if (request.containsKey("category")) book.setCategory((String) request.get("category"));
            if (request.containsKey("author")) book.setAuthor((String) request.get("author"));
            if (request.containsKey("dynasty")) book.setDynasty((String) request.get("dynasty"));
            if (request.containsKey("publish_year")) book.setPublishYear((String) request.get("publish_year"));
            if (request.containsKey("publisher")) book.setPublisher((String) request.get("publisher"));
            if (request.containsKey("isbn")) book.setIsbn((String) request.get("isbn"));
            if (request.containsKey("description")) book.setDescription((String) request.get("description"));
            bookService.save(book);
            return ApiResponse.<Void>success("书目更新成功");
        }).orElse(ApiResponse.error("书目不存在"));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> deleteBook(@PathVariable Long id) {
        if (bookService.findById(id).isEmpty()) {
            return ApiResponse.error("书目不存在");
        }
        bookService.deleteById(id);
        return ApiResponse.success("书目删除成功");
    }

    @PostMapping("/auto-import-from-fs")
    public ApiResponse<Map<String, Object>> autoImportFromFs() {
        int imported = bookService.autoImportFromFileSystem();
        Map<String, Object> data = new HashMap<>();
        data.put("imported", imported);
        return ApiResponse.success(data);
    }

    @PostMapping("/{id}/scan-unprocessed-pages")
    public ApiResponse<Map<String, Integer>> scanUnprocessedPages(@PathVariable Long id) {
        try {
            Map<String, Integer> result = bookService.scanUnprocessedPages(id);
            return ApiResponse.success(result);
        } catch (Exception e) {
            return ApiResponse.error(e.getMessage());
        }
    }

    @PostMapping("/{id}/add-unprocessed-pages")
    public ApiResponse<Map<String, Object>> addUnprocessedPages(@PathVariable Long id) {
        try {
            int added = bookService.addUnprocessedPages(id);
            Map<String, Object> data = new HashMap<>();
            data.put("added_count", added);
            return ApiResponse.success(data);
        } catch (Exception e) {
            return ApiResponse.error(e.getMessage());
        }
    }

    @PostMapping("/{id}/import-from-structure")
    public ApiResponse<Map<String, Object>> importFromStructure(@PathVariable Long id, @RequestBody(required = false) Map<String, Object> request) {
        try {
            boolean createVolumes = request == null || (boolean) request.getOrDefault("create_volumes", true);
            Map<String, Object> result = bookService.importFromStructure(id, createVolumes);
            result.put("message", String.format("成功创建 %d 个卷，添加 %d 页", result.get("volumes_created"), result.get("pages_added")));
            return ApiResponse.success(result);
        } catch (Exception e) {
            return ApiResponse.error(e.getMessage());
        }
    }

    @PostMapping("/{id}/batch-ocr-punctuated")
    public ApiResponse<Map<String, Object>> batchOcrPunctuated(@PathVariable Long id) {
        try {
            Map<String, Object> result = pipelineService.step1BatchOcr(id, null, false);
            return ApiResponse.success("批量OCR识别（加标点）完成", result);
        } catch (Exception e) {
            return ApiResponse.error(e.getMessage());
        }
    }

    @PostMapping("/{id}/batch-keyword-annotate")
    public ApiResponse<Map<String, Object>> batchKeywordAnnotate(@PathVariable Long id) {
        try {
            Map<String, Object> result = pipelineService.step3Top3Keywords(id, null, false);
            result.put("keywords_extracted", result.getOrDefault("keywords_created", 0));
            return ApiResponse.success("批量关键词标注完成", result);
        } catch (Exception e) {
            return ApiResponse.error(e.getMessage());
        }
    }

    private Map<String, Object> toBookDto(Book book) {
        Map<String, Object> dto = new HashMap<>();
        dto.put("id", book.getId());
        dto.put("title", book.getTitle());
        dto.put("category", book.getCategory());
        dto.put("author", book.getAuthor());
        dto.put("dynasty", book.getDynasty());
        dto.put("created_at", book.getCreatedAt() != null ? book.getCreatedAt().toString() : null);
        return dto;
    }

    private Map<String, Object> toBookDetailDto(Book book) {
        Map<String, Object> dto = toBookDto(book);
        dto.put("publish_year", book.getPublishYear());
        dto.put("publisher", book.getPublisher());
        dto.put("isbn", book.getIsbn());
        dto.put("description", book.getDescription());
        return dto;
    }
}
package com.tcm.indexing.controller;

import com.tcm.indexing.dto.ApiResponse;
import com.tcm.indexing.repository.AnnotationRepository;
import com.tcm.indexing.repository.BookRepository;
import com.tcm.indexing.repository.ChapterRepository;
import com.tcm.indexing.repository.KeywordRepository;
import com.tcm.indexing.service.AutoAnnotationService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class SystemController {

    private final BookRepository bookRepository;
    private final ChapterRepository chapterRepository;
    private final KeywordRepository keywordRepository;
    private final AnnotationRepository annotationRepository;
    private final AutoAnnotationService autoAnnotationService;

    @GetMapping("/api/statistics")
    public ApiResponse<Map<String, Object>> getStatistics() {
        Map<String, Object> data = new HashMap<>();
        data.put("total_books", bookRepository.count());
        data.put("total_chapters", chapterRepository.count());
        data.put("total_keywords", keywordRepository.count());
        data.put("total_annotations", annotationRepository.count());
        return ApiResponse.success(data);
    }

    @PostMapping("/api/annotate/auto")
    public ApiResponse<Map<String, Object>> autoAnnotate(@RequestBody Map<String, Object> request) {
        String text = request.get("text") != null ? request.get("text").toString() : "";
        return ApiResponse.success(autoAnnotationService.autoAnnotate(text));
    }
}
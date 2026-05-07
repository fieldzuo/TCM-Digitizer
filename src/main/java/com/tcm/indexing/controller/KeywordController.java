package com.tcm.indexing.controller;

import com.tcm.indexing.dto.ApiResponse;
import com.tcm.indexing.entity.Keyword;
import com.tcm.indexing.service.KeywordService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequiredArgsConstructor
public class KeywordController {

    private final KeywordService keywordService;

    @GetMapping("/api/books/{bookId}/keywords")
    public ApiResponse<List<Map<String, Object>>> listKeywords(@PathVariable Long bookId) {
        List<Map<String, Object>> data = keywordService.findByBookId(bookId).stream()
                .map(this::toKeywordDto)
                .collect(Collectors.toList());
        return ApiResponse.success(data);
    }

    @PostMapping("/api/keywords")
    public ApiResponse<Map<String, Object>> createKeyword(@RequestBody Map<String, Object> request) {
        Long bookId = ((Number) request.get("book_id")).longValue();
        String keyword = ((String) request.get("keyword")).trim();
        String keywordType = request.get("keyword_type") != null ? ((String) request.get("keyword_type")).trim() : null;

        if (keyword.isEmpty()) {
            return ApiResponse.error("缺少参数 keyword");
        }

        Keyword kw = keywordService.createOrIncrement(bookId, keyword, keywordType);
        Map<String, Object> data = new HashMap<>();
        data.put("id", kw.getId());
        return ApiResponse.success(data);
    }

    @PutMapping("/api/keywords/{id}")
    public ApiResponse<Map<String, Object>> updateKeyword(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        try {
            String keyword = request.containsKey("keyword") ? (String) request.get("keyword") : null;
            String keywordType = request.containsKey("keyword_type") ? (String) request.get("keyword_type") : null;
            Integer frequency = request.containsKey("frequency") ? ((Number) request.get("frequency")).intValue() : null;

            Keyword kw = keywordService.update(id, keyword, keywordType, frequency);
            return ApiResponse.success(toKeywordDto(kw));
        } catch (Exception e) {
            return ApiResponse.error("关键词不存在");
        }
    }

    @DeleteMapping("/api/keywords/{id}")
    public ApiResponse<Void> deleteKeyword(@PathVariable Long id) {
        try {
            keywordService.deleteById(id);
            return ApiResponse.success(null);
        } catch (Exception e) {
            return ApiResponse.error("关键词不存在");
        }
    }

    private Map<String, Object> toKeywordDto(Keyword kw) {
        Map<String, Object> dto = new HashMap<>();
        dto.put("id", kw.getId());
        dto.put("book_id", kw.getBookId());
        dto.put("keyword", kw.getKeyword());
        dto.put("type", kw.getKeywordType());
        dto.put("frequency", kw.getFrequency());
        dto.put("created_at", kw.getCreatedAt() != null ? kw.getCreatedAt().toString() : null);
        return dto;
    }
}


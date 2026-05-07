package com.tcm.indexing.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tcm.indexing.dto.ApiResponse;
import com.tcm.indexing.entity.Annotation;
import com.tcm.indexing.service.AnnotationService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequiredArgsConstructor
public class AnnotationController {

    private final AnnotationService annotationService;
    private final ObjectMapper objectMapper;

    @GetMapping("/api/chapters/{chapterId}/annotations")
    public ApiResponse<List<Map<String, Object>>> listAnnotations(@PathVariable Long chapterId) {
        List<Map<String, Object>> data = annotationService.findByChapterId(chapterId).stream().map(this::toAnnotationDto).collect(Collectors.toList());
        return ApiResponse.success(data);
    }

    @PostMapping("/api/chapters/{chapterId}/annotations")
    public ApiResponse<Map<String, Object>> createAnnotationForChapter(@PathVariable Long chapterId, @RequestBody Map<String, Object> request) {
        String text = ((String) request.get("text")).trim();
        String type = (String) request.getOrDefault("type", "页关键词");
        String position = serializePosition(request.get("position"));
        if (text.isEmpty()) {
            return ApiResponse.error("注释文本不能为空");
        }
        Annotation ann = annotationService.create(chapterId, text, type, position);
        return ApiResponse.success(toAnnotationDto(ann));
    }

    @PostMapping("/api/annotations")
    public ApiResponse<Map<String, Object>> createAnnotation(@RequestBody Map<String, Object> request) {
        Long chapterId = ((Number) request.get("chapter_id")).longValue();
        String text = ((String) request.get("text")).trim();
        String type = request.get("annotation_type") != null ? (String) request.get("annotation_type") : (String) request.getOrDefault("type", "页关键词");
        String position = serializePosition(request.get("position"));
        if (text.isEmpty()) {
            return ApiResponse.error("注释文本不能为空");
        }
        Annotation ann = annotationService.create(chapterId, text, type, position);
        return ApiResponse.success(toAnnotationDto(ann));
    }

    @PutMapping("/api/annotations/{id}")
    public ApiResponse<Map<String, Object>> updateAnnotation(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        try {
            String text = request.containsKey("text") ? ((String) request.get("text")).trim() : null;
            String type = request.containsKey("type") ? (String) request.get("type") : null;
            Annotation ann = annotationService.update(id, text, type);
            return ApiResponse.success(toAnnotationDto(ann));
        } catch (Exception e) {
            return ApiResponse.error("注释不存在");
        }
    }

    @DeleteMapping("/api/annotations/{id}")
    public ApiResponse<Void> deleteAnnotation(@PathVariable Long id) {
        try {
            annotationService.deleteById(id);
            return ApiResponse.success(null);
        } catch (Exception e) {
            return ApiResponse.error("注释不存在");
        }
    }

    @DeleteMapping("/api/chapters/{chapterId}/annotations")
    public ApiResponse<Void> deleteAnnotationsForChapter(@PathVariable Long chapterId) {
        annotationService.deleteByChapterId(chapterId);
        return ApiResponse.success(null);
    }

    private Map<String, Object> toAnnotationDto(Annotation ann) {
        Map<String, Object> dto = new HashMap<>();
        dto.put("id", ann.getId());
        dto.put("chapter_id", ann.getChapterId());
        dto.put("text", ann.getText());
        dto.put("type", ann.getAnnotationType());
        dto.put("position", parsePosition(ann.getPosition()));
        dto.put("created_at", ann.getCreatedAt() != null ? ann.getCreatedAt().toString() : null);
        return dto;
    }

    private String serializePosition(Object position) {
        if (position == null) {
            return null;
        }
        if (position instanceof String) {
            return (String) position;
        }
        try {
            return objectMapper.writeValueAsString(position);
        } catch (Exception e) {
            return position.toString();
        }
    }

    private Object parsePosition(String position) {
        if (position == null || position.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(position, Map.class);
        } catch (Exception e) {
            return position;
        }
    }
}
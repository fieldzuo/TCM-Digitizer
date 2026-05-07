package com.tcm.indexing.controller;

import com.tcm.indexing.config.ArkConfig;
import com.tcm.indexing.config.FileConfig;
import com.tcm.indexing.dto.ApiResponse;
import com.tcm.indexing.service.PipelineService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class ConfigController {

    private final ArkConfig arkConfig;
    private final FileConfig fileConfig;
    private final PipelineService pipelineService;

    @GetMapping("/api/config/status")
    public ApiResponse<Map<String, Object>> getConfigStatus() {
        Map<String, Object> data = new HashMap<>();
        data.put("ark_api_key_set", arkConfig.getApiKey() != null && !arkConfig.getApiKey().isEmpty());
        data.put("ark_model", arkConfig.getModel());
        data.put("ocr_provider", "ark");
        data.put("punctuator_enabled", false);
        return ApiResponse.success(data);
    }

    @PostMapping("/api/chapters/{chapterId}/top3-keywords")
    public ApiResponse<Map<String, Object>> chapterTop3Keywords(@PathVariable Long chapterId) {
        try {
            List<String> keywords = pipelineService.extractTop3Keywords(chapterId);
            Map<String, Object> data = new HashMap<>();
            data.put("keywords", keywords);
            return ApiResponse.success(data);
        } catch (Exception e) {
            return ApiResponse.error(e.getMessage());
        }
    }

    @GetMapping("/api/uploads/{filename}")
    public ResponseEntity<Resource> serveUpload(@PathVariable String filename) {
        File file = new File(fileConfig.getUploadDir(), filename);
        if (!file.exists()) {
            return ResponseEntity.notFound().build();
        }
        Resource resource = new FileSystemResource(file);
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .body(resource);
    }
}
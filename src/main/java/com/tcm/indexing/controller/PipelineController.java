package com.tcm.indexing.controller;

import com.tcm.indexing.config.ArkConfig;
import com.tcm.indexing.dto.ApiResponse;
import com.tcm.indexing.entity.PipelineJob;
import com.tcm.indexing.service.PipelineJobService;
import com.tcm.indexing.service.PipelineJobWorker;
import com.tcm.indexing.service.PipelineService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/books/{bookId}/pipeline")
@RequiredArgsConstructor
public class PipelineController {

    private final PipelineService pipelineService;
    private final PipelineJobService pipelineJobService;
    private final PipelineJobWorker pipelineJobWorker;
    private final ArkConfig arkConfig;

    /**
     * 第1步：批量OCR识别
     */
    @PostMapping("/step1-ocr")
    public ApiResponse<Map<String, Object>> step1Ocr(
            @PathVariable Long bookId,
            @RequestBody(required = false) Map<String, Object> request) {
        try {
            Long scopeVolumeId = null;
            boolean onlyEmpty = false;

            if (request != null) {
                if (request.get("scope_volume_id") != null) {
                    scopeVolumeId = ((Number) request.get("scope_volume_id")).longValue();
                } else if (request.get("volume_id") != null) {
                    scopeVolumeId = ((Number) request.get("volume_id")).longValue();
                }
                onlyEmpty = Boolean.TRUE.equals(request.get("only_empty"));
            }

            Map<String, Object> result = pipelineService.step1BatchOcr(bookId, scopeVolumeId, onlyEmpty);
            return ApiResponse.success("第1步处理完成，成功处理 " + result.get("processed_count") + " 页", result);
        } catch (Exception e) {
            log.error("第1步处理失败", e);
            return ApiResponse.error("第1步处理失败: " + e.getMessage());
        }
    }

    @PostMapping("/jobs/step1-ocr")
    public ApiResponse<Map<String, Object>> submitStep1OcrJob(
            @PathVariable Long bookId,
            @RequestBody(required = false) Map<String, Object> request) {
        try {
            JobRequest jobRequest = parseJobRequest(request);
            PipelineJob job = submitJob(
                    PipelineJob.TYPE_STEP1_OCR,
                    bookId,
                    jobRequest.scopeVolumeId,
                    jobRequest.onlyEmpty
            );
            return ApiResponse.success("第1步OCR任务已提交", pipelineJobService.toDto(job));
        } catch (Exception e) {
            log.error("提交第1步OCR任务失败", e);
            return ApiResponse.error("提交第1步OCR任务失败: " + e.getMessage());
        }
    }

    /**
     * 第2步：构建层级结构（仅层级）
     */
    @PostMapping("/step2-build-hierarchy-only")
    public ApiResponse<Map<String, Object>> step2BuildHierarchyOnly(
            @PathVariable Long bookId,
            @RequestBody(required = false) Map<String, Object> request) {
        try {
            Long scopeVolumeId = null;
            if (request != null) {
                if (request.get("scope_volume_id") != null) {
                    scopeVolumeId = ((Number) request.get("scope_volume_id")).longValue();
                } else if (request.get("volume_id") != null) {
                    scopeVolumeId = ((Number) request.get("volume_id")).longValue();
                }
            }

            Map<String, Object> result = pipelineService.step2BuildHierarchy(bookId, scopeVolumeId);
            return ApiResponse.success("层级构建完成", result);
        } catch (Exception e) {
            log.error("第2步处理失败", e);
            return ApiResponse.error(e.getMessage());
        }
    }

    @PostMapping("/jobs/step2-build-hierarchy-only")
    public ApiResponse<Map<String, Object>> submitStep2BuildHierarchyJob(
            @PathVariable Long bookId,
            @RequestBody(required = false) Map<String, Object> request) {
        try {
            JobRequest jobRequest = parseJobRequest(request);
            PipelineJob job = submitJob(
                    PipelineJob.TYPE_STEP2_HIERARCHY,
                    bookId,
                    jobRequest.scopeVolumeId,
                    false
            );
            return ApiResponse.success("第2步层级构建任务已提交", pipelineJobService.toDto(job));
        } catch (Exception e) {
            log.error("提交第2步层级构建任务失败", e);
            return ApiResponse.error("提交第2步层级构建任务失败: " + e.getMessage());
        }
    }

    /**
     * 第3步：页级Top3关键词提取
     */
    @PostMapping("/step3-top3-page-keywords")
    public ApiResponse<Map<String, Object>> step3Top3Keywords(
            @PathVariable Long bookId,
            @RequestBody(required = false) Map<String, Object> request) {
        try {
            Long scopeVolumeId = null;
            boolean onlyEmpty = false;

            if (request != null) {
                if (request.get("scope_volume_id") != null) {
                    scopeVolumeId = ((Number) request.get("scope_volume_id")).longValue();
                } else if (request.get("volume_id") != null) {
                    scopeVolumeId = ((Number) request.get("volume_id")).longValue();
                }
                onlyEmpty = Boolean.TRUE.equals(request.get("only_empty"));
            }

            Map<String, Object> result = pipelineService.step3Top3Keywords(bookId, scopeVolumeId, onlyEmpty);
            return ApiResponse.success("页级Top3关键词完成", result);
        } catch (Exception e) {
            log.error("第3步处理失败", e);
            return ApiResponse.error(e.getMessage());
        }
    }

    @PostMapping("/jobs/step3-top3-page-keywords")
    public ApiResponse<Map<String, Object>> submitStep3Top3KeywordsJob(
            @PathVariable Long bookId,
            @RequestBody(required = false) Map<String, Object> request) {
        try {
            JobRequest jobRequest = parseJobRequest(request);
            PipelineJob job = submitJob(
                    PipelineJob.TYPE_STEP3_KEYWORDS,
                    bookId,
                    jobRequest.scopeVolumeId,
                    jobRequest.onlyEmpty
            );
            return ApiResponse.success("第3步关键词任务已提交", pipelineJobService.toDto(job));
        } catch (Exception e) {
            log.error("提交第3步关键词任务失败", e);
            return ApiResponse.error("提交第3步关键词任务失败: " + e.getMessage());
        }
    }

    @GetMapping("/jobs/{jobId}")
    public ApiResponse<Map<String, Object>> getPipelineJob(
            @PathVariable Long bookId,
            @PathVariable Long jobId) {
        return pipelineJobService.findById(jobId)
                .filter(job -> job.getBookId().equals(bookId))
                .map(job -> ApiResponse.success(pipelineJobService.toDto(job)))
                .orElse(ApiResponse.error("流水线任务不存在"));
    }

    private PipelineJob submitJob(String jobType, Long bookId, Long scopeVolumeId, boolean onlyEmpty) {
        PipelineJobService.PipelineJobSubmission submission =
                pipelineJobService.createOrReuseSubmission(jobType, bookId, scopeVolumeId, onlyEmpty);
        PipelineJob job = submission.getJob();
        if (submission.isCreated()) {
            pipelineJobWorker.submit(job.getId());
        }
        return pipelineJobService.findById(job.getId()).orElse(job);
    }

    private JobRequest parseJobRequest(Map<String, Object> request) {
        Long scopeVolumeId = null;
        boolean onlyEmpty = false;

        if (request != null) {
            if (request.get("scope_volume_id") != null) {
                scopeVolumeId = ((Number) request.get("scope_volume_id")).longValue();
            } else if (request.get("volume_id") != null) {
                scopeVolumeId = ((Number) request.get("volume_id")).longValue();
            }
            onlyEmpty = Boolean.TRUE.equals(request.get("only_empty"));
        }
        return new JobRequest(scopeVolumeId, onlyEmpty);
    }

    private static class JobRequest {
        private final Long scopeVolumeId;
        private final boolean onlyEmpty;

        private JobRequest(Long scopeVolumeId, boolean onlyEmpty) {
            this.scopeVolumeId = scopeVolumeId;
            this.onlyEmpty = onlyEmpty;
        }
    }
}

package com.tcm.indexing.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tcm.indexing.entity.PipelineJob;
import com.tcm.indexing.repository.PipelineJobRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class PipelineJobService {

    private static final List<String> ACTIVE_STATUSES = Arrays.asList(
            PipelineJob.STATUS_QUEUED,
            PipelineJob.STATUS_RUNNING
    );

    private final PipelineJobRepository pipelineJobRepository;
    private final ObjectMapper objectMapper;

    @Transactional
    public PipelineJob createOrReuseJob(String jobType, Long bookId, Long scopeVolumeId, boolean onlyEmpty) {
        return createOrReuseSubmission(jobType, bookId, scopeVolumeId, onlyEmpty).getJob();
    }

    @Transactional
    public PipelineJobSubmission createOrReuseSubmission(String jobType, Long bookId, Long scopeVolumeId, boolean onlyEmpty) {
        List<PipelineJob> activeJobs = pipelineJobRepository.findActiveJobs(
                bookId,
                jobType,
                scopeVolumeId,
                onlyEmpty,
                ACTIVE_STATUSES
        );
        if (!activeJobs.isEmpty()) {
            return new PipelineJobSubmission(activeJobs.get(0), false);
        }

        PipelineJob job = new PipelineJob();
        job.setBookId(bookId);
        job.setJobType(jobType);
        job.setScopeVolumeId(scopeVolumeId);
        job.setOnlyEmpty(onlyEmpty);
        job.setStatus(PipelineJob.STATUS_QUEUED);
        return new PipelineJobSubmission(pipelineJobRepository.save(job), true);
    }

    @Transactional(readOnly = true)
    public Optional<PipelineJob> findById(Long jobId) {
        return pipelineJobRepository.findById(jobId);
    }

    @Transactional
    public PipelineJob markRunning(Long jobId) {
        PipelineJob job = pipelineJobRepository.findById(jobId).orElseThrow();
        job.setStatus(PipelineJob.STATUS_RUNNING);
        job.setStartedAt(LocalDateTime.now());
        job.setErrorMessage(null);
        return pipelineJobRepository.save(job);
    }

    @Transactional
    public PipelineJob markCompleted(Long jobId, Map<String, Object> result) {
        PipelineJob job = pipelineJobRepository.findById(jobId).orElseThrow();
        job.setStatus(PipelineJob.STATUS_COMPLETED);
        job.setCompletedAt(LocalDateTime.now());
        job.setErrorMessage(null);
        applyProgress(job, result);
        try {
            job.setResultJson(objectMapper.writeValueAsString(result));
        } catch (Exception e) {
            job.setResultJson(String.valueOf(result));
        }
        return pipelineJobRepository.save(job);
    }

    @Transactional
    public PipelineJob markFailed(Long jobId, String errorMessage) {
        PipelineJob job = pipelineJobRepository.findById(jobId).orElseThrow();
        job.setStatus(PipelineJob.STATUS_FAILED);
        job.setErrorMessage(errorMessage);
        job.setCompletedAt(LocalDateTime.now());
        return pipelineJobRepository.save(job);
    }

    public Map<String, Object> toDto(PipelineJob job) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("job_id", job.getId());
        dto.put("book_id", job.getBookId());
        dto.put("job_type", job.getJobType());
        dto.put("status", job.getStatus());
        dto.put("scope_volume_id", job.getScopeVolumeId());
        dto.put("only_empty", job.getOnlyEmpty());
        dto.put("processed_count", job.getProcessedCount());
        dto.put("total_count", job.getTotalCount());
        dto.put("progress", calculateProgress(job));
        dto.put("error_message", job.getErrorMessage());
        dto.put("created_at", job.getCreatedAt());
        dto.put("started_at", job.getStartedAt());
        dto.put("completed_at", job.getCompletedAt());
        dto.put("result", parseResult(job.getResultJson()));
        return dto;
    }

    private void applyProgress(PipelineJob job, Map<String, Object> result) {
        Integer processed = firstInteger(result, "processed_count", "processed_pages", "titles");
        Integer total = firstInteger(result, "total_count", "total_pages", "candidate_pages");
        if (processed != null) {
            job.setProcessedCount(processed);
        }
        if (total != null) {
            job.setTotalCount(total);
        }
    }

    private Integer firstInteger(Map<String, Object> result, String... keys) {
        for (String key : keys) {
            Object value = result.get(key);
            if (value instanceof Number) {
                return ((Number) value).intValue();
            }
        }
        return null;
    }

    private int calculateProgress(PipelineJob job) {
        if (PipelineJob.STATUS_COMPLETED.equals(job.getStatus())) {
            return 100;
        }
        if (job.getTotalCount() == null || job.getTotalCount() <= 0) {
            return PipelineJob.STATUS_RUNNING.equals(job.getStatus()) ? 1 : 0;
        }
        int progress = (int) Math.floor(job.getProcessedCount() * 100.0 / job.getTotalCount());
        return Math.max(0, Math.min(progress, 99));
    }

    private Object parseResult(String resultJson) {
        if (resultJson == null || resultJson.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(resultJson, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return resultJson;
        }
    }

    public static class PipelineJobSubmission {
        private final PipelineJob job;
        private final boolean created;

        public PipelineJobSubmission(PipelineJob job, boolean created) {
            this.job = job;
            this.created = created;
        }

        public PipelineJob getJob() {
            return job;
        }

        public boolean isCreated() {
            return created;
        }
    }
}

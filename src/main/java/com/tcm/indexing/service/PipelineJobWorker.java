package com.tcm.indexing.service;

import com.tcm.indexing.entity.PipelineJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

@Slf4j
@Service
public class PipelineJobWorker {

    private final PipelineJobService pipelineJobService;
    private final PipelineService pipelineService;
    private final Executor pipelineJobExecutor;

    public PipelineJobWorker(PipelineJobService pipelineJobService,
                             PipelineService pipelineService,
                             @Qualifier("pipelineJobExecutor") Executor pipelineJobExecutor) {
        this.pipelineJobService = pipelineJobService;
        this.pipelineService = pipelineService;
        this.pipelineJobExecutor = pipelineJobExecutor;
    }

    public void submit(Long jobId) {
        try {
            CompletableFuture.runAsync(() -> execute(jobId), pipelineJobExecutor);
        } catch (TaskRejectedException e) {
            pipelineJobService.markFailed(jobId, "任务队列已满: " + e.getMessage());
            throw e;
        }
    }

    private void execute(Long jobId) {
        PipelineJob job = pipelineJobService.markRunning(jobId);
        try {
            Map<String, Object> result = runPipeline(job);
            pipelineJobService.markCompleted(jobId, result);
            log.info("Pipeline job {} completed: {}", jobId, job.getJobType());
        } catch (Exception e) {
            pipelineJobService.markFailed(jobId, e.getMessage());
            log.error("Pipeline job {} failed: {}", jobId, e.getMessage(), e);
        }
    }

    private Map<String, Object> runPipeline(PipelineJob job) {
        String jobType = job.getJobType();
        if (PipelineJob.TYPE_STEP1_OCR.equals(jobType)) {
            return pipelineService.step1BatchOcr(job.getBookId(), job.getScopeVolumeId(), Boolean.TRUE.equals(job.getOnlyEmpty()));
        }
        if (PipelineJob.TYPE_STEP2_HIERARCHY.equals(jobType)) {
            return pipelineService.step2BuildHierarchy(job.getBookId(), job.getScopeVolumeId());
        }
        if (PipelineJob.TYPE_STEP3_KEYWORDS.equals(jobType)) {
            return pipelineService.step3Top3Keywords(job.getBookId(), job.getScopeVolumeId(), Boolean.TRUE.equals(job.getOnlyEmpty()));
        }
        throw new IllegalArgumentException("未知流水线任务类型: " + jobType);
    }
}

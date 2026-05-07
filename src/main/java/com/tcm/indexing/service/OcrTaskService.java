package com.tcm.indexing.service;

import com.tcm.indexing.entity.OCRTask;
import com.tcm.indexing.repository.OCRTaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class OcrTaskService {

    private static final List<String> CLAIMABLE_STATUSES = List.of("pending", "failed");

    private final OCRTaskRepository ocrTaskRepository;

    public Optional<OCRTask> findById(Long taskId) {
        return ocrTaskRepository.findById(taskId);
    }

    @Transactional
    public Optional<OCRTask> claimTask(Long taskId) {
        int updated = ocrTaskRepository.claimTask(taskId, CLAIMABLE_STATUSES);
        if (updated == 0) {
            return Optional.empty();
        }
        return ocrTaskRepository.findById(taskId);
    }

    @Transactional
    public void markCompleted(Long taskId, String result) {
        ocrTaskRepository.markCompleted(taskId, result, LocalDateTime.now());
    }

    @Transactional
    public void markFailed(Long taskId, String errorMessage) {
        ocrTaskRepository.markFailed(taskId, errorMessage, LocalDateTime.now());
    }
}

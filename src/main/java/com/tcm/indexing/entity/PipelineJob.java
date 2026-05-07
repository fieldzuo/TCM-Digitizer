package com.tcm.indexing.entity;

import lombok.Data;

import javax.persistence.*;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "pipeline_jobs", indexes = {
        @Index(name = "idx_pipeline_job_book_status", columnList = "book_id, status"),
        @Index(name = "idx_pipeline_job_type_status", columnList = "job_type, status"),
        @Index(name = "idx_pipeline_job_created", columnList = "created_at")
})
public class PipelineJob {

    public static final String TYPE_STEP1_OCR = "STEP1_OCR";
    public static final String TYPE_STEP2_HIERARCHY = "STEP2_HIERARCHY";
    public static final String TYPE_STEP3_KEYWORDS = "STEP3_KEYWORDS";

    public static final String STATUS_QUEUED = "QUEUED";
    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_FAILED = "FAILED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "book_id", nullable = false)
    private Long bookId;

    @Column(name = "job_type", nullable = false, length = 50)
    private String jobType;

    @Column(nullable = false, length = 50)
    private String status = STATUS_QUEUED;

    @Column(name = "scope_volume_id")
    private Long scopeVolumeId;

    @Column(name = "only_empty", nullable = false)
    private Boolean onlyEmpty = false;

    @Column(name = "processed_count", nullable = false)
    private Integer processedCount = 0;

    @Column(name = "total_count", nullable = false)
    private Integer totalCount = 0;

    @Column(name = "result_json", columnDefinition = "TEXT")
    private String resultJson;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }
}

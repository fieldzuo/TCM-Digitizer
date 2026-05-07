package com.tcm.indexing.entity;

import javax.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "ocr_tasks", indexes = {
        @Index(name = "idx_ocr_task_status_created", columnList = "status, created_at"),
        @Index(name = "idx_ocr_task_book_status", columnList = "book_id, status")
})
public class OCRTask {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "book_id")
    private Long bookId;

    @Column(name = "file_path", nullable = false, length = 500)
    private String filePath;

    @Column(length = 50, columnDefinition = "VARCHAR(50) DEFAULT 'pending'")
    private String status = "pending";

    @Column(columnDefinition = "TEXT")
    private String result;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }
}

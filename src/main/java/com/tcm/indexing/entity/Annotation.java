package com.tcm.indexing.entity;

import javax.persistence.*;
import lombok.Data;
import lombok.ToString;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "annotations", indexes = {
        @Index(name = "idx_annotation_chapter_type", columnList = "chapter_id, annotation_type")
})
@ToString(exclude = "chapter")
public class Annotation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "chapter_id", nullable = false)
    private Chapter chapter;

    @Column(name = "chapter_id", insertable = false, updatable = false)
    private Long chapterId;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String text;

    @Column(name = "annotation_type", nullable = false, length = 50)
    private String annotationType;

    @Column(columnDefinition = "TEXT")
    private String position;

    @Column(columnDefinition = "TEXT")
    private String note;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "created_by", length = 100)
    private String createdBy;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }
}

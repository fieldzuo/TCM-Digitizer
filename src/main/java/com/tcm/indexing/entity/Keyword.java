package com.tcm.indexing.entity;

import javax.persistence.*;
import lombok.Data;
import lombok.ToString;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "keywords",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_keyword_book_text_type", columnNames = {"book_id", "keyword", "keyword_type"})
        },
        indexes = {
                @Index(name = "idx_keyword_book_type", columnList = "book_id, keyword_type")
        })
@ToString(exclude = "book")
public class Keyword {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "book_id", nullable = false)
    private Book book;

    @Column(name = "book_id", insertable = false, updatable = false)
    private Long bookId;

    @Column(nullable = false, length = 200)
    private String keyword;

    @Column(name = "keyword_type", nullable = false, length = 50)
    private String keywordType = "";

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(columnDefinition = "INTEGER DEFAULT 1")
    private Integer frequency = 1;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }
}

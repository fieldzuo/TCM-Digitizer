package com.tcm.indexing.entity;

import javax.persistence.*;
import lombok.Data;
import lombok.ToString;
import java.time.LocalDateTime;
import java.util.List;

@Data
@Entity
@Table(name = "chapters", indexes = {
        @Index(name = "idx_chapter_book_order", columnList = "book_id, order_num"),
        @Index(name = "idx_chapter_parent_order", columnList = "parent_id, order_num"),
        @Index(name = "idx_chapter_book_level", columnList = "book_id, level")
})
@ToString(exclude = {"book", "parent", "children", "annotations"})
public class Chapter {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "book_id", nullable = false)
    private Book book;

    @Column(name = "book_id", insertable = false, updatable = false)
    private Long bookId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id")
    private Chapter parent;

    @Column(name = "parent_id", insertable = false, updatable = false)
    private Long parentId;

    @OneToMany(mappedBy = "parent", cascade = CascadeType.ALL)
    @OrderBy("orderNum ASC")
    private List<Chapter> children;

    @Column(nullable = false, length = 500)
    private String title;

    @Column(columnDefinition = "INTEGER DEFAULT 1")
    private Integer level = 1;

    @Column(name = "order_num", columnDefinition = "INTEGER DEFAULT 0")
    private Integer orderNum = 0;

    @Column(columnDefinition = "TEXT")
    private String content;

    @Column(name = "simplified_content", columnDefinition = "TEXT")
    private String simplifiedContent;

    @Column(name = "title_candidate", length = 500)
    private String titleCandidate;

    @Column(name = "heading_keywords", columnDefinition = "TEXT")
    private String headingKeywords;

    @Column(name = "heading_candidate")
    private Boolean headingCandidate = false;

    @Column(columnDefinition = "TEXT")
    private String sentences;

    @Column(name = "page_start")
    private Integer pageStart;

    @Column(name = "page_end")
    private Integer pageEnd;

    @Column(name = "image_path", length = 500)
    private String imagePath;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @OneToMany(mappedBy = "chapter", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Annotation> annotations;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }
}

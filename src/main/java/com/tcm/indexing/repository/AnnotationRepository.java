package com.tcm.indexing.repository;

import com.tcm.indexing.entity.Annotation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public interface AnnotationRepository extends JpaRepository<Annotation, Long> {
    
    List<Annotation> findByChapterId(Long chapterId);
    
    @Modifying
    @Query("DELETE FROM Annotation a WHERE a.chapterId = :chapterId")
    void deleteByChapterId(@Param("chapterId") Long chapterId);
    
    @Modifying
    @Query("DELETE FROM Annotation a WHERE a.chapterId = :chapterId AND a.annotationType = :annotationType")
    void deleteByChapterIdAndAnnotationType(@Param("chapterId") Long chapterId, @Param("annotationType") String annotationType);
    
    @Query("SELECT DISTINCT a.chapterId FROM Annotation a WHERE a.chapterId IN :chapterIds AND a.annotationType = :annotationType")
    List<Long> findChapterIdsWithAnnotationType(@Param("chapterIds") List<Long> chapterIds, @Param("annotationType") String annotationType);
}


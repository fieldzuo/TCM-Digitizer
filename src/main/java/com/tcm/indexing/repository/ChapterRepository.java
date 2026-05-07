package com.tcm.indexing.repository;

import com.tcm.indexing.entity.Chapter;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface ChapterRepository extends JpaRepository<Chapter, Long> {
    
    List<Chapter> findByBookIdAndParentIdIsNullOrderByOrderNumAsc(Long bookId);
    
    List<Chapter> findByBookIdOrderByOrderNumAsc(Long bookId);
    
    List<Chapter> findByParentIdOrderByOrderNumAsc(Long parentId);
    
    @Query("SELECT MAX(c.orderNum) FROM Chapter c WHERE c.bookId = :bookId")
    Optional<Integer> findMaxOrderNumByBookId(@Param("bookId") Long bookId);
    
    @Query("SELECT c FROM Chapter c WHERE c.bookId = :bookId AND c.level = :level")
    List<Chapter> findByBookIdAndLevel(@Param("bookId") Long bookId, @Param("level") Integer level);
    
    @Query("SELECT c FROM Chapter c WHERE c.bookId = :bookId AND c.imagePath IS NOT NULL")
    List<Chapter> findByBookIdWithImage(@Param("bookId") Long bookId);
    
    @Modifying
    @Query("DELETE FROM Chapter c WHERE c.bookId = :bookId")
    void deleteByBookId(@Param("bookId") Long bookId);
}


package com.tcm.indexing.repository;

import com.tcm.indexing.entity.Keyword;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface KeywordRepository extends JpaRepository<Keyword, Long> {
    
    List<Keyword> findByBookId(Long bookId);
    
    Optional<Keyword> findByBookIdAndKeywordAndKeywordType(Long bookId, String keyword, String keywordType);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Keyword k SET k.frequency = k.frequency + :delta WHERE k.bookId = :bookId AND k.keyword = :keyword AND k.keywordType = :keywordType")
    int incrementFrequency(@Param("bookId") Long bookId,
                           @Param("keyword") String keyword,
                           @Param("keywordType") String keywordType,
                           @Param("delta") int delta);
}

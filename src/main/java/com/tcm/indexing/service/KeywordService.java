package com.tcm.indexing.service;

import com.tcm.indexing.entity.Book;
import com.tcm.indexing.entity.Keyword;
import com.tcm.indexing.repository.BookRepository;
import com.tcm.indexing.repository.KeywordRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class KeywordService {

    @lombok.Value
    public static class UpsertResult {
        Keyword keyword;
        boolean created;
    }

    private final KeywordRepository keywordRepository;
    private final BookRepository bookRepository;

    public List<Keyword> findByBookId(Long bookId) {
        return keywordRepository.findByBookId(bookId);
    }

    public Optional<Keyword> findById(Long id) {
        return keywordRepository.findById(id);
    }

    @Transactional
    public Keyword createOrIncrement(Long bookId, String keyword, String keywordType) {
        return createOrIncrementWithInfo(bookId, keyword, keywordType).getKeyword();
    }

    @Transactional
    public UpsertResult createOrIncrementWithInfo(Long bookId, String keyword, String keywordType) {
        String normalizedKeywordType = normalizeKeywordType(keywordType);
        int updated = keywordRepository.incrementFrequency(bookId, keyword, normalizedKeywordType, 1);
        if (updated > 0) {
            Keyword existing = keywordRepository.findByBookIdAndKeywordAndKeywordType(bookId, keyword, normalizedKeywordType)
                    .orElseThrow();
            return new UpsertResult(existing, false);
        }

        try {
            Book book = bookRepository.findById(bookId).orElseThrow();
            Keyword kw = new Keyword();
            kw.setBook(book);
            kw.setKeyword(keyword);
            kw.setKeywordType(normalizedKeywordType);
            kw.setFrequency(1);
            return new UpsertResult(keywordRepository.saveAndFlush(kw), true);
        } catch (DataIntegrityViolationException ex) {
            keywordRepository.incrementFrequency(bookId, keyword, normalizedKeywordType, 1);
            Keyword existing = keywordRepository.findByBookIdAndKeywordAndKeywordType(bookId, keyword, normalizedKeywordType)
                    .orElseThrow();
            return new UpsertResult(existing, false);
        }
    }

    @Transactional
    public Keyword update(Long id, String keyword, String keywordType, Integer frequency) {
        Keyword kw = keywordRepository.findById(id).orElseThrow();
        if (keyword != null) kw.setKeyword(keyword);
        if (keywordType != null) kw.setKeywordType(normalizeKeywordType(keywordType));
        if (frequency != null) kw.setFrequency(frequency);
        return keywordRepository.save(kw);
    }

    @Transactional
    public void deleteById(Long id) {
        keywordRepository.deleteById(id);
    }

    private String normalizeKeywordType(String keywordType) {
        return keywordType == null ? "" : keywordType.trim();
    }
}

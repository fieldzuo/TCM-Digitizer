package com.tcm.indexing.service;

import com.tcm.indexing.entity.Book;
import com.tcm.indexing.repository.BookRepository;
import com.tcm.indexing.repository.ChapterRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Service
@RequiredArgsConstructor
public class BookOrderService {

    private final BookRepository bookRepository;
    private final ChapterRepository chapterRepository;

    @Transactional
    public List<Integer> reserveNextOrderNumbers(Long bookId, int count) {
        if (count <= 0) {
            return Collections.emptyList();
        }

        Book book = bookRepository.findByIdForUpdate(bookId).orElseThrow();
        int currentMax = chapterRepository.findMaxOrderNumByBookId(bookId).orElse(0);
        int nextOrder = Math.max(
                book.getNextChapterOrder() != null ? book.getNextChapterOrder() : 1,
                currentMax + 1
        );

        book.setNextChapterOrder(nextOrder + count);
        bookRepository.save(book);

        List<Integer> orders = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            orders.add(nextOrder + i);
        }
        return orders;
    }
}

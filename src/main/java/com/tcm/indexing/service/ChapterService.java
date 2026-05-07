package com.tcm.indexing.service;

import com.tcm.indexing.config.FileConfig;
import com.tcm.indexing.entity.Annotation;
import com.tcm.indexing.entity.Book;
import com.tcm.indexing.entity.Chapter;
import com.tcm.indexing.repository.AnnotationRepository;
import com.tcm.indexing.repository.BookRepository;
import com.tcm.indexing.repository.ChapterRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.File;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChapterService {

    private final ChapterRepository chapterRepository;
    private final BookRepository bookRepository;
    private final AnnotationRepository annotationRepository;
    private final FileConfig fileConfig;

    public List<Chapter> findRootChapters(Long bookId) {
        return chapterRepository.findByBookIdAndParentIdIsNullOrderByOrderNumAsc(bookId);
    }

    public List<Chapter> findAllByBookId(Long bookId) {
        return chapterRepository.findByBookIdOrderByOrderNumAsc(bookId);
    }

    public Optional<Chapter> findById(Long id) {
        return chapterRepository.findById(id);
    }

    @Transactional
    public Chapter save(Chapter chapter) {
        return chapterRepository.save(chapter);
    }

    @Transactional
    public Chapter create(Long bookId, Long parentId, String title, Integer level, Integer orderNum,
                          String content, Integer pageStart, Integer pageEnd, String imagePath) {
        Book book = bookRepository.findById(bookId).orElseThrow();
        
        Chapter chapter = new Chapter();
        chapter.setBook(book);
        chapter.setTitle(title);
        chapter.setLevel(level != null ? level : 1);
        chapter.setOrderNum(orderNum != null ? orderNum : 0);
        chapter.setContent(content);
        chapter.setPageStart(pageStart);
        chapter.setPageEnd(pageEnd);
        chapter.setImagePath(imagePath);

        if (parentId != null) {
            Chapter parent = chapterRepository.findById(parentId).orElse(null);
            chapter.setParent(parent);
        }

        return chapterRepository.save(chapter);
    }

    @Transactional
    public void deleteWithChildren(Long chapterId) {
        Chapter chapter = chapterRepository.findById(chapterId).orElseThrow();
        deleteRecursive(chapter);
    }

    private void deleteRecursive(Chapter chapter) {
        if (chapter.getChildren() != null) {
            for (Chapter child : new ArrayList<>(chapter.getChildren())) {
                deleteRecursive(child);
            }
        }
        annotationRepository.deleteByChapterId(chapter.getId());
        chapterRepository.delete(chapter);
    }

    @Transactional
    public int batchMove(List<Long> chapterIds, Long targetParentId) {
        int count = 0;
        Chapter targetParent = targetParentId != null ? 
                chapterRepository.findById(targetParentId).orElse(null) : null;

        for (Long id : chapterIds) {
            Chapter ch = chapterRepository.findById(id).orElse(null);
            if (ch != null && !id.equals(targetParentId)) {
                ch.setParent(targetParent);
                chapterRepository.save(ch);
                count++;
            }
        }
        return count;
    }

    /**
     * 获取章节的图片URL
     */
    public String getImageUrl(Chapter chapter) {
        if (chapter.getImagePath() == null) return null;
        
        if (new File(chapter.getImagePath()).isAbsolute()) {
            return "/api/chapters/" + chapter.getId() + "/image";
        } else {
            return "/api/uploads/" + chapter.getImagePath();
        }
    }

    /**
     * 获取章节图片的实际文件路径
     */
    public String getImageFilePath(Chapter chapter) {
        if (chapter.getImagePath() == null) return null;
        
        if (new File(chapter.getImagePath()).isAbsolute()) {
            return chapter.getImagePath();
        } else {
            return new File(fileConfig.getUploadDir(), chapter.getImagePath()).getAbsolutePath();
        }
    }

    /**
     * 构建章节树
     */
    public List<Map<String, Object>> buildChapterTree(Long bookId) {
        List<Chapter> rootChapters = findRootChapters(bookId);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Chapter ch : rootChapters) {
            result.add(buildTreeNode(ch));
        }
        return result;
    }

    private Map<String, Object> buildTreeNode(Chapter chapter) {
        Map<String, Object> node = new HashMap<>();
        node.put("id", chapter.getId());
        node.put("title", chapter.getTitle());
        node.put("level", chapter.getLevel());
        node.put("order_num", chapter.getOrderNum());
        node.put("title_candidate", chapter.getTitleCandidate());
        node.put("heading_keywords", chapter.getHeadingKeywords());
        node.put("heading_candidate", chapter.getHeadingCandidate());
        node.put("page_start", chapter.getPageStart());
        node.put("page_end", chapter.getPageEnd());

        // 提取图片编号
        if (chapter.getImagePath() != null) {
            String basename = new File(chapter.getImagePath()).getName();
            int dotIndex = basename.lastIndexOf('.');
            node.put("image_code", dotIndex > 0 ? basename.substring(0, dotIndex) : basename);
        }

        List<Map<String, Object>> children = new ArrayList<>();
        if (chapter.getChildren() != null) {
            for (Chapter child : chapter.getChildren()) {
                children.add(buildTreeNode(child));
            }
        }
        node.put("children", children);

        return node;
    }
}

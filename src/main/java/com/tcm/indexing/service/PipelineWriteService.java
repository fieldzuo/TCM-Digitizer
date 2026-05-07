package com.tcm.indexing.service;

import com.tcm.indexing.entity.Annotation;
import com.tcm.indexing.entity.Chapter;
import com.tcm.indexing.repository.AnnotationRepository;
import com.tcm.indexing.repository.ChapterRepository;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class PipelineWriteService {

    @Value
    public static class KeywordUpdateStats {
        int annotationsCreated;
        int keywordsCreated;
    }

    private final ChapterRepository chapterRepository;
    private final AnnotationRepository annotationRepository;
    private final KeywordService keywordService;

    @Transactional
    public void saveOcrExtraction(Long chapterId,
                                  String normalizedText,
                                  String titleCandidate,
                                  List<String> headingKeywords,
                                  boolean headingCandidate) {
        Chapter chapter = chapterRepository.findById(chapterId).orElseThrow();
        chapter.setContent(normalizedText);
        chapter.setSimplifiedContent(normalizedText);
        chapter.setSentences(null);
        chapter.setTitleCandidate(titleCandidate == null || titleCandidate.isBlank() ? null : titleCandidate);
        chapter.setHeadingKeywords(headingKeywords == null || headingKeywords.isEmpty() ? null : String.join(" | ", headingKeywords));
        chapter.setHeadingCandidate(headingCandidate);
        chapterRepository.save(chapter);
    }

    @Transactional
    public void saveChapterText(Long chapterId, String text) {
        Chapter chapter = chapterRepository.findById(chapterId).orElseThrow();
        chapter.setContent(text);
        chapter.setSimplifiedContent(text);
        chapter.setSentences(null);
        chapterRepository.save(chapter);
        annotationRepository.deleteByChapterId(chapterId);
    }

    @Transactional
    public KeywordUpdateStats replacePageKeywords(Long chapterId, List<String> keywords) {
        Chapter chapter = chapterRepository.findById(chapterId).orElseThrow();
        annotationRepository.deleteByChapterIdAndAnnotationType(chapterId, "页关键词");

        List<Annotation> annotations = new ArrayList<>(keywords.size());
        int keywordsCreated = 0;
        for (String keyword : keywords) {
            Annotation annotation = new Annotation();
            annotation.setChapter(chapter);
            annotation.setText(keyword);
            annotation.setAnnotationType("页关键词");
            annotations.add(annotation);

            KeywordService.UpsertResult upsertResult =
                    keywordService.createOrIncrementWithInfo(chapter.getBookId(), keyword, "页关键词");
            if (upsertResult.isCreated()) {
                keywordsCreated++;
            }
        }

        if (!annotations.isEmpty()) {
            annotationRepository.saveAll(annotations);
        }
        return new KeywordUpdateStats(annotations.size(), keywordsCreated);
    }

    @Transactional
    public void saveHierarchy(List<Chapter> chapters) {
        chapterRepository.saveAll(chapters);
    }
}

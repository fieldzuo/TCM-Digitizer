package com.tcm.indexing.service;

import com.tcm.indexing.entity.Annotation;
import com.tcm.indexing.entity.Chapter;
import com.tcm.indexing.repository.AnnotationRepository;
import com.tcm.indexing.repository.ChapterRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class AnnotationService {

    private final AnnotationRepository annotationRepository;
    private final ChapterRepository chapterRepository;

    public List<Annotation> findByChapterId(Long chapterId) {
        return annotationRepository.findByChapterId(chapterId);
    }

    public Optional<Annotation> findById(Long id) {
        return annotationRepository.findById(id);
    }

    @Transactional
    public Annotation create(Long chapterId, String text, String annotationType, String position) {
        Chapter chapter = chapterRepository.findById(chapterId).orElseThrow();
        Annotation ann = new Annotation();
        ann.setChapter(chapter);
        ann.setText(text);
        ann.setAnnotationType(annotationType);
        ann.setPosition(position);
        return annotationRepository.save(ann);
    }

    @Transactional
    public Annotation update(Long id, String text, String annotationType) {
        Annotation ann = annotationRepository.findById(id).orElseThrow();
        if (text != null) ann.setText(text);
        if (annotationType != null) ann.setAnnotationType(annotationType);
        return annotationRepository.save(ann);
    }

    @Transactional
    public void deleteById(Long id) {
        annotationRepository.deleteById(id);
    }

    @Transactional
    public void deleteByChapterId(Long chapterId) {
        annotationRepository.deleteByChapterId(chapterId);
    }

    @Transactional
    public void deleteByChapterIdAndType(Long chapterId, String annotationType) {
        annotationRepository.deleteByChapterIdAndAnnotationType(chapterId, annotationType);
    }
}


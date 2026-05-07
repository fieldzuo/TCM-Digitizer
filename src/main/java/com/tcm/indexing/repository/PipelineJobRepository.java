package com.tcm.indexing.repository;

import com.tcm.indexing.entity.PipelineJob;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface PipelineJobRepository extends JpaRepository<PipelineJob, Long> {

    @Query("SELECT j FROM PipelineJob j " +
            "WHERE j.bookId = :bookId " +
            "AND j.jobType = :jobType " +
            "AND ((j.scopeVolumeId IS NULL AND :scopeVolumeId IS NULL) OR j.scopeVolumeId = :scopeVolumeId) " +
            "AND j.onlyEmpty = :onlyEmpty " +
            "AND j.status IN :statuses " +
            "ORDER BY j.createdAt DESC")
    List<PipelineJob> findActiveJobs(
            @Param("bookId") Long bookId,
            @Param("jobType") String jobType,
            @Param("scopeVolumeId") Long scopeVolumeId,
            @Param("onlyEmpty") Boolean onlyEmpty,
            @Param("statuses") Collection<String> statuses);
}

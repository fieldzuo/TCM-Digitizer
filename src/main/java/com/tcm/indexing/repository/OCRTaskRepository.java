package com.tcm.indexing.repository;

import com.tcm.indexing.entity.OCRTask;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;

@Repository
public interface OCRTaskRepository extends JpaRepository<OCRTask, Long> {

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE OCRTask t SET t.status = 'processing', t.errorMessage = null, t.completedAt = null WHERE t.id = :taskId AND t.status IN :claimableStatuses")
    int claimTask(@Param("taskId") Long taskId, @Param("claimableStatuses") Collection<String> claimableStatuses);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE OCRTask t SET t.status = 'completed', t.result = :result, t.errorMessage = null, t.completedAt = :completedAt WHERE t.id = :taskId")
    int markCompleted(@Param("taskId") Long taskId,
                      @Param("result") String result,
                      @Param("completedAt") LocalDateTime completedAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE OCRTask t SET t.status = 'failed', t.errorMessage = :errorMessage, t.completedAt = :completedAt WHERE t.id = :taskId")
    int markFailed(@Param("taskId") Long taskId,
                   @Param("errorMessage") String errorMessage,
                   @Param("completedAt") LocalDateTime completedAt);
}

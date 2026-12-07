package com.warehouse.order.repository;

import com.warehouse.order.entity.OrderReassignmentJob;
import com.warehouse.order.entity.OrderReassignmentJobStage;
import com.warehouse.order.entity.OrderReassignmentJobStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.time.LocalDateTime;
import java.util.List;

public interface OrderReassignmentJobRepository extends JpaRepository<OrderReassignmentJob, Long> {

    boolean existsByEventId(String eventId);

    boolean existsByOrderIdAndStatusIn(
            Long orderId,
            Collection<OrderReassignmentJobStatus> statuses);

    @Query("""
            select job.id
            from OrderReassignmentJob job
            where (job.status = :pending and job.nextAttemptAt <= :now)
               or (job.status = :processing and job.leaseUntil <= :now)
            order by job.nextAttemptAt asc
            """)
    List<Long> findDueJobIds(
            @Param("pending") OrderReassignmentJobStatus pending,
            @Param("processing") OrderReassignmentJobStatus processing,
            @Param("now") LocalDateTime now,
            org.springframework.data.domain.Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("""
            update OrderReassignmentJob job
            set job.status = :processing,
                job.leaseUntil = :leaseUntil,
                job.leaseToken = :leaseToken,
                job.attemptCount = job.attemptCount + 1,
                job.updatedAt = :now
            where job.id = :id
              and ((job.status = :pending and job.nextAttemptAt <= :now)
                or (job.status = :processing and job.leaseUntil <= :now))
            """)
    int claimDueJob(
            @Param("id") Long id,
            @Param("pending") OrderReassignmentJobStatus pending,
            @Param("processing") OrderReassignmentJobStatus processing,
            @Param("now") LocalDateTime now,
            @Param("leaseUntil") LocalDateTime leaseUntil,
            @Param("leaseToken") String leaseToken);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("""
            update OrderReassignmentJob job
            set job.stage = :stage,
                job.candidateRobotId = :candidateRobotId,
                job.updatedAt = :now
            where job.id = :id
              and job.status = :processing
              and job.leaseToken = :leaseToken
            """)
    int updateProgress(
            @Param("id") Long id,
            @Param("processing") OrderReassignmentJobStatus processing,
            @Param("leaseToken") String leaseToken,
            @Param("stage") OrderReassignmentJobStage stage,
            @Param("candidateRobotId") Long candidateRobotId,
            @Param("now") LocalDateTime now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("""
            update OrderReassignmentJob job
            set job.status = :pending,
                job.nextAttemptAt = :nextAttemptAt,
                job.lastError = :lastError,
                job.stage = :stage,
                job.candidateRobotId = :candidateRobotId,
                job.leaseUntil = null,
                job.leaseToken = null,
                job.updatedAt = :now
            where job.id = :id
              and job.status = :processing
              and job.leaseToken = :leaseToken
            """)
    int scheduleRetry(
            @Param("id") Long id,
            @Param("processing") OrderReassignmentJobStatus processing,
            @Param("pending") OrderReassignmentJobStatus pending,
            @Param("leaseToken") String leaseToken,
            @Param("nextAttemptAt") LocalDateTime nextAttemptAt,
            @Param("lastError") String lastError,
            @Param("stage") OrderReassignmentJobStage stage,
            @Param("candidateRobotId") Long candidateRobotId,
            @Param("now") LocalDateTime now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("""
            update OrderReassignmentJob job
            set job.status = :terminalStatus,
                job.leaseUntil = null,
                job.leaseToken = null,
                job.updatedAt = :now
            where job.id = :id
              and job.status = :processing
              and job.leaseToken = :leaseToken
            """)
    int finishJob(
            @Param("id") Long id,
            @Param("processing") OrderReassignmentJobStatus processing,
            @Param("terminalStatus") OrderReassignmentJobStatus terminalStatus,
            @Param("leaseToken") String leaseToken,
            @Param("now") LocalDateTime now);
}

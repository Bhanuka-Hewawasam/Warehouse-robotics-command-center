package com.warehouse.order.repository;

import com.warehouse.order.entity.OrderEventOutbox;
import com.warehouse.order.entity.OrderEventOutboxStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface OrderEventOutboxRepository extends JpaRepository<OrderEventOutbox, Long> {

    Optional<OrderEventOutbox> findBySourceJobId(Long sourceJobId);

    @Query("""
            select event.id
            from OrderEventOutbox event
            where event.status = :pending
              and event.nextAttemptAt <= :now
              and (event.leaseUntil is null or event.leaseUntil <= :now)
            order by event.nextAttemptAt asc, event.id asc
            """)
    List<Long> findDueEventIds(
            @Param("pending") OrderEventOutboxStatus pending,
            @Param("now") LocalDateTime now,
            Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("""
            update OrderEventOutbox event
            set event.leaseUntil = :leaseUntil,
                event.leaseToken = :leaseToken,
                event.attemptCount = event.attemptCount + 1
            where event.id = :id
              and event.status = :pending
              and event.nextAttemptAt <= :now
              and (event.leaseUntil is null or event.leaseUntil <= :now)
            """)
    int claimDueEvent(
            @Param("id") Long id,
            @Param("pending") OrderEventOutboxStatus pending,
            @Param("now") LocalDateTime now,
            @Param("leaseUntil") LocalDateTime leaseUntil,
            @Param("leaseToken") String leaseToken);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("""
            update OrderEventOutbox event
            set event.status = :published,
                event.publishedAt = :publishedAt,
                event.lastError = null,
                event.leaseUntil = null,
                event.leaseToken = null
            where event.id = :id
              and event.status = :pending
              and event.leaseToken = :leaseToken
            """)
    int markPublished(
            @Param("id") Long id,
            @Param("pending") OrderEventOutboxStatus pending,
            @Param("published") OrderEventOutboxStatus published,
            @Param("leaseToken") String leaseToken,
            @Param("publishedAt") LocalDateTime publishedAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("""
            update OrderEventOutbox event
            set event.status = :newStatus,
                event.nextAttemptAt = :nextAttemptAt,
                event.lastError = :lastError,
                event.leaseUntil = null,
                event.leaseToken = null
            where event.id = :id
              and event.status = :pending
              and event.leaseToken = :leaseToken
            """)
    int recordAttemptFailure(
            @Param("id") Long id,
            @Param("pending") OrderEventOutboxStatus pending,
            @Param("newStatus") OrderEventOutboxStatus newStatus,
            @Param("leaseToken") String leaseToken,
            @Param("nextAttemptAt") LocalDateTime nextAttemptAt,
            @Param("lastError") String lastError);
}

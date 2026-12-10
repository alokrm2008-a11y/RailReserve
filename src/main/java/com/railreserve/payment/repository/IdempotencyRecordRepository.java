package com.railreserve.payment.repository;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.railreserve.payment.entity.IdempotencyRecord;

@Repository
public interface IdempotencyRecordRepository
        extends JpaRepository<IdempotencyRecord, Long> {

    @Modifying
    @Transactional
    @Query(value = """
        INSERT IGNORE INTO idempotency_records
        (
            user_id,
            idempotency_key,
            operation_type,
            request_hash,
            status,
            expires_at
        )
        VALUES
        (
            :userId,
            :idempotencyKey,
            :operationType,
            :requestHash,
            'IN_PROGRESS',
            :expiresAt
        )
        """, nativeQuery = true)
    int insertIfAbsent(
            @Param("userId") Long userId,
            @Param("idempotencyKey") String idempotencyKey,
            @Param("operationType") String operationType,
            @Param("requestHash") String requestHash,
            @Param("expiresAt") LocalDateTime expiresAt
    );

    @Query("""
        SELECT r
        FROM IdempotencyRecord r
        WHERE r.userId = :userId
          AND r.operationType = :operationType
          AND r.idempotencyKey = :idempotencyKey
        """)
    Optional<IdempotencyRecord> findRecord(
            @Param("userId") Long userId,
            @Param("operationType") String operationType,
            @Param("idempotencyKey") String idempotencyKey
    );
}
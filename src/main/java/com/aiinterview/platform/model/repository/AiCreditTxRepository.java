package com.aiinterview.platform.model.repository;

import com.aiinterview.platform.model.entity.AiCreditTx;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface AiCreditTxRepository extends JpaRepository<AiCreditTx, Long> {

    @Query("select t.user.id from AiCreditTx t where t.requestId = :requestId and t.entryType = 'RESERVE'")
    Optional<Long> findReservationUserId(@Param("requestId") String requestId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from AiCreditTx t where t.requestId = :requestId and t.entryType = 'RESERVE'")
    Optional<AiCreditTx> findReservationForUpdate(@Param("requestId") String requestId);

    @Query("select t.requestId from AiCreditTx t where t.entryType = 'RESERVE' and t.status = :status order by t.user.id, t.id")
    List<String> findReservationRequestsByStatus(@Param("status") String status);

    Optional<AiCreditTx> findFirstByRequestIdAndEntryType(String requestId, String entryType);

    Optional<AiCreditTx> findFirstByIdempotencyKey(String idempotencyKey);

    Optional<AiCreditTx> findFirstByUserIdAndIdempotencyKey(Long userId, String idempotencyKey);

    Optional<AiCreditTx> findFirstByUserIdAndIdempotencyKeyAndEntryType(
            Long userId, String idempotencyKey, String entryType);

    List<AiCreditTx> findByRequestIdOrderByIdAsc(String requestId);

    List<AiCreditTx> findByStatusAndExpiresAtBefore(String status, LocalDateTime now);
}

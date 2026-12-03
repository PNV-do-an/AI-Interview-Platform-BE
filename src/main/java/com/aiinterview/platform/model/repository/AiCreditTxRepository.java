package com.aiinterview.platform.model.repository;

import com.aiinterview.platform.model.entity.AiCreditTx;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface AiCreditTxRepository extends JpaRepository<AiCreditTx, Long> {

    Optional<AiCreditTx> findFirstByRequestIdAndEntryType(String requestId, String entryType);

    Optional<AiCreditTx> findFirstByIdempotencyKey(String idempotencyKey);

    List<AiCreditTx> findByRequestIdOrderByIdAsc(String requestId);

    List<AiCreditTx> findByStatusAndExpiresAtBefore(String status, LocalDateTime now);
}

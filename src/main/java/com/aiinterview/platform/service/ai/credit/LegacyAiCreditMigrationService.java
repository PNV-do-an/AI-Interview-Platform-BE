package com.aiinterview.platform.service.ai.credit;

import com.aiinterview.platform.model.entity.*;
import com.aiinterview.platform.model.repository.AiCreditBalanceRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Explicit/lazy cutover only: no startup runner, scheduler, or deletion of legacy rows. */
@Service
@RequiredArgsConstructor
public class LegacyAiCreditMigrationService {
    public static final long MICRO_PER_CREDIT = 1_000_000L;
    public static final String ENTRY = "LEGACY_MIGRATION";
    public static final String MARKER = "LEGACY_CUTOVER";
    private final EntityManager entityManager;
    private final AiCreditBalanceRepository balanceRepository;

    /** Joins the caller transaction. Call before any balance lock; failures roll back all writes. */
    @Transactional
    public void migrateUser(User user) {
        User locked = entityManager.find(User.class, user.getId(), LockModeType.PESSIMISTIC_WRITE);
        if (locked == null) throw new IllegalArgumentException("User does not exist");
        AiCreditBalance balance = balanceRepository.findByUserIdForUpdate(user.getId())
                .orElseGet(() -> balanceRepository.save(AiCreditBalance.builder()
                        .user(locked).balanceMicro(0L).build()));
        List<AiCreditLedger> legacy = entityManager.createQuery(
                "select l from AiCreditLedger l where l.user.id = :userId order by l.id", AiCreditLedger.class)
                .setParameter("userId", user.getId()).getResultList();
        List<AiCreditTx> imported = entityManager.createQuery(
                "select t from AiCreditTx t where t.user.id = :userId and t.entryType = :type", AiCreditTx.class)
                .setParameter("userId", user.getId()).setParameter("type", ENTRY).getResultList();
        boolean cutover = !entityManager.createQuery(
                "select t from AiCreditTx t where t.user.id = :userId and t.entryType = :type", AiCreditTx.class)
                .setParameter("userId", user.getId()).setParameter("type", MARKER).getResultList().isEmpty();
        Map<String, AiCreditTx> byRequest = new HashMap<>();
        for (AiCreditTx tx : imported) {
            if (byRequest.put(tx.getRequestId(), tx) != null) throw mismatch();
        }
        long expected = 0L;
        long added = 0L;
        long runningBalance = balance.getBalanceMicro();
        for (AiCreditLedger row : legacy) {
            long amount = Math.multiplyExact((long) row.getAmount(), MICRO_PER_CREDIT);
            expected = Math.addExact(expected, amount);
            String requestId = "legacy:" + row.getId();
            AiCreditTx existing = byRequest.remove(requestId);
            if (existing != null) {
                if (existing.getAmountMicro() == null || existing.getAmountMicro() != amount) throw mismatch();
            } else {
                // Any old-writer activity after cutover is an audit failure, including initially empty users.
                if (cutover) throw mismatch();
                added = Math.addExact(added, amount);
                runningBalance = Math.addExact(runningBalance, amount);
                entityManager.persist(AiCreditTx.builder().user(locked).requestId(requestId)
                        .entryType(ENTRY).status("MIGRATED").amountMicro(amount)
                        .balanceAfterMicro(runningBalance).build());
            }
        }
        if (!byRequest.isEmpty()) throw mismatch();
        long newBalance = Math.addExact(balance.getBalanceMicro(), added);
        if (newBalance < 0) throw mismatch();
        balance.setBalanceMicro(newBalance);
        balanceRepository.save(balance);
        if (!cutover) {
            entityManager.persist(AiCreditTx.builder().user(locked)
                    .requestId("legacy-cutover:" + user.getId()).entryType(MARKER)
                    .status("MIGRATED").amountMicro(0L).balanceAfterMicro(newBalance).build());
        }
        entityManager.flush();
        long migratedSum = sum(user, ENTRY);
        long ledgerSum = sum(user, null);
        if (migratedSum != expected || ledgerSum != newBalance) throw mismatch();
    }

    private long sum(User user, String type) {
        var query = entityManager.createQuery("select t.amountMicro from AiCreditTx t where t.user.id = :userId"
                + (type == null ? "" : " and t.entryType = :type"), Long.class)
                .setParameter("userId", user.getId());
        if (type != null) query.setParameter("type", type);
        long total = 0;
        for (Long value : query.getResultList()) total = Math.addExact(total, value);
        return total;
    }

    private IllegalStateException mismatch() {
        return new IllegalStateException("Legacy AI credit audit mismatch; migration rolled back");
    }
}

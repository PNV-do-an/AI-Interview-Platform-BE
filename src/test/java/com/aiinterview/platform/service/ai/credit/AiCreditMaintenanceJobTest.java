package com.aiinterview.platform.service.ai.credit;

import com.aiinterview.platform.config.AiCreditProperties;
import com.aiinterview.platform.model.entity.AiCreditBalance;
import com.aiinterview.platform.model.entity.AiCreditPeriod;
import com.aiinterview.platform.model.entity.AiCreditTx;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.repository.AiCreditBalanceRepository;
import com.aiinterview.platform.model.repository.AiCreditPeriodRepository;
import com.aiinterview.platform.model.repository.AiCreditTxRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Job đối soát reservation treo (AC-RESERVE-03): quá {@code expires_at} thì
 * chuyển {@code EXPIRED} và hoàn 100%, không đụng reservation còn hạn.
 *
 * <p>Dùng {@link CreditLedgerService} thật với repository mock (giả lập
 * {@code findByStatusAndExpiresAtBefore}) để kiểm chứng số dư/bút toán thật.</p>
 */
class AiCreditMaintenanceJobTest {

    private static final String FEATURE = "SCAN_CV_UPLOAD";
    private static final long GRANT = 20_000_000L;
    private static final long RESERVE = 1_768_800L;

    private AiCreditBalanceRepository balanceRepository;
    private AiCreditPeriodRepository periodRepository;
    private AiCreditTxRepository txRepository;
    private CreditLedgerService ledgerService;
    private AiCreditMaintenanceJob job;

    private User user;
    private AiCreditBalance balance;
    private List<AiCreditTx> ledger;
    private AtomicReference<AiCreditPeriod> periodRef;

    @BeforeEach
    void setUp() {
        user = User.builder().id(1L).email("user@example.com").password("x").fullName("Test User").build();
        balance = AiCreditBalance.builder().user(user).balanceMicro(0L).build();
        ledger = new ArrayList<>();
        periodRef = new AtomicReference<>();

        balanceRepository = mock(AiCreditBalanceRepository.class);
        periodRepository = mock(AiCreditPeriodRepository.class);
        txRepository = mock(AiCreditTxRepository.class);
        AiCreditProperties properties = new AiCreditProperties();
        ledgerService = new CreditLedgerService(balanceRepository, periodRepository, txRepository, properties);
        job = new AiCreditMaintenanceJob(ledgerService);

        when(balanceRepository.findByUserIdForUpdate(1L)).thenReturn(Optional.of(balance));
        when(balanceRepository.findByUserId(1L)).thenReturn(Optional.of(balance));
        when(balanceRepository.save(any(AiCreditBalance.class))).thenAnswer(inv -> inv.getArgument(0));

        when(periodRepository.findByUserIdAndPeriod(anyLong(), anyString()))
                .thenAnswer(inv -> Optional.ofNullable(periodRef.get()));
        when(periodRepository.save(any(AiCreditPeriod.class))).thenAnswer(inv -> {
            AiCreditPeriod period = inv.getArgument(0);
            periodRef.set(period);
            return period;
        });

        when(txRepository.save(any(AiCreditTx.class))).thenAnswer(inv -> {
            AiCreditTx tx = inv.getArgument(0);
            if (ledger.stream().noneMatch(existing -> existing == tx)) {
                ledger.add(tx);
            }
            return tx;
        });
        when(txRepository.findFirstByRequestIdAndEntryType(anyString(), anyString()))
                .thenAnswer(inv -> {
                    String requestId = inv.getArgument(0);
                    String entryType = inv.getArgument(1);
                    return ledger.stream()
                            .filter(tx -> entryType.equals(tx.getEntryType()) && requestId.equals(tx.getRequestId()))
                            .findFirst();
                });
        when(txRepository.findReservationForUpdate(anyString())).thenAnswer(inv -> {
            String requestId = inv.getArgument(0);
            return ledger.stream().filter(tx -> CreditLedgerService.ENTRY_RESERVE.equals(tx.getEntryType())
                            && requestId.equals(tx.getRequestId())).findFirst();
        });
        // Giả lập truy vấn job: RESERVED và expires_at < now
        when(txRepository.findByStatusAndExpiresAtBefore(eq(CreditLedgerService.STATUS_RESERVED),
                any(LocalDateTime.class))).thenAnswer(inv -> {
                    LocalDateTime now = inv.getArgument(1);
                    return ledger.stream()
                            .filter(tx -> CreditLedgerService.STATUS_RESERVED.equals(tx.getStatus()))
                            .filter(tx -> tx.getExpiresAt() != null && tx.getExpiresAt().isBefore(now))
                            .toList();
                });
    }

    @Test
    void reservationPastExpiresAtBecomesExpiredAndIsFullyRefunded() {
        // Arrange: reservation đã quá TTL (ví dụ JVM restart giữa lúc gọi AI)
        seedGrant(GRANT);
        AiCreditTx reserve = ledgerService.reserve(user, FEATURE, "req-old", null, RESERVE, 120);
        assertThat(balance.getBalanceMicro()).isEqualTo(GRANT - RESERVE);
        reserve.setExpiresAt(LocalDateTime.now().minusSeconds(300));

        // Act
        job.expireStaleReservations();

        // Assert: hoàn đủ 100%, bút toán EXPIRE có dấu dương, invariant giữ nguyên
        assertThat(reserve.getStatus()).isEqualTo(CreditLedgerService.STATUS_EXPIRED);
        assertThat(balance.getBalanceMicro()).isEqualTo(GRANT);
        assertThat(ledgerSum()).isEqualTo(balance.getBalanceMicro());
        AiCreditTx expire = findEntry("req-old", CreditLedgerService.ENTRY_EXPIRE);
        assertThat(expire).isNotNull();
        assertThat(expire.getAmountMicro()).isEqualTo(RESERVE);
        assertThat(expire.getStatus()).isEqualTo(CreditLedgerService.STATUS_EXPIRED);
    }

    @Test
    void reservationStillWithinTtlIsLeftUntouched() {
        // Arrange: reservation còn hạn
        seedGrant(GRANT);
        AiCreditTx reserve = ledgerService.reserve(user, FEATURE, "req-live", null, RESERVE, 120);

        // Act
        job.expireStaleReservations();

        // Assert
        assertThat(reserve.getStatus()).isEqualTo(CreditLedgerService.STATUS_RESERVED);
        assertThat(balance.getBalanceMicro()).isEqualTo(GRANT - RESERVE);
        assertThat(findEntry("req-live", CreditLedgerService.ENTRY_EXPIRE)).isNull();
    }

    @Test
    void repositoryFailureDoesNotKillScheduler() {
        // Arrange: DB lỗi tạm thời
        when(txRepository.findByStatusAndExpiresAtBefore(anyString(), any(LocalDateTime.class)))
                .thenThrow(new IllegalStateException("db down"));

        // Act + Assert: job chỉ log lỗi, không ném ra để vòng sau còn chạy
        assertThatCode(() -> job.expireStaleReservations()).doesNotThrowAnyException();
    }

    private void seedGrant(long amountMicro) {
        balance.setBalanceMicro(amountMicro);
        ledger.add(AiCreditTx.builder()
                .requestId("seed-grant")
                .entryType(CreditLedgerService.ENTRY_GRANT)
                .amountMicro(amountMicro)
                .balanceAfterMicro(amountMicro)
                .status(CreditLedgerService.STATUS_GRANTED)
                .user(user)
                .build());
    }

    private AiCreditTx findEntry(String requestId, String entryType) {
        return ledger.stream()
                .filter(tx -> requestId.equals(tx.getRequestId()) && entryType.equals(tx.getEntryType()))
                .findFirst()
                .orElse(null);
    }

    private long ledgerSum() {
        return ledger.stream().mapToLong(AiCreditTx::getAmountMicro).sum();
    }
}

package com.aiinterview.platform.service.ai.credit;

import com.aiinterview.platform.common.exception.AiCreditInsufficientException;
import com.aiinterview.platform.common.exception.AiRequestConflictException;
import com.aiinterview.platform.config.AiCreditProperties;
import com.aiinterview.platform.model.entity.AiCreditBalance;
import com.aiinterview.platform.model.entity.AiCreditPeriod;
import com.aiinterview.platform.model.entity.AiCreditTx;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.repository.AiCreditBalanceRepository;
import com.aiinterview.platform.model.repository.AiCreditPeriodRepository;
import com.aiinterview.platform.model.repository.AiCreditTxRepository;
import com.aiinterview.platform.service.ai.credit.model.AiSettleResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Invariant của sổ cái: balance = SUM(amount_micro), balance >= 0, settle 1 lần.
 *
 * <p>Mỗi test chia 3 khối comment Arrange → Act → Assert.</p>
 */
class CreditLedgerServiceTest {

    private static final String FEATURE = "SCAN_CV_UPLOAD";
    private static final long RESERVE = 1_768_800L;

    private AiCreditBalanceRepository balanceRepository;
    private AiCreditPeriodRepository periodRepository;
    private AiCreditTxRepository txRepository;
    private CreditLedgerService service;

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
        service = new CreditLedgerService(balanceRepository, periodRepository, txRepository,
                new AiCreditProperties());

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
                            .filter(tx -> entryType.equals(tx.getEntryType())
                                    && requestId.equals(tx.getRequestId()))
                            .findFirst();
                });
        when(txRepository.findReservationForUpdate(anyString())).thenAnswer(inv -> {
            String requestId = inv.getArgument(0);
            return ledger.stream().filter(tx -> CreditLedgerService.ENTRY_RESERVE.equals(tx.getEntryType())
                            && requestId.equals(tx.getRequestId())).findFirst();
        });
        when(txRepository.findFirstByIdempotencyKey(anyString())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            return ledger.stream().filter(tx -> key.equals(tx.getIdempotencyKey())).findFirst();
        });
        when(txRepository.findFirstByUserIdAndIdempotencyKeyAndEntryType(anyLong(), anyString(), anyString()))
                .thenAnswer(inv -> {
                    Long userId = inv.getArgument(0);
                    String key = inv.getArgument(1);
                    String entryType = inv.getArgument(2);
                    return ledger.stream().filter(tx -> tx.getUser() != null
                                    && userId.equals(tx.getUser().getId())
                                    && key.equals(tx.getIdempotencyKey())
                                    && entryType.equals(tx.getEntryType()))
                            .findFirst();
                });
    }

    @Test
    void reserveSettleRefundKeepBalanceEqualToLedgerSum() {
        // Arrange: user có 20 credit từ grant
        seedCredit(20_000_000L);

        // Act: reserve 1.768.800
        AiCreditTx reserve = service.reserve(user, FEATURE, "req-1", null, RESERVE, 120);

        // Assert: reservation giữ đúng số tiền và có hạn
        assertThat(reserve.getAmountMicro()).isEqualTo(-RESERVE);
        assertThat(reserve.getStatus()).isEqualTo(CreditLedgerService.STATUS_RESERVED);
        assertThat(reserve.getExpiresAt()).isNotNull();

        // Act: settle theo usage thật 1.050.000
        AiSettleResult settled = service.settle("req-1", 1_050_000L, 1_050_000L,
                "{\"outputRateMicroPerToken\":600}");

        // Assert: hoàn 718.800, số dư giảm đúng 1.050.000, invariant giữ nguyên
        assertThat(settled.getRefundedMicro()).isEqualTo(718_800L);
        assertThat(settled.getBilledMicro()).isEqualTo(1_050_000L);
        assertThat(balance.getBalanceMicro()).isEqualTo(18_950_000L);
        assertThat(ledgerSum()).isEqualTo(balance.getBalanceMicro());

        AiCreditTx usage = findEntry("req-1", CreditLedgerService.ENTRY_USAGE);
        assertThat(usage.getAmountMicro()).isEqualTo(718_800L);
        assertThat(usage.getStatus()).isEqualTo(CreditLedgerService.STATUS_SETTLED);
        assertThat(usage.getPriceSnapshot()).contains("600");

        // Act: refund một request khác phải hoàn 100%
        service.reserve(user, FEATURE, "req-2", null, RESERVE, 120);
        long refunded = service.refund("req-2");

        // Assert
        assertThat(refunded).isEqualTo(RESERVE);
        assertThat(balance.getBalanceMicro()).isEqualTo(18_950_000L);
        assertThat(ledgerSum()).isEqualTo(balance.getBalanceMicro());
    }

    @Test
    void settleTwiceSecondCallIsNoOp() {
        // Arrange
        seedCredit(20_000_000L);
        service.reserve(user, FEATURE, "req-3", null, RESERVE, 120);
        service.settle("req-3", 1_050_000L, 1_050_000L, "{}");
        long balanceAfterFirst = balance.getBalanceMicro();
        int ledgerSizeAfterFirst = ledger.size();

        // Act
        AiSettleResult second = service.settle("req-3", 1_050_000L, 1_050_000L, "{}");

        // Assert: không thêm bút toán, không đổi số dư
        assertThat(second.getBilledMicro()).isZero();
        assertThat(second.getRefundedMicro()).isZero();
        assertThat(balance.getBalanceMicro()).isEqualTo(balanceAfterFirst);
        assertThat(ledger).hasSize(ledgerSizeAfterFirst);
        assertThat(ledgerSum()).isEqualTo(balance.getBalanceMicro());
    }

    @Test
    void settleChargesGrantBeforePaidBalance() {
        // Arrange: kỳ hiện tại còn nguyên grant 20 credit
        seedCredit(20_000_000L);
        AiCreditPeriod period = AiCreditPeriod.builder()
                .user(user).period(service.currentPeriod())
                .grantedMicro(20_000_000L).grantUsedMicro(0L).paidUsedMicro(0L)
                .build();
        periodRef.set(period);
        service.reserve(user, FEATURE, "req-4", null, RESERVE, 120);

        // Act
        AiSettleResult settled = service.settle("req-4", 1_050_000L, 1_050_000L, "{}");

        // Assert: trừ grant trước, chưa đụng số dư mua
        assertThat(settled.getChargedFromGrantMicro()).isEqualTo(1_050_000L);
        assertThat(settled.getChargedFromPaidMicro()).isZero();
        assertThat(period.getGrantUsedMicro()).isEqualTo(1_050_000L);
        assertThat(period.getPaidUsedMicro()).isZero();
    }

    @Test
    void settleNeverMakesBalanceNegativeAndRecordsShortfall() {
        // Arrange: số dư thấp, chi phí thật vượt reservation
        seedCredit(2_000_000L);
        service.reserve(user, FEATURE, "req-5", null, RESERVE, 120);

        // Act
        AiSettleResult settled = service.settle("req-5", 2_500_000L, 2_500_000L, "{}");

        // Assert: chỉ trừ tới 0, phần thiếu ghi SHORTFALL với amount 0 để giữ INV-2
        assertThat(balance.getBalanceMicro()).isZero();
        assertThat(settled.getShortfallMicro()).isEqualTo(500_000L);
        assertThat(ledgerSum()).isEqualTo(balance.getBalanceMicro());
        AiCreditTx shortfall = findEntry("req-5", CreditLedgerService.ENTRY_SHORTFALL);
        assertThat(shortfall.getAmountMicro()).isZero();
        assertThat(shortfall.getStatus()).isEqualTo(CreditLedgerService.STATUS_SHORTFALL);
    }

    @Test
    void expireReservationsRefundsAndMarksExpired() {
        // Arrange
        seedCredit(20_000_000L);
        AiCreditTx reserve = service.reserve(user, FEATURE, "req-6", null, RESERVE, 120);
        reserve.setExpiresAt(LocalDateTime.now().minusSeconds(150));
        when(txRepository.findByStatusAndExpiresAtBefore(eq(CreditLedgerService.STATUS_RESERVED),
                any(LocalDateTime.class))).thenReturn(List.of(reserve));

        // Act
        int processed = service.expireReservations(LocalDateTime.now());

        // Assert
        assertThat(processed).isEqualTo(1);
        assertThat(reserve.getStatus()).isEqualTo(CreditLedgerService.STATUS_EXPIRED);
        assertThat(balance.getBalanceMicro()).isEqualTo(20_000_000L);
        assertThat(ledgerSum()).isEqualTo(balance.getBalanceMicro());
        assertThat(findEntry("req-6", CreditLedgerService.ENTRY_EXPIRE).getAmountMicro())
                .isEqualTo(RESERVE);
    }

    @Test
    void reserveWithSameIdempotencyKeyDoesNotCreateSecondReservation() {
        // Arrange
        seedCredit(20_000_000L);
        AiCreditTx first = service.reserve(user, FEATURE, "req-7", "key-1", RESERVE, 120);
        long balanceAfterFirst = balance.getBalanceMicro();

        // Act: client retry với cùng key nhưng requestId mới
        assertThatThrownBy(() -> service.reserve(user, FEATURE, "req-8", "key-1", RESERVE, 120))
                .isInstanceOf(AiRequestConflictException.class);

        // Assert
        assertThat(balance.getBalanceMicro()).isEqualTo(balanceAfterFirst);
        assertThat(ledger.stream()
                .filter(tx -> CreditLedgerService.ENTRY_RESERVE.equals(tx.getEntryType()))
                .count()).isEqualTo(1);
        assertThat(ledgerSum()).isEqualTo(balance.getBalanceMicro());
    }

    @Test
    void scopedKeysSeparateUsersAndBusinessFlows() {
        assertThat(ScopedIdempotencyKey.forUser("AI", 1L, "same-key"))
                .isNotEqualTo(ScopedIdempotencyKey.forUser("PURCHASE", 1L, "same-key"));
        assertThat(ScopedIdempotencyKey.forUser("AI", 1L, "same-key"))
                .isNotEqualTo(ScopedIdempotencyKey.forUser("AI", 2L, "same-key"));
    }

    @Test
    void reusingPurchaseKeyForAnotherPackageConflicts() {
        String scopedKey = ScopedIdempotencyKey.forUser("PURCHASE", user.getId(), "purchase-key");
        AiCreditTx existing = AiCreditTx.builder().user(user).idempotencyKey(scopedKey)
                .featureCode("AI_CREDIT_PACKAGE:10").entryType(CreditLedgerService.ENTRY_PURCHASE).build();
        when(txRepository.findFirstByUserIdAndIdempotencyKey(user.getId(), scopedKey))
                .thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.hasPurchase(user, "purchase-key", 11L))
                .isInstanceOf(AiRequestConflictException.class);
    }

    @Test
    void insufficientCreditDoesNotCreateAnyLedgerEntry() {
        // Arrange: chỉ có 100 µc
        seedCredit(100L);
        int ledgerSizeBefore = ledger.size();

        // Act + Assert
        assertThatThrownBy(() -> service.reserve(user, FEATURE, "req-9", null, RESERVE, 120))
                .isInstanceOf(AiCreditInsufficientException.class);
        assertThat(ledger).hasSize(ledgerSizeBefore);
        assertThat(balance.getBalanceMicro()).isEqualTo(100L);
        assertThat(ledgerSum()).isEqualTo(balance.getBalanceMicro());
    }

    @Test
    void grantMonthlyIsIdempotentPerPeriod() {
        // Arrange
        String period = "2026-12";

        // Act
        AiCreditPeriod first = service.grantMonthly(user, period);
        AiCreditPeriod second = service.grantMonthly(user, period);

        // Assert: chỉ 1 kỳ và 1 bút toán GRANT
        assertThat(second).isSameAs(first);
        assertThat(balance.getBalanceMicro()).isEqualTo(20_000_000L);
        assertThat(ledger).hasSize(1);
        assertThat(ledger.get(0).getEntryType()).isEqualTo(CreditLedgerService.ENTRY_GRANT);
        assertThat(ledgerSum()).isEqualTo(balance.getBalanceMicro());
    }

    private void seedCredit(long micro) {
        balance.setBalanceMicro(micro);
        ledger.add(AiCreditTx.builder()
                .requestId("seed-grant")
                .entryType(CreditLedgerService.ENTRY_GRANT)
                .amountMicro(micro)
                .balanceAfterMicro(micro)
                .status(CreditLedgerService.STATUS_GRANTED)
                .user(user)
                .build());
    }

    private AiCreditTx findEntry(String requestId, String entryType) {
        return ledger.stream()
                .filter(tx -> requestId.equals(tx.getRequestId())
                        && entryType.equals(tx.getEntryType()))
                .findFirst()
                .orElseThrow();
    }

    private long ledgerSum() {
        return ledger.stream().mapToLong(tx -> tx.getAmountMicro()).sum();
    }
}

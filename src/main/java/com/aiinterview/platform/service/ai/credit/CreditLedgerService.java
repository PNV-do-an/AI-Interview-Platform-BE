package com.aiinterview.platform.service.ai.credit;

import com.aiinterview.platform.common.exception.AiCreditInsufficientException;
import com.aiinterview.platform.common.exception.AiCreditMonthlyCapExceededException;
import com.aiinterview.platform.config.AiCreditProperties;
import com.aiinterview.platform.model.entity.AiCreditBalance;
import com.aiinterview.platform.model.entity.AiCreditPeriod;
import com.aiinterview.platform.model.entity.AiCreditTx;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.repository.AiCreditBalanceRepository;
import com.aiinterview.platform.model.repository.AiCreditPeriodRepository;
import com.aiinterview.platform.model.repository.AiCreditTxRepository;
import com.aiinterview.platform.service.ai.credit.model.AiSettleResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

/**
 * Sổ cái credit mới: grant theo kỳ, reserve, settle, refund và expire.
 *
 * <p>Nguyên tắc bất biến:</p>
 * <ul>
 *   <li>{@code balance_micro} luôn bằng tổng {@code amount_micro} của mọi bút toán;</li>
 *   <li>{@code balance_micro} không bao giờ âm;</li>
 *   <li>mỗi {@code requestId} tối đa một RESERVE và một bút toán kết thúc.</li>
 * </ul>
 *
 * <p>Mọi method thay đổi số dư chạy trong transaction ngắn và khoá bi quan dòng
 * {@code ai_credit_balance} của user.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CreditLedgerService {

    public static final String ENTRY_GRANT = "GRANT";
    public static final String ENTRY_RESERVE = "RESERVE";
    public static final String ENTRY_USAGE = "USAGE";
    public static final String ENTRY_REFUND = "REFUND";
    public static final String ENTRY_EXPIRE = "EXPIRE";
    public static final String ENTRY_SHORTFALL = "SHORTFALL";

    public static final String STATUS_GRANTED = "GRANTED";
    public static final String STATUS_RESERVED = "RESERVED";
    public static final String STATUS_SETTLED = "SETTLED";
    public static final String STATUS_REFUNDED = "REFUNDED";
    public static final String STATUS_EXPIRED = "EXPIRED";
    public static final String STATUS_SHORTFALL = "SHORTFALL";

    private final AiCreditBalanceRepository balanceRepository;
    private final AiCreditPeriodRepository periodRepository;
    private final AiCreditTxRepository txRepository;
    private final AiCreditProperties properties;

    /**
     * Cấp grant miễn phí cho kỳ tháng {@code period} (YYYY-MM). Idempotent theo
     * unique {@code (user_id, period)}.
     */
    @Transactional
    public AiCreditPeriod grantMonthly(User user, String period) {
        Optional<AiCreditPeriod> existing = periodRepository.findByUserIdAndPeriod(user.getId(), period);
        if (existing.isPresent()) {
            return existing.get();
        }

        AiCreditBalance balance = lockBalance(user);
        // Kiểm tra lại sau khi đã khoá: hai instance/job chạy song song vẫn chỉ một kỳ được tạo.
        Optional<AiCreditPeriod> afterLock = periodRepository.findByUserIdAndPeriod(user.getId(), period);
        if (afterLock.isPresent()) {
            return afterLock.get();
        }

        long grantMicro = properties.monthlyGrantMicro();
        AiCreditPeriod created = periodRepository.save(AiCreditPeriod.builder()
                .user(user)
                .period(period)
                .grantedMicro(grantMicro)
                .grantUsedMicro(0L)
                .paidUsedMicro(0L)
                .build());

        long newBalance = nz(balance.getBalanceMicro()) + grantMicro;
        balance.setBalanceMicro(newBalance);
        balanceRepository.save(balance);

        txRepository.save(AiCreditTx.builder()
                .requestId("grant:" + user.getId() + ":" + period)
                .entryType(ENTRY_GRANT)
                .amountMicro(grantMicro)
                .balanceAfterMicro(newBalance)
                .status(STATUS_GRANTED)
                .featureCode(null)
                .user(user)
                .build());
        return created;
    }

    /**
     * Bảo đảm kỳ tháng hiện tại đã tồn tại (cấp grant lần đầu) trước khi reserve.
     *
     * <p>Idempotent: gọi lại trong cùng kỳ không tạo thêm bút toán GRANT.
     * Phải gọi trước {@link #reserve} để phần grant được tính đúng thứ tự
     * "trừ grant trước, số dư mua sau" (AC-QUOTA-03).</p>
     */
    @Transactional
    public AiCreditPeriod ensurePeriod(User user) {
        return grantMonthly(user, currentPeriod());
    }

    /**
     * Kiểm tra sớm trần chi tiêu tháng trước khi giữ chỗ, để fail-fast trước khi
     * gọi provider (AC-QUOTA-04).
     *
     * <p>Chỉ đọc dữ liệu; {@link #reserve} vẫn là nơi kiểm tra nguyên tử (có khoá
     * dòng số dư), nên đây là lớp bảo vệ bổ sung chứ không thay thế.</p>
     */
    public void checkMonthlyCap(User user, long reserveMicro, String featureCode) {
        if (user == null || user.getId() == null || reserveMicro <= 0) {
            return;
        }
        AiCreditPeriod period = periodRepository.findByUserIdAndPeriod(user.getId(), currentPeriod())
                .orElse(null);
        long grantRemaining = period == null ? 0L
                : Math.max(0L, nz(period.getGrantedMicro()) - nz(period.getGrantUsedMicro()));
        long paidPortion = Math.max(0L, reserveMicro - Math.min(reserveMicro, grantRemaining));
        long paidUsed = period == null ? 0L : nz(period.getPaidUsedMicro());
        long capMicro = properties.monthlyCapMicro();
        if (paidUsed + paidPortion > capMicro) {
            throw new AiCreditMonthlyCapExceededException(capMicro, paidUsed, featureCode);
        }
    }

    /**
     * Giữ chỗ tối đa cho một request. Không gọi provider trong transaction này.
     *
     * @param ttlSeconds {@code > 0} để override TTL cấu hình; {@code <= 0} dùng mặc định
     */
    @Transactional
    public AiCreditTx reserve(User user, String featureCode, String requestId, String idempotencyKey,
                              long reserveMicro, long ttlSeconds) {
        if (reserveMicro <= 0) {
            throw new IllegalArgumentException("reserveMicro phải lớn hơn 0");
        }
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            Optional<AiCreditTx> replay = txRepository.findFirstByIdempotencyKey(idempotencyKey);
            if (replay.isPresent()) {
                return replay.get();
            }
        }
        Optional<AiCreditTx> existingReserve = txRepository.findFirstByRequestIdAndEntryType(requestId, ENTRY_RESERVE);
        if (existingReserve.isPresent()) {
            return existingReserve.get();
        }

        AiCreditBalance balance = lockBalance(user);
        long current = nz(balance.getBalanceMicro());
        if (current < reserveMicro) {
            throw new AiCreditInsufficientException(reserveMicro, current, featureCode);
        }

        AiCreditPeriod period = periodRepository.findByUserIdAndPeriod(user.getId(), currentPeriod()).orElse(null);
        long grantRemaining = period == null ? 0L
                : Math.max(0L, nz(period.getGrantedMicro()) - nz(period.getGrantUsedMicro()));
        long paidPortion = Math.max(0L, reserveMicro - Math.min(reserveMicro, grantRemaining));
        long paidUsed = period == null ? 0L : nz(period.getPaidUsedMicro());
        long capMicro = properties.monthlyCapMicro();
        if (paidUsed + paidPortion > capMicro) {
            throw new AiCreditMonthlyCapExceededException(capMicro, paidUsed, featureCode);
        }

        long newBalance = current - reserveMicro;
        balance.setBalanceMicro(newBalance);
        balanceRepository.save(balance);

        long ttl = properties.reservationTtl(ttlSeconds);
        AiCreditTx tx = AiCreditTx.builder()
                .requestId(requestId)
                .idempotencyKey(idempotencyKey)
                .entryType(ENTRY_RESERVE)
                .amountMicro(-reserveMicro)
                .balanceAfterMicro(newBalance)
                .status(STATUS_RESERVED)
                .expiresAt(LocalDateTime.now().plusSeconds(ttl))
                .user(user)
                .featureCode(featureCode)
                .build();
        return txRepository.save(tx);
    }

    /**
     * Quyết toán một request: hoàn phần giữ chỗ dư hoặc trừ thêm nếu chi phí thật
     * vượt reservation. Chỉ attempt thắng được truyền vào {@code billedMicro}.
     *
     * <p>Gọi lần hai (reservation đã SETTLED/REFUNDED/EXPIRED) là no-op.</p>
     */
    @Transactional
    public AiSettleResult settle(String requestId, long billedMicro, long providerCostMicro, String priceSnapshot) {
        Optional<AiCreditTx> reserveOpt = txRepository.findFirstByRequestIdAndEntryType(requestId, ENTRY_RESERVE);
        if (reserveOpt.isEmpty()) {
            throw new IllegalStateException("Không tìm thấy reservation cho requestId=" + requestId);
        }
        AiCreditTx reserve = reserveOpt.get();
        if (!STATUS_RESERVED.equals(reserve.getStatus())) {
            log.warn("ai.settle.duplicate_suppressed requestId={} status={}", requestId, reserve.getStatus());
            return AiSettleResult.builder()
                    .requestId(requestId)
                    .balanceAfterMicro(noOpBalance(reserve))
                    .build();
        }

        long billed = Math.max(0L, billedMicro);
        long reserved = Math.max(0L, -nz(reserve.getAmountMicro()));
        AiCreditBalance balance = lockBalance(reserve.getUser());
        long current = nz(balance.getBalanceMicro());

        String periodKey = currentPeriod();
        AiCreditPeriod period = periodRepository.findByUserIdAndPeriod(reserve.getUser().getId(), periodKey)
                .orElse(null);
        long grantRemaining = period == null ? 0L
                : Math.max(0L, nz(period.getGrantedMicro()) - nz(period.getGrantUsedMicro()));
        long chargedFromGrant = Math.min(billed, grantRemaining);
        long requestedPaid = billed - chargedFromGrant;

        long capMicro = properties.monthlyCapMicro();
        long paidUsed = period == null ? 0L : nz(period.getPaidUsedMicro());
        long remainingCap = Math.max(0L, capMicro - paidUsed);
        long chargedFromPaid = Math.min(requestedPaid, remainingCap);
        long charged = chargedFromGrant + chargedFromPaid;

        long refund = Math.max(0L, reserved - charged);
        long extraNeeded = Math.max(0L, charged - reserved);
        long extraDeducted = Math.min(extraNeeded, current);
        long shortfall = charged - reserved - extraDeducted; // phần nền tảng chịu, không ghi nợ âm số dư

        long newBalance = current + refund - extraDeducted;
        if (newBalance < 0) {
            newBalance = 0;
        }
        balance.setBalanceMicro(newBalance);
        balanceRepository.save(balance);

        if (period != null && charged > 0) {
            period.setGrantUsedMicro(nz(period.getGrantUsedMicro()) + chargedFromGrant);
            period.setPaidUsedMicro(nz(period.getPaidUsedMicro()) + chargedFromPaid);
            periodRepository.save(period);
        }

        reserve.setStatus(STATUS_SETTLED);
        txRepository.save(reserve);

        long netAmount = refund > 0 ? refund : -extraDeducted;
        txRepository.save(AiCreditTx.builder()
                .requestId(requestId)
                .entryType(ENTRY_USAGE)
                .amountMicro(netAmount)
                .balanceAfterMicro(newBalance)
                .status(STATUS_SETTLED)
                .priceSnapshot(priceSnapshot)
                .user(reserve.getUser())
                .featureCode(reserve.getFeatureCode())
                .build());

        if (shortfall > 0) {
            // Không ghi -shortfall vào amount_micro để giữ INV-2 (balance = SUM(amount)).
            // Phần thiếu được ghi nhận bằng dòng SHORTFALL riêng và log ERROR để đối soát.
            txRepository.save(AiCreditTx.builder()
                    .requestId(requestId)
                    .entryType(ENTRY_SHORTFALL)
                    .amountMicro(0L)
                    .balanceAfterMicro(newBalance)
                    .status(STATUS_SHORTFALL)
                    .priceSnapshot(priceSnapshot)
                    .user(reserve.getUser())
                    .featureCode(reserve.getFeatureCode())
                    .build());
            log.error("ai.settle.shortfall requestId={} shortfallMicro={} featureCode={}",
                    requestId, shortfall, reserve.getFeatureCode());
        }

        return AiSettleResult.builder()
                .requestId(requestId)
                .billedMicro(charged)
                .providerCostMicro(providerCostMicro)
                .refundedMicro(refund)
                .shortfallMicro(shortfall)
                .chargedFromGrantMicro(chargedFromGrant)
                .chargedFromPaidMicro(chargedFromPaid)
                .balanceAfterMicro(newBalance)
                .build();
    }

    /**
     * Hoàn 100% reservation (provider lỗi / request thất bại).
     *
     * @return số µc đã hoàn; 0 nếu reservation không còn RESERVED
     */
    @Transactional
    public long refund(String requestId) {
        Optional<AiCreditTx> reserveOpt = txRepository.findFirstByRequestIdAndEntryType(requestId, ENTRY_RESERVE);
        if (reserveOpt.isEmpty()) {
            return 0L;
        }
        AiCreditTx reserve = reserveOpt.get();
        if (!STATUS_RESERVED.equals(reserve.getStatus())) {
            log.warn("ai.refund.ignored requestId={} status={}", requestId, reserve.getStatus());
            return 0L;
        }
        return releaseReservation(reserve, ENTRY_REFUND, STATUS_REFUNDED);
    }

    /**
     * Job đối soát: reservation quá TTL chưa settle thì EXPIRED + hoàn tiền.
     *
     * @return số reservation đã xử lý
     */
    @Transactional
    public int expireReservations(LocalDateTime now) {
        List<AiCreditTx> candidates =
                txRepository.findByStatusAndExpiresAtBefore(STATUS_RESERVED, now);
        int processed = 0;
        for (AiCreditTx reserve : candidates) {
            if (!STATUS_RESERVED.equals(reserve.getStatus())) {
                continue;
            }
            long refunded = releaseReservation(reserve, ENTRY_EXPIRE, STATUS_EXPIRED);
            log.warn("ai.reservation.expired requestId={} refundedMicro={}", reserve.getRequestId(), refunded);
            processed++;
        }
        return processed;
    }

    /** Kỳ hiện tại theo giờ hệ thống, định dạng {@code YYYY-MM}. */
    public String currentPeriod() {
        return YearMonth.now().toString();
    }

    private long releaseReservation(AiCreditTx reserve, String entryType, String finalStatus) {
        AiCreditBalance balance = lockBalance(reserve.getUser());
        long current = nz(balance.getBalanceMicro());
        long reserved = Math.max(0L, -nz(reserve.getAmountMicro()));
        long newBalance = current + reserved;
        balance.setBalanceMicro(newBalance);
        balanceRepository.save(balance);

        reserve.setStatus(finalStatus);
        txRepository.save(reserve);

        txRepository.save(AiCreditTx.builder()
                .requestId(reserve.getRequestId())
                .entryType(entryType)
                .amountMicro(reserved)
                .balanceAfterMicro(newBalance)
                .status(finalStatus)
                .user(reserve.getUser())
                .featureCode(reserve.getFeatureCode())
                .build());
        return reserved;
    }

    private AiCreditBalance lockBalance(User user) {
        return balanceRepository.findByUserIdForUpdate(user.getId())
                .orElseGet(() -> balanceRepository.save(
                        AiCreditBalance.builder().user(user).balanceMicro(0L).build()));
    }

    private long noOpBalance(AiCreditTx reserve) {
        if (reserve.getUser() == null || reserve.getUser().getId() == null) {
            return 0L;
        }
        return balanceRepository.findByUserId(reserve.getUser().getId())
                .map(b -> nz(b.getBalanceMicro()))
                .orElse(0L);
    }

    private static long nz(Long value) {
        return value == null ? 0L : value;
    }
}

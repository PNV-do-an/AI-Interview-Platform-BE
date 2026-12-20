package com.aiinterview.platform.service.ai.credit;

import com.aiinterview.platform.model.entity.AiUsageLog;
import com.aiinterview.platform.model.repository.AiUsageLogRepository;
import com.aiinterview.platform.service.ai.credit.model.AiUsage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Ghi {@code ai_usage_log} trong transaction <b>riêng</b> (REQUIRES_NEW).
 *
 * <p>Vì sao tách: khung gọi AI không nằm trong transaction nào, nhưng nếu log dùng
 * chung transaction với settle/refund thì lỗi ghi log có thể làm rollback việc trừ
 * tiền (hoặc ngược lại, lỗi trừ tiền làm mất log). REQUIRES_NEW + nuốt lỗi bảo đảm
 * "log hỏng không làm mất kết quả trả cho người dùng" (mục 3 yêu cầu của M2a).</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AiUsageLogService {

    public static final String OUTCOME_SUCCESS = "SUCCESS";
    public static final String OUTCOME_INVALID_OUTPUT = "AI_INVALID_OUTPUT";
    public static final String OUTCOME_TRUNCATED = "AI_TRUNCATED";
    public static final String OUTCOME_CONTENT_BLOCKED = "AI_CONTENT_BLOCKED";
    public static final String OUTCOME_USAGE_MISSING = "AI_USAGE_MISSING";
    public static final String OUTCOME_UPSTREAM_ERROR = "AI_UPSTREAM_FAILED";

    private final AiUsageLogRepository usageLogRepository;

    /**
     * Ghi một dòng usage log. Lỗi DB được nuốt (chỉ log ERROR) để không làm hỏng
     * request đã/đang thành công.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AiUsageLog log(AiUsageLog entry) {
        try {
            return usageLogRepository.save(entry);
        } catch (RuntimeException e) {
            log.error("ai.usage_log.failed requestId={} featureCode={} attempt={}",
                    entry.getRequestId(), entry.getFeatureCode(), entry.getAttempt(), e);
            return null;
        }
    }

    /** Returns all attempt usages so an idempotent replay can report the original provider token totals. */
    public List<AiUsage> usagesForRequest(String requestId) {
        return usageLogRepository.findByRequestIdOrderByIdAsc(requestId).stream()
                .map(entry -> AiUsage.builder()
                        .promptTokens(entry.getInputTokens())
                        .completionTokens(entry.getOutputTokens())
                        .build())
                .toList();
    }
}

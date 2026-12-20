package com.aiinterview.platform.service.ai.credit;

import com.aiinterview.platform.common.AiCreditHeaders;
import com.aiinterview.platform.common.exception.AiFeatureDisabledException;
import com.aiinterview.platform.common.exception.AiInputTooLargeException;
import com.aiinterview.platform.common.exception.AiInvalidOutputException;
import com.aiinterview.platform.common.exception.AiUpstreamException;
import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.model.entity.AiFeatureConfig;
import com.aiinterview.platform.model.entity.AiUsageLog;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.service.ai.credit.model.AiCompletionRequest;
import com.aiinterview.platform.service.ai.credit.model.AiExecutionResult;
import com.aiinterview.platform.service.ai.credit.model.AiResolvedPrice;
import com.aiinterview.platform.service.ai.credit.model.AiResponse;
import com.aiinterview.platform.service.ai.credit.model.AiSettleResult;
import com.aiinterview.platform.service.ai.credit.model.AiUsage;
import com.aiinterview.platform.config.AIConfig;
import com.aiinterview.platform.model.entity.AiCreditTx;
import com.aiinterview.platform.service.admin.AiRuntimeSettings;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import com.aiinterview.platform.service.infra.OpenAiClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Khung chạy chung cho <b>mọi</b> lời gọi AI phía Java.
 *
 * <p>Đây là nơi duy nhất điều phối: cấu hình feature → rate limit → giữ chỗ →
 * gọi provider (đúng 1 lần mỗi attempt, không retry ẩn) → validate output →
 * settle/refund → ghi usage log.</p>
 *
 * <p><b>Transaction:</b> class này cố ý <b>không</b> có {@code @Transactional}.
 * Mọi thay đổi sổ cái nằm trong transaction ngắn của {@link CreditLedgerService};
 * lời gọi provider chạy ngoài transaction để không giữ DB connection khi chờ AI
 * (AC-RESERVE-05/INV-7).</p>
 */
@Service
@Slf4j
public class AiExecutionTemplate {

    private static final String FEEDBACK_PREFIX = "\n\nLần trước output không hợp lệ: ";
    private static final String FEEDBACK_SUFFIX = "\nHãy sửa đúng schema.";

    /** Không cấu hình {@code max_attempts} ⇒ chỉ gọi 1 lần (fail-closed). */
    private static final int DEFAULT_MAX_ATTEMPTS = 1;

    private static final String RESPONSE_FORMAT_JSON = "json_object";

    /** Feature chấm điểm dùng model đánh giá admin chọn thay cho model của từng feature. */
    private static final Set<String> EVALUATOR_FEATURES = Set.of(
            "AI_INTERVIEW_EVALUATE", "STUDY_EVAL_ANSWER");

    private static final String EVALUATOR_SMART = "SMART_EVALUATOR_V2_5";
    private static final String EVALUATOR_DEEPSEEK = "DEEPSEEK_FAST_ENGINE";
    private static final String EVALUATOR_GPT4O = "GPT4O_ENTERPRISE";

    private final AiFeatureConfigService featureConfigService;
    private final AiPricingService pricingService;
    private final CreditLedgerService creditLedgerService;
    private final OpenAiClient openAiClient;
    private final AiUsageLogService usageLogService;
    private final AiRateLimiter rateLimiter;
    private final AiRuntimeSettings aiRuntimeSettings;
    private final AIConfig aiConfig;

    private final Map<String, AiFeatureHandler<?>> handlersByCode;
    private ObjectMapper objectMapper = new ObjectMapper();

    public AiExecutionTemplate(AiFeatureConfigService featureConfigService,
                               AiPricingService pricingService,
                               CreditLedgerService creditLedgerService,
                               OpenAiClient openAiClient,
                               AiUsageLogService usageLogService,
                               AiRateLimiter rateLimiter,
                               AiRuntimeSettings aiRuntimeSettings,
                               AIConfig aiConfig,
                               List<AiFeatureHandler<?>> handlers) {
        this.featureConfigService = featureConfigService;
        this.pricingService = pricingService;
        this.creditLedgerService = creditLedgerService;
        this.openAiClient = openAiClient;
        this.usageLogService = usageLogService;
        this.rateLimiter = rateLimiter;
        this.aiRuntimeSettings = aiRuntimeSettings;
        this.aiConfig = aiConfig;
        this.handlersByCode = indexHandlers(handlers);
    }

    @Autowired
    public void setObjectMapper(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Chạy một request AI trọn vẹn.
     *
     * @param featureCode    mã feature (khoá {@code ai_feature_config})
     * @param input          dữ liệu thô cho {@link AiFeatureHandler#buildRequest}
     * @param requestId      requestId do {@code RequestIdFilter} sinh; null ⇒ tự sinh
     * @param idempotencyKey khoá chống trừ trùng từ client; null nếu không có
     * @return kết quả đã validate kèm số liệu đo
     * @throws AiFeatureDisabledException feature tắt/không tồn tại/billing OFF (503)
     * @throws com.aiinterview.platform.common.exception.AiRateLimitExceededException vượt 20 req/phút (429)
     * @throws com.aiinterview.platform.common.exception.AiCreditInsufficientException thiếu credit (402)
     * @throws com.aiinterview.platform.common.exception.AiCreditMonthlyCapExceededException chạm trần tháng (429)
     * @throws com.aiinterview.platform.common.exception.AiPriceNotConfiguredException thiếu giá (503)
     * @throws AiUpstreamException provider lỗi/thiếu usage/sai schema sau mọi attempt (502)
     */
    public <T> AiExecutionResult<T> execute(String featureCode, Object input,
                                            String requestId, String idempotencyKey) {
        return execute(featureCode, input, requestId, idempotencyKey, resolveHandler(featureCode), null);
    }

    public <T> AiExecutionResult<T> execute(String featureCode, Object input,
                                             String requestId, String idempotencyKey,
                                             AiFeatureHandler<T> suppliedHandler) {
        return execute(featureCode, input, requestId, idempotencyKey, suppliedHandler, null);
    }

    public <T> AiExecutionResult<T> execute(String featureCode, Object input,
                                             String requestId, String idempotencyKey,
                                             AiSuccessFinalizer<T> finalizer) {
        return execute(featureCode, input, requestId, idempotencyKey, resolveHandler(featureCode), finalizer);
    }

    private <T> AiExecutionResult<T> execute(String featureCode, Object input,
                                             String requestId, String idempotencyKey,
                                             AiFeatureHandler<T> suppliedHandler,
                                             AiSuccessFinalizer<T> finalizer) {
        if (idempotencyKey != null && idempotencyKey.length() > 120) {
            throw new BadRequestException("Idempotency-Key khong hop le");
        }
        String reqId = isBlank(requestId) ? UUID.randomUUID().toString() : requestId;

        // 1. Cấu hình server là nguồn duy nhất (INV-8): feature tắt hoặc OFF ⇒ 503.
        AiFeatureConfig config = featureConfigService.getRequired(featureCode);
        if (!config.isEnabled()) {
            throw AiFeatureDisabledException.disabled(featureCode);
        }
        String mode = AiFeatureConfigService.normalizeMode(config.getBillingMode());
        if (AiFeatureConfigService.MODE_OFF.equals(mode)) {
            throw AiFeatureDisabledException.off(featureCode);
        }

        AiFeatureHandler<T> handler = suppliedHandler;
        User user = currentUserOrNull();
        String userKey = user == null ? "system" : String.valueOf(user.getId());
        log.info("ai.request.start requestId={} userId={} featureCode={} mode={}",
                reqId, userKey, featureCode, mode);

        if (user != null && idempotencyKey != null && !idempotencyKey.isBlank()) {
            var replay = creditLedgerService.findCompletedAiRequest(user, idempotencyKey);
            if (replay.isPresent()) {
                return replayResult(handler, replay.get(), mode);
            }
        }

        // 2. Rate limit trước khi tốn bất kỳ chi phí nào (AC-RATE-01).
        rateLimiter.acquire(userKey, featureCode);

        // 3. Đơn giá chốt tại thời điểm request; thiếu giá ⇒ 503, không gọi AI.
        AiResolvedPrice price = pricingService.resolvePrice(config);
        String priceSnapshot = pricingService.snapshot(price);
        int maxAttempts = maxAttempts(config);
        int maxOutputTokens = config.getMaxOutputTokens() == null ? 0 : config.getMaxOutputTokens();

        // Request của lần thử 1 được dựng sớm để ước tính giữ chỗ đúng prompt thật.
        AiCompletionRequest firstRequest = buildRequest(handler, config, input, null);
        validateInputSize(featureCode, config, firstRequest);

        boolean chargeable = config.isChargeable();
        boolean enforced = AiFeatureConfigService.MODE_ENFORCE.equals(mode);
        boolean mustReserve = chargeable && enforced;
        if (mustReserve && user == null) {
            // Không có chủ thể: ghi nhận chi phí hệ thống, không thể giữ chỗ.
            log.warn("ai.reserve.skipped_no_user requestId={} featureCode={}", reqId, featureCode);
            mustReserve = false;
        }

        boolean reserved = false;
        long reservedMicro = 0L;
        if (mustReserve) {
            // Dùng chính request đã dựng (system prompt thực tế, có thể là hằng của handler
            // khi DB chưa cấu hình) để ước tính giữ chỗ sát hơn.
            long reserveMicro = pricingService.estimateReserveMicro(price, firstRequest.getSystemPrompt(),
                    firstRequest.getUserPrompt(), maxOutputTokens);
            if (reserveMicro > 0) {
                // Trần tháng kiểm tra sớm để fail-fast trước khi gọi provider (AC-QUOTA-04).
                creditLedgerService.checkMonthlyCap(user, reserveMicro, featureCode);
                // Bảo đảm kỳ tháng + grant tồn tại trước khi giữ chỗ (AC-QUOTA-01).
                creditLedgerService.ensurePeriod(user);
                creditLedgerService.reserve(user, featureCode, reqId, idempotencyKey, reserveMicro, 0);
                reserved = true;
                reservedMicro = reserveMicro;
                log.info("ai.reserve.done requestId={} userId={} featureCode={} reservedMicro={}",
                        reqId, userKey, featureCode, reserveMicro);
            }
        }

        long providerCostTotal = 0L;
        String feedback = null;
        String lastCauseCode = null;
        try {
            for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                AiCompletionRequest request = attempt == 1
                        ? firstRequest
                        : buildRequest(handler, config, input, feedback);
                // Retry feedback cũng làm prompt dài hơn nên phải kiểm tra lại trước mỗi lần gọi provider.
                validateInputSize(featureCode, config, request);

                long startedAt = System.currentTimeMillis();
                AiResponse response;
                try {
                    // Transport gọi ĐÚNG 1 lần; mọi retry do khung này quyết định.
                    response = openAiClient.complete(request);
                } catch (RuntimeException e) {
                    writeLog(reqId, user, featureCode, attempt, config, null, 0L, 0L, null,
                            AiUsageLogService.OUTCOME_UPSTREAM_ERROR, null, mode,
                            System.currentTimeMillis() - startedAt);
                    throw new AiUpstreamException(AiUpstreamException.CODE, featureCode, reqId, attempt,
                            AiUpstreamException.CAUSE_UPSTREAM_ERROR,
                            "Lỗi gọi provider AI: " + e.getMessage(), false, e);
                }
                long durationMs = System.currentTimeMillis() - startedAt;
                AiCreditHeaders.recordUsage(response == null ? null : response.getUsage());

                // Thiếu usage ⇒ không thể tính tiền ⇒ thất bại, KHÔNG retry (AC-METERING-03).
                if (response == null || (response.getUsage() == null && !price.isFixedRequest())) {
                    writeLog(reqId, user, featureCode, attempt, config, null, 0L, 0L, null,
                            AiUsageLogService.OUTCOME_USAGE_MISSING, finishReason(response), mode, durationMs);
                    throw new AiUpstreamException(AiUpstreamException.CODE_USAGE_MISSING, featureCode, reqId,
                            attempt, AiUpstreamException.CAUSE_UPSTREAM_ERROR,
                            "Provider không trả usage token — không thể tính tiền", false);
                }

                AiUsage usage = response.getUsage();
                long attemptProviderCost = usage == null ? 0L : pricingService.computeProviderCostMicro(price, usage);
                providerCostTotal += attemptProviderCost;

                // Content filter: hoàn 100%, không retry vô ích (E-08).
                if (AiResponseValidator.isContentBlocked(response)) {
                    writeLog(reqId, user, featureCode, attempt, config, usage, attemptProviderCost, 0L, null,
                            AiUsageLogService.OUTCOME_CONTENT_BLOCKED, finishReason(response), mode, durationMs);
                    throw new AiUpstreamException(AiUpstreamException.CODE, featureCode, reqId, attempt,
                            AiUpstreamException.CAUSE_CONTENT_BLOCKED,
                            "Provider chặn nội dung (content filter)", false);
                }

                // Bị cắt do max_output_tokens: retry được với phản hồi cụ thể (AC-METERING-07).
                if (AiResponseValidator.isTruncated(response)) {
                    writeLog(reqId, user, featureCode, attempt, config, usage, attemptProviderCost, 0L, null,
                            AiUsageLogService.OUTCOME_TRUNCATED, finishReason(response), mode, durationMs);
                    feedback = "Output bị cắt vì vượt max_output_tokens=" + maxOutputTokens;
                    lastCauseCode = AiUpstreamException.CAUSE_TRUNCATED;
                    continue;
                }

                T value;
                try {
                    value = handler.parse(response);
                } catch (AiInvalidOutputException e) {
                    // Thông điệp cụ thể trở thành phản hồi cho lần thử sau (AC-METERING-06).
                    writeLog(reqId, user, featureCode, attempt, config, usage, attemptProviderCost, 0L, null,
                            AiUsageLogService.OUTCOME_INVALID_OUTPUT, finishReason(response), mode, durationMs);
                    feedback = e.getMessage();
                    lastCauseCode = AiUpstreamException.CAUSE_INVALID_OUTPUT;
                    continue;
                }

                if (finalizer != null) {
                    value = finalizer.finalizeSuccess(value);
                }

                long wouldCharge = chargeable ? pricingService.computeBilledMicro(price, usage) : 0L;
                long billed = chargeable && enforced && reserved ? wouldCharge : 0L;
                writeLog(reqId, user, featureCode, attempt, config, usage, attemptProviderCost, billed,
                        AiFeatureConfigService.MODE_SHADOW.equals(mode) && chargeable ? wouldCharge : null,
                        AiUsageLogService.OUTCOME_SUCCESS, finishReason(response), mode, durationMs);

                long chargedMicro = billed;
                long balanceAfterMicro = -1L;
                if (reserved) {
                    // Chỉ 1 bút toán settle cho cả request, tính theo usage của attempt thắng.
                    String responsePayload;
                    try {
                        responsePayload = objectMapper.writeValueAsString(response);
                    } catch (Exception e) {
                        throw new IllegalStateException("Could not serialize AI replay result", e);
                    }
                    AiSettleResult settled = creditLedgerService.settle(reqId, billed, providerCostTotal,
                            priceSnapshot, responsePayload);
                    chargedMicro = settled.getBilledMicro();
                    balanceAfterMicro = settled.getBalanceAfterMicro();
                    log.info("ai.settle.done requestId={} userId={} featureCode={} billedMicro={} "
                                    + "providerCostMicro={} balanceAfterMicro={}",
                            reqId, userKey, featureCode, chargedMicro, providerCostTotal,
                            settled.getBalanceAfterMicro());
                }

                return AiExecutionResult.<T>builder()
                        .value(value)
                        .billedMicro(chargedMicro)
                        .providerCostMicro(providerCostTotal)
                        .wouldChargeMicro(chargeable ? wouldCharge : 0L)
                        .reservedMicro(reservedMicro)
                        .balanceAfterMicro(balanceAfterMicro)
                        .priceVersion(pricingService.priceVersion(price))
                        .attempts(attempt)
                        .requestId(reqId)
                        .mode(mode)
                        .build();
            }

            // 8. Hết attempt mà không có kết quả dùng được ⇒ hoàn 100% + 502.
            throw new AiUpstreamException(AiUpstreamException.CODE, featureCode, reqId, maxAttempts,
                    lastCauseCode == null ? AiUpstreamException.CAUSE_INVALID_OUTPUT : lastCauseCode,
                    "Không có kết quả hợp lệ sau " + maxAttempts + " lần thử", true);
        } catch (RuntimeException e) {
            // Mọi lỗi sau khi đã giữ chỗ đều phải hoàn tiền (AC-REFUND-02); refund idempotent.
            if (reserved) {
                refundQuietly(reqId, featureCode, userKey);
            }
            throw e;
        }
    }

    private AiCompletionRequest buildRequest(AiFeatureHandler<?> handler, AiFeatureConfig config,
                                             Object input, String retryFeedback) {
        AiCompletionRequest raw = handler.buildRequest(input, retryFeedback);
        if (raw != null && raw.getModel() != null && !raw.getModel().equals(config.getModel())) {
            // Handler gửi kèm cấu hình: bỏ qua và WARN để phát hiện lạm dụng (AC-FEATURE-CFG-01).
            // Không log nội dung system prompt (AC-FEATURE-CFG-07).
            log.warn("ai.client_supplied_config_ignored featureCode={} clientModel={}",
                    config.getFeatureCode(), raw.getModel());
        }
        String userPrompt = raw == null ? null : raw.getUserPrompt();
        if (retryFeedback != null && !retryFeedback.isBlank()) {
            userPrompt = (userPrompt == null ? "" : userPrompt)
                    + FEEDBACK_PREFIX + retryFeedback.trim() + FEEDBACK_SUFFIX;
        }
        // System prompt luôn ưu tiên cấu hình DB; handler chỉ cung cấp hằng mặc định
        // cho trường hợp DB thiếu cấu hình (INV-8 - client không ghi đè được).
        String systemPrompt = isBlank(config.getSystemPrompt())
                ? (raw == null ? null : raw.getSystemPrompt())
                : config.getSystemPrompt();
        // Prompt bổ sung của admin áp cho mọi lời gọi AI (không ghi đè, chỉ nối thêm).
        systemPrompt = appendPromptConfig(systemPrompt);
        return AiCompletionRequest.builder()
                // System prompt giữ nguyên giữa các attempt và không chứa dữ liệu người dùng.
                .systemPrompt(systemPrompt)
                .userPrompt(userPrompt)
                .provider(config.getProvider())
                // Model/limit chỉ lấy từ cấu hình server, client không ghi đè được (INV-8).
                .model(resolveModel(config))
                .maxOutputTokens(config.getMaxOutputTokens())
                .temperature(config.getTemperature())
                .responseFormat(RESPONSE_FORMAT_JSON)
                .audioData(raw == null ? null : raw.getAudioData())
                .audioFilename(raw == null ? null : raw.getAudioFilename())
                .build();
    }

    private void validateInputSize(String featureCode, AiFeatureConfig config, AiCompletionRequest request) {
        Integer maxInputTokens = config.getMaxInputTokens();
        if (maxInputTokens == null || maxInputTokens <= 0) {
            return;
        }
        long estimated = pricingService.estimateInputTokens(request.getSystemPrompt(), request.getUserPrompt());
        if (estimated > maxInputTokens) {
            throw new AiInputTooLargeException(featureCode, estimated, maxInputTokens);
        }
    }

    /** Nối prompt quản trị vào cuối system prompt; rỗng thì giữ nguyên. */
    private String appendPromptConfig(String systemPrompt) {
        String custom = aiRuntimeSettings.promptConfig();
        if (isBlank(custom)) {
            return systemPrompt;
        }
        String block = "Hướng dẫn bổ sung từ quản trị viên:\n" + custom.trim();
        return isBlank(systemPrompt) ? block : systemPrompt + "\n\n" + block;
    }

    /**
     * Model thực tế của lời gọi. Chỉ feature chấm điểm chịu ảnh hưởng lựa chọn
     * evaluator của admin; feature khác giữ model cấu hình trong DB.
     */
    private String resolveModel(AiFeatureConfig config) {
        String configured = config.getModel();
        if (!EVALUATOR_FEATURES.contains(config.getFeatureCode())) {
            return configured;
        }
        String evaluator = aiRuntimeSettings.evaluatorModel();
        if (isBlank(evaluator) || EVALUATOR_SMART.equals(evaluator)) {
            return configured;
        }
        if (EVALUATOR_DEEPSEEK.equals(evaluator)) {
            String fast = aiConfig.getModel();
            return isBlank(fast) ? configured : fast;
        }
        if (EVALUATOR_GPT4O.equals(evaluator)) {
            // gpt-4o chỉ có nghĩa khi provider của feature là OpenAI.
            return "openai".equalsIgnoreCase(config.getProvider()) ? "gpt-4o" : configured;
        }
        return configured;
    }

    private void writeLog(String requestId, User user, String featureCode, int attempt,
                          AiFeatureConfig config, AiUsage usage, long providerCostMicro, long billedMicro,
                          Long wouldChargeMicro, String outcome, String finishReason, String mode,
                          long durationMs) {
        // Ghi model thực tế đã gọi (evaluator admin có thể đổi model của feature chấm điểm).
        String model = resolveModel(config);
        AiUsageLog entry = AiUsageLog.builder()
                .requestId(requestId)
                .user(user)
                .featureCode(featureCode)
                .attempt(attempt)
                .subCallIndex(0)
                .provider(config.getProvider())
                .model(model)
                .inputTokens(usage == null ? null : usage.getPromptTokens())
                .outputTokens(usage == null ? null : usage.getCompletionTokens())
                .providerCostMicro(providerCostMicro)
                .billedMicro(billedMicro)
                .wouldChargeMicro(wouldChargeMicro)
                .outcome(outcome)
                .finishReason(finishReason)
                .mode(mode)
                .durationMs(durationMs)
                .usageEstimated(false)
                .build();
        try {
            usageLogService.log(entry);
        } catch (RuntimeException e) {
            // Log hỏng không được làm mất kết quả/không được che lỗi gốc.
            log.error("ai.usage_log.failed requestId={} featureCode={} attempt={}",
                    requestId, featureCode, attempt, e);
        }
        log.info("ai.attempt requestId={} userId={} featureCode={} provider={} model={} attempt={} "
                        + "inputTokens={} outputTokens={} providerCostMicro={} billedMicro={} "
                        + "outcome={} finishReason={} mode={} durationMs={}",
                requestId, user == null ? "system" : user.getId(), featureCode, config.getProvider(),
                model, attempt,
                usage == null ? null : usage.getPromptTokens(),
                usage == null ? null : usage.getCompletionTokens(),
                providerCostMicro, billedMicro, outcome, finishReason, mode, durationMs);
    }

    private void refundQuietly(String requestId, String featureCode, String userKey) {
        try {
            long refunded = creditLedgerService.refund(requestId);
            log.warn("ai.refund.done requestId={} userId={} featureCode={} refundedMicro={}",
                    requestId, userKey, featureCode, refunded);
        } catch (RuntimeException e) {
            // Job TTL vẫn dọn được reservation treo; không che lỗi gốc của request.
            log.error("ai.refund.failed requestId={} featureCode={}", requestId, featureCode, e);
        }
    }

    private <T> AiExecutionResult<T> replayResult(AiFeatureHandler<T> handler, AiCreditTx tx, String mode) {
        try {
            AiResponse response = objectMapper.readValue(tx.getResponsePayload(), AiResponse.class);
            List<AiUsage> usages = usageLogService.usagesForRequest(tx.getRequestId());
            if (usages.isEmpty()) {
                AiCreditHeaders.recordUsage(null);
                AiCreditHeaders.recordUsage(response.getUsage());
            } else {
                usages.forEach(AiCreditHeaders::recordUsage);
            }
            T value = handler.parse(response);
            return AiExecutionResult.<T>builder()
                    .value(value)
                    .billedMicro(nz(tx.getRequestedBilledMicro()))
                    .providerCostMicro(nz(tx.getProviderCostMicro()))
                    .balanceAfterMicro(nz(tx.getBalanceAfterMicro()))
                    .requestId(tx.getRequestId())
                    .mode(mode)
                    .attempts(1)
                    .idempotentReplay(true)
                    .build();
        } catch (Exception e) {
            throw new IllegalStateException("Could not replay AI result", e);
        }
    }

    private static long nz(Long value) {
        return value == null ? 0L : value;
    }

    @SuppressWarnings("unchecked")
    private <T> AiFeatureHandler<T> resolveHandler(String featureCode) {
        AiFeatureHandler<?> handler = handlersByCode.get(featureCode);
        if (handler == null) {
            throw new IllegalStateException("Chưa có AiFeatureHandler cho feature " + featureCode);
        }
        return (AiFeatureHandler<T>) handler;
    }

    private static int maxAttempts(AiFeatureConfig config) {
        Integer configured = config.getMaxAttempts();
        return configured == null || configured < 1 ? DEFAULT_MAX_ATTEMPTS : configured;
    }

    private static String finishReason(AiResponse response) {
        return response == null ? null : response.getFinishReason();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * Người dùng hiện tại lấy từ {@code SecurityContext} (JwtFilter đặt nguyên entity
     * {@link User} làm principal). Null ⇒ chi phí hệ thống (job/batch).
     */
    private static User currentUserOrNull() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof User user) {
            return user;
        }
        return null;
    }

    private static Map<String, AiFeatureHandler<?>> indexHandlers(List<AiFeatureHandler<?>> handlers) {
        Map<String, AiFeatureHandler<?>> indexed = new HashMap<>();
        if (handlers == null) {
            return indexed;
        }
        for (AiFeatureHandler<?> handler : handlers) {
            AiFeatureHandler<?> previous = indexed.put(handler.featureCode(), handler);
            if (previous != null) {
                throw new IllegalStateException("Trùng AiFeatureHandler cho feature " + handler.featureCode());
            }
        }
        return Map.copyOf(indexed);
    }
}

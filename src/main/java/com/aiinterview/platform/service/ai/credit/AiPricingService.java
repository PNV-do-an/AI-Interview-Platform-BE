package com.aiinterview.platform.service.ai.credit;

import com.aiinterview.platform.common.exception.AiPriceNotConfiguredException;
import com.aiinterview.platform.config.AiCreditProperties;
import com.aiinterview.platform.model.entity.AiPrice;
import com.aiinterview.platform.model.entity.AiFeatureConfig;
import java.math.BigDecimal;
import java.math.RoundingMode;
import com.aiinterview.platform.model.repository.AiPriceRepository;
import com.aiinterview.platform.service.ai.credit.model.AiResolvedPrice;
import com.aiinterview.platform.service.ai.credit.model.AiUsage;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolve bảng giá, ước tính giữ chỗ, tính chi phí provider/billed và snapshot đơn giá.
 *
 * <p>Tiền tệ là micro-credit (µc) và mọi phép làm tròn dùng {@code ceil} tại
 * mốc µc, tính tổng rồi mới ceil (không ceil từng phần rồi cộng).</p>
 */
@Service
@RequiredArgsConstructor
public class AiPricingService {

    public static final String UNIT_TEXT_INPUT = "TEXT_INPUT";
    public static final String UNIT_TEXT_OUTPUT = "TEXT_OUTPUT";
    public static final String UNIT_AUDIO_SECOND = "AUDIO_SECOND";
    public static final String UNIT_FIXED_REQUEST = "FIXED_REQUEST";

    /** Provider nội bộ cho giá cố định theo feature. */
    public static final String INTERNAL_PROVIDER = "internal";

    /** Biên an toàn 20% khi giữ chỗ (AC-RESERVE-01). */
    private static final double RESERVE_SAFETY_RATIO = 0.20d;

    private static final int TOKEN_BYTES_HEURISTIC = 4;

    private final AiPriceRepository priceRepository;
    private final ObjectMapper objectMapper;
    private final AiCreditProperties properties;
    private final Map<String, CachedPrice> priceCache = new ConcurrentHashMap<>();
    private static final long CACHE_TTL_MILLIS = 60_000L;


    /** Legacy callers default to metered AI; internal operations use fixed billing. */
    public AiResolvedPrice resolvePrice(String featureCode, String provider, String model) {
        return resolvePriceAt(featureCode, provider, model, Instant.now());
    }

    public AiResolvedPrice resolvePriceAt(String featureCode, String provider, String model, Instant at) {
        return resolvePriceAt(AiFeatureConfig.builder().featureCode(featureCode).provider(provider)
                .model(model).billingType(INTERNAL_PROVIDER.equals(provider) ? "FIXED" : "METERED").build(), at);
    }

    public AiResolvedPrice resolvePrice(AiFeatureConfig config) {
        return resolvePriceAt(config, Instant.now());
    }

    public AiResolvedPrice resolvePriceAt(AiFeatureConfig config, Instant at) {
        return loadPrice(config, at, false);
    }

    /** Preparation for duration-metered audio; no endpoint migration. */
    public AiResolvedPrice resolveAudioPrice(AiFeatureConfig config) {
        return loadPrice(config, Instant.now(), true);
    }

    /** Xoá cache giá (dùng cho test và cho admin invalidate ở mốc sau). */
    public void clearCache() {
        priceCache.clear();
    }

    /**
     * Ước tính giữ chỗ tối đa cho một lần gọi.
     *
     * <p>METERED: {@code ceil(ceil(estInputTokens × 1,2) × rateIn + maxOutputTokens × rateOut)}.
     * Biên an toàn áp lên phần input theo ví dụ tính mẫu AC-RESERVE-01
     * (12.000 ký tự → 3.000 token → 3.600 token; 3.600×150 + 2.048×600 = 1.768.800 µc).</p>
     */
    public long estimateReserveMicro(AiResolvedPrice price, String systemPrompt, String userPrompt,
                                     int maxOutputTokens) {
        if (price.isFixedRequest()) {
            return fixedCost(price);
        }
        long estimatedInputTokens = estimateInputTokens(systemPrompt, userPrompt);
        long safetyAdjustedInputTokens = (long) Math.ceil(estimatedInputTokens * (1 + RESERVE_SAFETY_RATIO));
        long outputTokens = Math.max(0, maxOutputTokens);
        return ceilMicro((double) safetyAdjustedInputTokens * price.getInputRateMicroPerToken()
                + (double) outputTokens * price.getOutputRateMicroPerToken());
    }

    public long estimateReserveMicro(String featureCode, String provider, String model,
                                     String systemPrompt, String userPrompt, int maxOutputTokens) {
        return estimateReserveMicro(resolvePrice(featureCode, provider, model), systemPrompt, userPrompt,
                maxOutputTokens);
    }

    /** {@code ceil(utf8Bytes(system+user)/4)}. */
    public long estimateInputTokens(String systemPrompt, String userPrompt) {
        long bytes = utf8Length(systemPrompt) + utf8Length(userPrompt);
        return (bytes + TOKEN_BYTES_HEURISTIC - 1) / TOKEN_BYTES_HEURISTIC;
    }

    /**
     * Chi phí provider thật của mọi attempt: cộng token trước, ceil một lần.
     */
    public long computeProviderCostMicro(AiResolvedPrice price, List<AiUsage> usages) {
        if (INTERNAL_PROVIDER.equals(price.getProvider())) {
            return 0L;
        }
        if (usages == null || usages.isEmpty()) {
            throw new IllegalArgumentException("Provider usage is required");
        }
        long cost = 0;
        for (AiUsage usage : usages) {
            requireValidUsage(usage);
            cost = Math.addExact(cost, tokenCost(price, usage));
        }
        return cost;
    }

    public long computeProviderCostMicro(AiResolvedPrice price, AiUsage usage) {
        if (price.isFixedRequest()) return 0L;
        return computeProviderCostMicro(price, usage == null ? List.of() : List.of(usage));
    }

    /**
     * Tiền thực thu user: chỉ tính usage của attempt thắng.
     */
    public long computeBilledMicro(AiResolvedPrice price, AiUsage winningUsage) {
        if (price.isFixedRequest()) return fixedCost(price);
        if (!INTERNAL_PROVIDER.equals(price.getProvider())) {
            requireValidUsage(winningUsage);
        }
        return tokenCost(price, winningUsage);
    }

    public static void requireValidUsage(AiUsage usage) {
        if (usage == null || usage.getPromptTokens() == null || usage.getCompletionTokens() == null
                || usage.getPromptTokens() < 0 || usage.getCompletionTokens() < 0
                || (usage.getTotalTokens() != null && usage.getTotalTokens() < 0)) {
            throw new IllegalArgumentException("Missing, partial or negative provider usage");
        }
    }

    private long tokenCost(AiResolvedPrice price, AiUsage usage) {
        if (!"TEXT".equals(price.getUsageUnit()) || price.getInputRateMicroPerToken() < 0
                || price.getOutputRateMicroPerToken() < 0) {
            throw new IllegalArgumentException("Invalid text price");
        }
        return Math.addExact(Math.multiplyExact((long) usage.getPromptTokens(), price.getInputRateMicroPerToken()),
                Math.multiplyExact((long) usage.getCompletionTokens(), price.getOutputRateMicroPerToken()));
    }

    public long computeAudioProviderCostMicro(AiResolvedPrice price, double durationSeconds) {
        if (!UNIT_AUDIO_SECOND.equals(price.getUsageUnit()) || price.getAudioPriceId() == null
                || price.getAudioRateMicroPerSecond() < 0 || !Double.isFinite(durationSeconds)
                || durationSeconds < 0) {
            throw new IllegalArgumentException("Audio price and nonnegative duration are required");
        }
        return BigDecimal.valueOf(durationSeconds).multiply(BigDecimal.valueOf(price.getAudioRateMicroPerSecond()))
                .setScale(0, RoundingMode.CEILING).longValueExact();
    }

    public long computeAudioBilledMicro(AiResolvedPrice price, double durationSeconds) {
        long providerCost = computeAudioProviderCostMicro(price, durationSeconds);
        return price.isFixedRequest() ? fixedCost(price) : providerCost;
    }

    public long estimateAudioReserveMicro(AiResolvedPrice price, double durationSeconds) {
        return computeAudioBilledMicro(price, durationSeconds);
    }

    private long fixedCost(AiResolvedPrice price) {
        if (price.getFixedMicro() < 0) throw new IllegalArgumentException("Negative fixed price");
        return price.getFixedMicro();
    }

    /**
     * Phiên bản bảng giá đã áp cho request, dùng cho header {@code X-AI-Price-Version}.
     *
     * <p>Giá trị là id dòng giá thật đã dùng ({@code FIXED:<id>} hoặc
     * {@code METERED:<inputId>/<outputId>}), để client/đối soát biết request chạy theo
     * dòng giá nào mà không cần đọc {@code price_snapshot}.</p>
     */
    public String priceVersion(AiResolvedPrice price) {
        if (price == null) {
            return null;
        }
        if (price.isFixedRequest()) {
            return price.getFixedPriceId() == null ? null : "FIXED:" + price.getFixedPriceId();
        }
        if (UNIT_AUDIO_SECOND.equals(price.getUsageUnit())) return "AUDIO:" + price.getAudioPriceId();
        if (price.getInputPriceId() == null && price.getOutputPriceId() == null) {
            return null;
        }
        return "METERED:" + price.getInputPriceId() + "/" + price.getOutputPriceId();
    }

    /**
     * Snapshot JSON để lưu vào {@code ai_credit_tx.price_snapshot}. Đọc lại giao dịch
     * cũ dùng snapshot này, không join bảng giá.
     */
    public String snapshot(AiResolvedPrice price) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("featureCode", price.getFeatureCode());
        map.put("provider", price.getProvider());
        map.put("model", price.getModel());
        map.put("billingType", price.getBillingType());
        map.put("priceId", price.isFixedRequest() ? price.getFixedPriceId() : price.getInputPriceId());
        map.put("usageUnit", price.getUsageUnit());
        map.put("audioPriceId", price.getAudioPriceId());
        map.put("audioEffectiveFrom", toIso(price.getAudioEffectiveFrom()));
        map.put("fixedPriceId", price.getFixedPriceId());
        map.put("inputPriceId", price.getInputPriceId());
        map.put("outputPriceId", price.getOutputPriceId());
        map.put("fixedMicro", price.getFixedMicro());
        map.put("inputRateMicroPerToken", price.getInputRateMicroPerToken());
        map.put("outputRateMicroPerToken", price.getOutputRateMicroPerToken());
        map.put("audioRateMicroPerSecond", price.getAudioRateMicroPerSecond());
        map.put("effectiveFrom", toIso(price.isFixedRequest()
                ? price.getFixedEffectiveFrom() : price.getInputEffectiveFrom()));
        map.put("inputEffectiveFrom", toIso(price.getInputEffectiveFrom()));
        map.put("outputEffectiveFrom", toIso(price.getOutputEffectiveFrom()));
        try {
            return objectMapper.writeValueAsString(map);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không tạo được price snapshot", e);
        }
    }

    private AiResolvedPrice loadPrice(AiFeatureConfig config, Instant at, boolean audio) {
        if (config == null || at == null
                || (!AiResolvedPrice.BILLING_FIXED.equals(config.getBillingType())
                && !AiResolvedPrice.BILLING_METERED.equals(config.getBillingType()))) {
            throw new AiPriceNotConfiguredException("Explicit FIXED or METERED billingType is required");
        }
        String provider = config.getProvider();
        String model = config.getModel();
        if (provider == null || provider.isBlank() || model == null || model.isBlank()) {
            throw new AiPriceNotConfiguredException("Provider and model are required");
        }
        var result = AiResolvedPrice.builder().featureCode(config.getFeatureCode()).provider(provider)
                .model(model).billingType(config.getBillingType()).usageUnit(audio ? UNIT_AUDIO_SECOND : "TEXT");
        if (AiResolvedPrice.BILLING_FIXED.equals(config.getBillingType())) {
            String key = config.getPriceKey() == null || config.getPriceKey().isBlank()
                    ? config.getFeatureCode() : config.getPriceKey();
            if (key.startsWith("FIXED:")) key = key.substring("FIXED:".length());
            AiPrice fixed = requiredPrice(INTERNAL_PROVIDER, key, UNIT_FIXED_REQUEST, at);
            result.fixedMicro(fixed.getPriceMicroPerUnit()).fixedPriceId(fixed.getId())
                    .fixedEffectiveFrom(fixed.getEffectiveFrom());
        }
        if (!INTERNAL_PROVIDER.equals(provider)
                && AiResolvedPrice.BILLING_METERED.equals(config.getBillingType())) {
            if (audio) {
                AiPrice rate = requiredPrice(provider, model, UNIT_AUDIO_SECOND, at);
                result.audioRateMicroPerSecond(rate.getPriceMicroPerUnit()).audioPriceId(rate.getId())
                        .audioEffectiveFrom(rate.getEffectiveFrom());
            } else {
                AiPrice input = requiredPrice(provider, model, UNIT_TEXT_INPUT, at);
                AiPrice output = requiredPrice(provider, model, UNIT_TEXT_OUTPUT, at);
                result.inputPriceId(input.getId()).outputPriceId(output.getId())
                        .inputRateMicroPerToken(input.getPriceMicroPerUnit())
                        .outputRateMicroPerToken(output.getPriceMicroPerUnit())
                        .inputEffectiveFrom(input.getEffectiveFrom()).outputEffectiveFrom(output.getEffectiveFrom());
            }
        } else if (AiResolvedPrice.BILLING_METERED.equals(config.getBillingType())) {
            throw new AiPriceNotConfiguredException("Internal operations require fixed pricing");
        }
        return result.build();
    }

    private AiPrice requiredPrice(String provider, String model, String unit, Instant at) {
        String cacheKey = provider + "|" + model + "|" + unit;
        long now = System.currentTimeMillis();
        CachedPrice cached = priceCache.get(cacheKey);
        AiPrice row;
        if (cached != null && now - cached.loadedAt() <= CACHE_TTL_MILLIS) {
            row = cached.price();
        } else {
            row = priceRepository
                    .findFirstByProviderAndModelAndUnitAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                            provider, model, unit, at)
                    .orElseThrow(() -> new AiPriceNotConfiguredException(
                            "Missing price: " + provider + "/" + model + "/" + unit));
            priceCache.put(cacheKey, new CachedPrice(row, now));
        }
        if (row.getPriceMicroPerUnit() == null || row.getPriceMicroPerUnit() < 0) {
            throw new AiPriceNotConfiguredException("Invalid price: " + provider + "/" + model + "/" + unit);
        }
        return row;
    }

    private record CachedPrice(AiPrice price, long loadedAt) {}

    private static long utf8Length(String value) {
        return value == null ? 0L : value.getBytes(StandardCharsets.UTF_8).length;
    }

    private static long ceilMicro(double value) {
        return value <= 0 ? 0L : (long) Math.ceil(value);
    }

    private static String toIso(Instant instant) {
        return instant == null ? null : instant.toString();
    }

}

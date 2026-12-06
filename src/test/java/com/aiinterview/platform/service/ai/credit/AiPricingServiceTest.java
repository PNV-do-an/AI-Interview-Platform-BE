package com.aiinterview.platform.service.ai.credit;

import com.aiinterview.platform.common.exception.AiPriceNotConfiguredException;
import com.aiinterview.platform.config.AiCreditProperties;
import com.aiinterview.platform.model.entity.AiPrice;
import com.aiinterview.platform.model.entity.AiFeatureConfig;
import com.aiinterview.platform.model.repository.AiPriceRepository;
import com.aiinterview.platform.service.ai.credit.model.AiResolvedPrice;
import com.aiinterview.platform.service.ai.credit.model.AiUsage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Số học metering theo fixture mục 4 của đặc tả (sai số 0).
 *
 * <p>Mỗi test chia 3 khối comment Arrange → Act → Assert.</p>
 */
class AiPricingServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-02T00:00:00Z");
    private static final String PROVIDER = "openai";
    private static final String MODEL = "gpt-4o-mini";
    private static final String FEATURE = "SCAN_CV_UPLOAD";

    private AiPriceRepository priceRepository;
    private ObjectMapper objectMapper;
    private AiPricingService service;

    @BeforeEach
    void setUp() {
        priceRepository = mock(AiPriceRepository.class);
        objectMapper = new ObjectMapper();
        service = new AiPricingService(priceRepository, objectMapper, new AiCreditProperties());
    }

    @Test
    void estimateReserveMatchesFixtureOfMilestoneSpec() {
        // Arrange: 12.000 ký tự ASCII = 12.000 byte → 3.000 token; biên 20% → 3.600 token
        stubMeteredPrice(150, 600);
        AiResolvedPrice price = service.resolvePriceAt(FEATURE, PROVIDER, MODEL, NOW);
        String prompt = "x".repeat(12_000);

        // Act
        long reserve = service.estimateReserveMicro(price, null, prompt, 2048);

        // Assert: 3.600×150 + 2.048×600 = 1.768.800 µc
        assertThat(reserve).isEqualTo(1_768_800L);
        assertThat(service.estimateInputTokens(null, prompt)).isEqualTo(3_000L);
    }

    @Test
    void ceilIsAppliedAtMicroBoundaryAfterSafetyAdjustment() {
        // Arrange: 12.001 byte → ceil(12.001/4) = 3.001 token; ×1,2 = 3.601,2 → ceil 3.602
        stubMeteredPrice(150, 600);
        AiResolvedPrice price = service.resolvePriceAt(FEATURE, PROVIDER, MODEL, NOW);

        // Act
        long reserve = service.estimateReserveMicro(price, null, "x".repeat(12_001), 2048);

        // Assert: 3.602×150 + 2.048×600 = 1.769.100
        assertThat(reserve).isEqualTo(1_769_100L);
    }

    @Test
    void billedUsesOnlyWinningAttemptWhileProviderCostUsesEveryAttempt() {
        // Arrange: 3 attempt (2 lỗi schema, attempt 3 thắng)
        stubMeteredPrice(150, 600);
        AiResolvedPrice price = service.resolvePriceAt(FEATURE, PROVIDER, MODEL, NOW);
        AiUsage attempt1 = usage(3000, 900);
        AiUsage attempt2 = usage(0, 0);
        AiUsage attempt3 = usage(3100, 950);

        // Act
        long providerCost = service.computeProviderCostMicro(price, List.of(attempt1, attempt2, attempt3));
        long billed = service.computeBilledMicro(price, attempt3);

        // Assert: provider cost = (6.100×150 + 1.850×600) = 2.025.000; billed chỉ attempt 3
        assertThat(providerCost).isEqualTo(2_025_000L);
        assertThat(billed).isEqualTo(1_035_000L);
    }

    @Test
    void settleFixtureMatchesReserveCostAndRefund() {
        // Arrange: reserve 1.768.800, usage thật 3.000 in + 1.000 out
        stubMeteredPrice(150, 600);
        AiResolvedPrice price = service.resolvePriceAt(FEATURE, PROVIDER, MODEL, NOW);
        long reserve = service.estimateReserveMicro(price, null, "x".repeat(12_000), 2048);

        // Act
        long billed = service.computeBilledMicro(price, usage(3000, 1000));
        long refund = reserve - billed;

        // Assert
        assertThat(billed).isEqualTo(1_050_000L);
        assertThat(refund).isEqualTo(718_800L);
    }

    @Test
    void snapshotKeepsOldRateAfterPriceTableChanges() throws Exception {
        // Arrange: giao dịch cũ dùng giá 600 µc/token output
        stubMeteredPrice(150, 600);
        AiResolvedPrice oldPrice = service.resolvePriceAt(FEATURE, PROVIDER, MODEL, NOW);
        String oldSnapshot = service.snapshot(oldPrice);

        // Act: admin thêm giá mới 900 µc/token output
        service.clearCache();
        stubMeteredPrice(150, 900);
        AiResolvedPrice newPrice = service.resolvePriceAt(FEATURE, PROVIDER, MODEL, NOW);

        // Assert: snapshot cũ vẫn 600, request mới dùng 900
        JsonNode snapshotNode = objectMapper.readTree(oldSnapshot);
        assertThat(snapshotNode.get("outputRateMicroPerToken").asLong()).isEqualTo(600L);
        // Giá METERED gồm 2 dòng: priceId trỏ dòng input, kèm id từng dòng để đối soát
        assertThat(snapshotNode.get("priceId").asLong()).isEqualTo(10L);
        assertThat(snapshotNode.get("inputPriceId").asLong()).isEqualTo(10L);
        assertThat(snapshotNode.get("outputPriceId").asLong()).isEqualTo(11L);
        assertThat(snapshotNode.get("effectiveFrom").asText()).isNotBlank();
        assertThat(newPrice.getOutputRateMicroPerToken()).isEqualTo(900L);
    }

    @Test
    void fixedRequestPriceIgnoresUsage() {
        // Arrange: feature báo cáo giá cố định 1.500.000 µc, không có giá token
        when(priceRepository.findFirstByProviderAndModelAndUnitAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                eq("internal"), eq("EXPORT_REPORT"), eq("FIXED_REQUEST"), any(Instant.class)))
                .thenReturn(Optional.of(AiPrice.builder()
                        .id(99L).provider("internal").model("EXPORT_REPORT").unit("FIXED_REQUEST")
                        .priceMicroPerUnit(1_500_000L).effectiveFrom(NOW).build()));

        // Act
        AiResolvedPrice price = service.resolvePriceAt("EXPORT_REPORT", "internal", "EXPORT_REPORT", NOW);

        // Assert
        assertThat(price.isFixedRequest()).isTrue();
        assertThat(service.estimateReserveMicro(price, null, "ignored", 2048)).isEqualTo(1_500_000L);
        assertThat(service.computeBilledMicro(price, null)).isEqualTo(1_500_000L);
        assertThat(service.computeProviderCostMicro(price, List.of(usage(1000, 1000)))).isZero();
    }

    @Test
    void missingPriceFailsClosed() {
        // Arrange: không có dòng giá nào
        // Act + Assert
        assertThatThrownBy(() -> service.resolvePriceAt(FEATURE, PROVIDER, MODEL, NOW))
                .isInstanceOf(AiPriceNotConfiguredException.class);
    }

    @Test
    void fixedAiUsesConfiguredKeyWithoutProviderRates() {
        AiFeatureConfig config = AiFeatureConfig.builder().featureCode(FEATURE).provider(PROVIDER)
                .model(MODEL).billingType("FIXED").billingMode("SHADOW").priceKey("fixed-key").build();
        when(priceRepository.findFirstByProviderAndModelAndUnitAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                eq("internal"), eq("fixed-key"), eq("FIXED_REQUEST"), any(Instant.class)))
                .thenReturn(Optional.of(AiPrice.builder().id(99L).priceMicroPerUnit(500L).effectiveFrom(NOW).build()));
        AiResolvedPrice price = service.resolvePriceAt(config, NOW);
        assertThat(price.isFixedRequest()).isTrue();
        assertThat(service.computeBilledMicro(price, usage(10, 20))).isEqualTo(500);
        assertThat(service.computeProviderCostMicro(price, List.of(usage(10, 20), usage(1, 2)))).isZero();
        config.setBillingType("METERED");
        when(priceRepository.findFirstByProviderAndModelAndUnitAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                eq(PROVIDER), eq(MODEL), eq("TEXT_INPUT"), any(Instant.class)))
                .thenReturn(Optional.of(AiPrice.builder().id(100L).priceMicroPerUnit(2L).effectiveFrom(NOW).build()));
        when(priceRepository.findFirstByProviderAndModelAndUnitAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                eq(PROVIDER), eq(MODEL), eq("TEXT_OUTPUT"), any(Instant.class)))
                .thenReturn(Optional.of(AiPrice.builder().id(101L).priceMicroPerUnit(3L).effectiveFrom(NOW).build()));
        assertThat(service.resolvePriceAt(config, NOW).isFixedRequest()).isFalse();
        config.setBillingType("ENFORCE");
        assertThatThrownBy(() -> service.resolvePriceAt(config, NOW)).isInstanceOf(AiPriceNotConfiguredException.class);
    }

    @Test
    void invalidUsageAndRatesFailClosed() {
        stubMeteredPrice(2, 3);
        AiResolvedPrice price = service.resolvePriceAt(FEATURE, PROVIDER, MODEL, NOW);
        for (AiUsage invalid : List.of(AiUsage.builder().promptTokens(10).build(), usage(-1, 2),
                AiUsage.builder().promptTokens(1).completionTokens(2).totalTokens(-1).build())) {
            assertThatThrownBy(() -> service.computeBilledMicro(price, invalid)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.computeProviderCostMicro(price, invalid)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> service.computeBilledMicro(price, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.computeProviderCostMicro(price, List.of())).isInstanceOf(IllegalArgumentException.class);
        service.clearCache();
        stubMeteredPrice(-1, 3);
        assertThatThrownBy(() -> service.resolvePriceAt(FEATURE, PROVIDER, MODEL, NOW)).isInstanceOf(AiPriceNotConfiguredException.class);
    }

    @Test
    void audioUsesDurationAndSnapshotsItsRate() throws Exception {
        when(priceRepository.findFirstByProviderAndModelAndUnitAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                eq(PROVIDER), eq(MODEL), eq("AUDIO_SECOND"), any(Instant.class)))
                .thenReturn(Optional.of(AiPrice.builder().id(50L).priceMicroPerUnit(3L).effectiveFrom(NOW).build()));
        AiResolvedPrice price = service.resolveAudioPrice(AiFeatureConfig.builder().featureCode(FEATURE)
                .provider(PROVIDER).model(MODEL).billingType("METERED").build());
        assertThat(service.computeAudioProviderCostMicro(price, 1.5)).isEqualTo(5);
        assertThat(service.estimateAudioReserveMicro(price, 1.5)).isEqualTo(5);
        assertThat(objectMapper.readTree(service.snapshot(price)).get("audioPriceId").asLong()).isEqualTo(50);
        assertThatThrownBy(() -> service.computeAudioBilledMicro(price, -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.computeAudioBilledMicro(price, Double.NaN)).isInstanceOf(IllegalArgumentException.class);
    }

    private void stubMeteredPrice(long inputRate, long outputRate) {
        when(priceRepository.findFirstByProviderAndModelAndUnitAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                eq(PROVIDER), eq(MODEL), eq("TEXT_INPUT"), any(Instant.class)))
                .thenReturn(Optional.of(AiPrice.builder()
                        .id(10L).provider(PROVIDER).model(MODEL).unit("TEXT_INPUT")
                        .priceMicroPerUnit(inputRate).effectiveFrom(NOW).build()));
        when(priceRepository.findFirstByProviderAndModelAndUnitAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                eq(PROVIDER), eq(MODEL), eq("TEXT_OUTPUT"), any(Instant.class)))
                .thenReturn(Optional.of(AiPrice.builder()
                        .id(11L).provider(PROVIDER).model(MODEL).unit("TEXT_OUTPUT")
                        .priceMicroPerUnit(outputRate).effectiveFrom(NOW).build()));
    }

    private static AiUsage usage(int promptTokens, int completionTokens) {
        return AiUsage.builder()
                .promptTokens(promptTokens)
                .completionTokens(completionTokens)
                .totalTokens(promptTokens + completionTokens)
                .build();
    }
}

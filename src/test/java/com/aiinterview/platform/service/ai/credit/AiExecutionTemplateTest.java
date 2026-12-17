package com.aiinterview.platform.service.ai.credit;

import com.aiinterview.platform.common.exception.AiCreditInsufficientException;
import com.aiinterview.platform.common.exception.AiInvalidOutputException;
import com.aiinterview.platform.common.exception.AiRateLimitExceededException;
import com.aiinterview.platform.common.exception.AiUpstreamException;
import com.aiinterview.platform.config.AIConfig;
import com.aiinterview.platform.config.AiCreditProperties;
import com.aiinterview.platform.model.dto.response.CvParseResponse;
import com.aiinterview.platform.model.entity.AiCreditBalance;
import com.aiinterview.platform.model.entity.AiCreditPeriod;
import com.aiinterview.platform.model.entity.AiCreditTx;
import com.aiinterview.platform.model.entity.AiFeatureConfig;
import com.aiinterview.platform.model.entity.AiPrice;
import com.aiinterview.platform.model.entity.AiUsageLog;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.repository.AiCreditBalanceRepository;
import com.aiinterview.platform.model.repository.AiCreditPeriodRepository;
import com.aiinterview.platform.model.repository.AiCreditTxRepository;
import com.aiinterview.platform.model.repository.AiFeatureConfigRepository;
import com.aiinterview.platform.model.repository.AiPriceRepository;
import com.aiinterview.platform.model.repository.AiUsageLogRepository;
import com.aiinterview.platform.service.admin.AiRuntimeSettings;
import com.aiinterview.platform.service.ai.credit.handler.ExtractJdSkillsHandler;
import com.aiinterview.platform.service.ai.credit.handler.ScanCvTextHandler;
import com.aiinterview.platform.service.ai.credit.model.AiCompletionRequest;
import com.aiinterview.platform.service.ai.credit.model.AiExecutionResult;
import com.aiinterview.platform.service.ai.credit.model.AiResponse;
import com.aiinterview.platform.service.ai.credit.model.AiUsage;
import com.aiinterview.platform.service.infra.OpenAiClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Hành vi của khung chung theo ma trận kết quả mục 6 và danh sách test bắt buộc của M2a.
 *
 * <p>Không gọi mạng: {@link OpenAiClient} được mock. Sổ cái dùng service thật với
 * repository mock (cùng kỹ thuật như {@code CreditLedgerServiceTest}) để kiểm chứng
 * bút toán/số dư thật thay vì chỉ verify lời gọi.</p>
 */
class AiExecutionTemplateTest {

    private static final String FEATURE = "SCAN_CV_UPLOAD";
    private static final String PROVIDER = "openai";
    private static final String MODEL = "gpt-4o-mini";
    private static final String SYSTEM_PROMPT = "SYSTEM-RULES";
    private static final long GRANT = 20_000_000L;
    private static final long BILLED_3000_1000 = 1_050_000L;

    private AiFeatureConfigRepository featureConfigRepository;
    private AiFeatureConfigService featureConfigService;
    private AiCreditBalanceRepository balanceRepository;
    private AiCreditPeriodRepository periodRepository;
    private AiCreditTxRepository txRepository;
    private AiUsageLogRepository usageLogRepository;
    private CreditLedgerService ledgerService;
    private OpenAiClient openAiClient;
    private AiRateLimiter rateLimiter;
    private AiRuntimeSettings aiRuntimeSettings;
    private AIConfig aiConfig;

    private AiExecutionTemplate template;
    private CvHandler handler;
    private ScanCvTextHandler scanCvTextHandler;

    private User user;
    private AiCreditBalance balance;
    private List<AiCreditTx> ledger;
    private List<AiUsageLog> usageLogs;
    private AtomicReference<AiCreditPeriod> periodRef;

    @BeforeEach
    void setUp() {
        AiCreditProperties properties = new AiCreditProperties();
        properties.setPriceCacheSeconds(0); // bỏ cache để mỗi test dùng mock sạch

        user = User.builder().id(1L).email("user@example.com").password("x").fullName("Test User").build();
        balance = AiCreditBalance.builder().user(user).balanceMicro(0L).build();
        ledger = new ArrayList<>();
        usageLogs = new ArrayList<>();
        periodRef = new AtomicReference<>();

        aiConfig = new AIConfig();
        aiConfig.setModel("gpt-4o-mini");
        featureConfigRepository = mock(AiFeatureConfigRepository.class);
        featureConfigService = new AiFeatureConfigService(featureConfigRepository, aiConfig);

        AiPriceRepository priceRepository = mock(AiPriceRepository.class);
        AiPricingService pricingService =
                new AiPricingService(priceRepository, new ObjectMapper(), properties);
        when(priceRepository
                .findFirstByProviderAndModelAndUnitAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        anyString(), anyString(), anyString(), any(Instant.class)))
                .thenAnswer(inv -> stubPrice(inv.getArgument(2)));

        balanceRepository = mock(AiCreditBalanceRepository.class);
        periodRepository = mock(AiCreditPeriodRepository.class);
        txRepository = mock(AiCreditTxRepository.class);
        ledgerService = new CreditLedgerService(balanceRepository, periodRepository, txRepository, properties);

        usageLogRepository = mock(AiUsageLogRepository.class);
        AiUsageLogService usageLogService = new AiUsageLogService(usageLogRepository);
        openAiClient = mock(OpenAiClient.class);
        rateLimiter = new AiRateLimiter(properties);
        aiRuntimeSettings = mock(AiRuntimeSettings.class);
        when(aiRuntimeSettings.promptConfig()).thenReturn("");
        when(aiRuntimeSettings.evaluatorModel()).thenReturn("SMART_EVALUATOR_V2_5");
        handler = new CvHandler(new AiResponseValidator(new ObjectMapper()));
        AiResponseValidator validator = new AiResponseValidator(new ObjectMapper());
        scanCvTextHandler = new ScanCvTextHandler(validator);
        ExtractJdSkillsHandler extractJdSkillsHandler = new ExtractJdSkillsHandler(validator);

        template = new AiExecutionTemplate(featureConfigService, pricingService, ledgerService,
                openAiClient, usageLogService, rateLimiter, aiRuntimeSettings, aiConfig,
                List.of(handler, scanCvTextHandler, extractJdSkillsHandler));

        stubLedgerRepositories();
        when(usageLogRepository.save(any(AiUsageLog.class))).thenAnswer(inv -> {
            AiUsageLog log = inv.getArgument(0);
            usageLogs.add(log);
            return log;
        });
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void insufficientCreditReturns402WithoutCallingProviderOrWritingLedger() {
        // Arrange: kỳ hiện tại đã dùng hết grant, không có số dư mua
        stubFeature("ENFORCE", 2);
        seedBalance(0L, GRANT); // grant đã dùng hết

        // Act + Assert
        assertThatThrownBy(() -> template.execute(FEATURE, "cv-text", "req-1", null))
                .isInstanceOf(AiCreditInsufficientException.class);

        verify(openAiClient, never()).complete(any());
        assertThat(ledger).isEmpty(); // không có RESERVE/USAGE nào được ghi
        assertThat(balance.getBalanceMicro()).isZero();
        assertThat(usageLogs).isEmpty();
    }

    @Test
    void successOnFirstAttemptSettlesOnceAndChargesOnlyWinningUsage() {
        // Arrange
        stubFeature("ENFORCE", 2);
        seedBalance(GRANT, 0L);
        when(openAiClient.complete(any())).thenReturn(response("{\"name\":\"ok\"}", usage(3000, 1000)));

        // Act
        AiExecutionResult<String> result = template.execute(FEATURE, "cv-text", "req-2", "key-1");

        // Assert: 1 lần gọi provider, 1 bút toán USAGE, tiền đúng fixture
        assertThat(result.getValue()).isEqualTo("ok");
        assertThat(result.getBilledMicro()).isEqualTo(BILLED_3000_1000);
        assertThat(result.getProviderCostMicro()).isEqualTo(BILLED_3000_1000);
        assertThat(result.getAttempts()).isEqualTo(1);
        assertThat(result.getMode()).isEqualTo("ENFORCE");
        verify(openAiClient, times(1)).complete(any());

        assertThat(usageEntries()).hasSize(1); // charge_count = 1
        assertThat(balance.getBalanceMicro()).isEqualTo(GRANT - BILLED_3000_1000);
        assertThat(ledgerSum()).isEqualTo(balance.getBalanceMicro());
        assertThat(usageLogs).hasSize(1);
        assertThat(usageLogs.get(0).getBilledMicro()).isEqualTo(BILLED_3000_1000);
        assertThat(usageLogs.get(0).getOutcome()).isEqualTo(AiUsageLogService.OUTCOME_SUCCESS);
        assertThat(usageLogs.get(0).isUsageEstimated()).isFalse();
    }

    @Test
    void secondAttemptSuccessChargesWinnerAndSumsProviderCostOfBothAttempts() {
        // Arrange: attempt 1 trả JSON hỏng, attempt 2 hợp lệ
        stubFeature("ENFORCE", 2);
        seedBalance(GRANT, 0L);
        when(openAiClient.complete(any()))
                .thenReturn(response("day la json hong", usage(3000, 900)))
                .thenReturn(response("{\"name\":\"ok\"}", usage(3100, 950)));

        // Act
        AiExecutionResult<String> result = template.execute(FEATURE, "cv-text", "req-3", null);

        // Assert: chỉ trả token của attempt 2, provider cost là tổng 2 attempt
        long expectedBilled = 3100L * 150 + 950L * 600;      // 1.035.000
        long expectedProviderCost = (3000L * 150 + 900L * 600) + expectedBilled; // 2.025.000
        assertThat(result.getAttempts()).isEqualTo(2);
        assertThat(result.getBilledMicro()).isEqualTo(expectedBilled);
        assertThat(result.getProviderCostMicro()).isEqualTo(expectedProviderCost);
        assertThat(balance.getBalanceMicro()).isEqualTo(GRANT - expectedBilled);

        // 2 dòng usage log, chỉ dòng thắng có billed > 0
        assertThat(usageLogs).hasSize(2);
        assertThat(usageLogs.get(0).getAttempt()).isEqualTo(1);
        assertThat(usageLogs.get(0).getBilledMicro()).isZero();
        assertThat(usageLogs.get(0).getOutcome()).isEqualTo(AiUsageLogService.OUTCOME_INVALID_OUTPUT);
        assertThat(usageLogs.get(1).getAttempt()).isEqualTo(2);
        assertThat(usageLogs.get(1).getBilledMicro()).isEqualTo(expectedBilled);
        assertThat(usageLogs.stream().mapToLong(AiUsageLog::getProviderCostMicro).sum())
                .isEqualTo(expectedProviderCost);

        // Attempt 2 phải mang thông báo lỗi cụ thể; system prompt giữ nguyên và không lộ dữ liệu
        ArgumentCaptor<AiCompletionRequest> captor = ArgumentCaptor.forClass(AiCompletionRequest.class);
        verify(openAiClient, times(2)).complete(captor.capture());
        List<AiCompletionRequest> providerRequests = captor.getAllValues();
        AiCompletionRequest first = providerRequests.get(0);
        AiCompletionRequest second = providerRequests.get(1);
        assertThat(first.getUserPrompt()).doesNotContain("Lần trước output không hợp lệ");
        assertThat(second.getUserPrompt()).contains("Lần trước output không hợp lệ")
                .contains("JSON không hợp lệ");
        assertThat(second.getSystemPrompt()).isEqualTo(SYSTEM_PROMPT);
        assertThat(second.getSystemPrompt()).isEqualTo(first.getSystemPrompt());
        // Cấu hình server thắng cấu hình do handler/client gửi lên (INV-8)
        assertThat(second.getModel()).isEqualTo(MODEL);
    }

    @Test
    void allAttemptsInvalidRefundsAndThrows502UpstreamFailed() {
        // Arrange
        stubFeature("ENFORCE", 2);
        seedBalance(GRANT, 0L);
        when(openAiClient.complete(any())).thenReturn(response("{\"other\":1}", usage(3000, 1000)));

        // Act + Assert
        assertThatThrownBy(() -> template.execute(FEATURE, "cv-text", "req-4", null))
                .isInstanceOfSatisfying(AiUpstreamException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(AiUpstreamException.CODE);
                    assertThat(ex.getAttempts()).isEqualTo(2);
                    assertThat(ex.getCauseCode()).isEqualTo(AiUpstreamException.CAUSE_INVALID_OUTPUT);
                    assertThat(ex.getRequestId()).isEqualTo("req-4");
                });
        verify(openAiClient, times(2)).complete(any());
        assertThat(balance.getBalanceMicro()).isEqualTo(GRANT);
        assertThat(ledgerSum()).isEqualTo(balance.getBalanceMicro());
        assertThat(findEntry("req-4", CreditLedgerService.ENTRY_REFUND)).isNotNull();
    }

    @Test
    void missingUsageFailsAfterSingleAttemptAndRefunds() {
        // Arrange: provider không trả usage ⇒ fail-closed, không retry
        stubFeature("ENFORCE", 3);
        seedBalance(GRANT, 0L);
        when(openAiClient.complete(any())).thenReturn(
                AiResponse.builder().content("{\"name\":\"ok\"}").usage(null).finishReason("stop").build());

        // Act + Assert
        assertThatThrownBy(() -> template.execute(FEATURE, "cv-text", "req-5", null))
                .isInstanceOfSatisfying(AiUpstreamException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(AiUpstreamException.CODE_USAGE_MISSING);
                    assertThat(ex.getAttempts()).isEqualTo(1);
                });
        verify(openAiClient, times(1)).complete(any());
        assertThat(balance.getBalanceMicro()).isEqualTo(GRANT);
        assertThat(ledgerSum()).isEqualTo(balance.getBalanceMicro());
        assertThat(usageLogs).hasSize(1);
        assertThat(usageLogs.get(0).getOutcome()).isEqualTo(AiUsageLogService.OUTCOME_USAGE_MISSING);
        assertThat(findEntry("req-5", CreditLedgerService.ENTRY_REFUND)).isNotNull();
    }

    @Test
    void contentBlockedDoesNotRetryAndRefunds() {
        // Arrange
        stubFeature("ENFORCE", 3);
        seedBalance(GRANT, 0L);
        when(openAiClient.complete(any())).thenReturn(
                AiResponse.builder().content("").usage(usage(3000, 10)).finishReason("CONTENT_BLOCKED").build());

        // Act + Assert
        assertThatThrownBy(() -> template.execute(FEATURE, "cv-text", "req-6", null))
                .isInstanceOfSatisfying(AiUpstreamException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(AiUpstreamException.CODE);
                    assertThat(ex.getCauseCode()).isEqualTo(AiUpstreamException.CAUSE_CONTENT_BLOCKED);
                    assertThat(ex.getAttempts()).isEqualTo(1);
                });
        verify(openAiClient, times(1)).complete(any());
        assertThat(balance.getBalanceMicro()).isEqualTo(GRANT);
        assertThat(usageLogs.get(0).getOutcome()).isEqualTo(AiUsageLogService.OUTCOME_CONTENT_BLOCKED);
        assertThat(findEntry("req-6", CreditLedgerService.ENTRY_REFUND)).isNotNull();
    }

    @Test
    void shadowModeLogsWouldChargeWithoutTouchingLedger() {
        // Arrange: số dư 0 vẫn phải chạy được (AC-SHADOW-02)
        stubFeature("SHADOW", 2);
        seedBalance(0L, 0L);
        when(openAiClient.complete(any())).thenReturn(response("{\"name\":\"ok\"}", usage(3000, 1000)));

        // Act
        AiExecutionResult<String> result = template.execute(FEATURE, "cv-text", "req-7", null);

        // Assert
        assertThat(result.getValue()).isEqualTo("ok");
        assertThat(result.getMode()).isEqualTo("SHADOW");
        assertThat(result.getBilledMicro()).isZero();
        assertThat(ledger).isEmpty(); // không có RESERVE/USAGE/GRANT nào
        assertThat(usageLogs).hasSize(1);
        assertThat(usageLogs.get(0).getWouldChargeMicro()).isEqualTo(BILLED_3000_1000);
        assertThat(usageLogs.get(0).getBilledMicro()).isZero();
        assertThat(usageLogs.get(0).getMode()).isEqualTo("SHADOW");
    }

    @Test
    void scanCvTextKeepsSystemPromptAcrossAttemptsAndPutsCvAndFeedbackInUserPrompt() {
        // Arrange: DB chưa cấu hình system_prompt ⇒ dùng hằng mặc định của handler
        String featureCode = ScanCvTextHandler.FEATURE_CODE;
        String cvRaw = "CV-RAW-TEXT: Nguyen Van A, Java 3 years";
        stubFeature(featureCode, "ENFORCE", 2, null, true);
        seedBalance(GRANT, 0L);
        when(openAiClient.complete(any()))
                .thenReturn(response("{\"experience\": []}", usage(1000, 100)))
                .thenReturn(response("{\"skills\":[{\"name\":\"Java\",\"years\":3}],"
                        + "\"experience\":[],\"education\":[]}", usage(1100, 120)));

        // Act
        AiExecutionResult<CvParseResponse> result = template.execute(featureCode, cvRaw, "req-cv", null);

        // Assert: parse được CV sau lần thử 2
        assertThat(result.getValue().getSkills()).hasSize(1);
        assertThat(result.getAttempts()).isEqualTo(2);

        // Assert: system prompt không chứa dữ liệu người dùng và không đổi giữa 2 attempt
        ArgumentCaptor<AiCompletionRequest> captor = ArgumentCaptor.forClass(AiCompletionRequest.class);
        verify(openAiClient, times(2)).complete(captor.capture());
        List<AiCompletionRequest> requests = captor.getAllValues();
        assertThat(requests.get(0).getSystemPrompt())
                .isNotBlank()
                .doesNotContain("CV-RAW-TEXT")
                .isEqualTo(requests.get(1).getSystemPrompt());

        // Assert: dữ liệu thô ở user message; feedback lần trước do khung nối vào user message
        assertThat(requests.get(0).getUserPrompt()).isEqualTo(cvRaw);
        assertThat(requests.get(1).getUserPrompt())
                .contains(cvRaw)
                .contains("Lần trước output không hợp lệ")
                .contains("skills");
    }

    @Test
    void appendsAdminPromptToTheFeatureSystemPrompt() {
        // Arrange
        stubFeature("ENFORCE", 1);
        seedBalance(GRANT, 0L);
        when(aiRuntimeSettings.promptConfig()).thenReturn("Luôn trả lời bằng tiếng Việt");
        when(openAiClient.complete(any())).thenReturn(response("{\"name\":\"ok\"}", usage(10, 10)));

        // Act
        template.execute(FEATURE, "cv-text", "req-prompt", null);

        // Assert: prompt cấu hình nối thêm, không thay prompt của feature
        ArgumentCaptor<AiCompletionRequest> captor = ArgumentCaptor.forClass(AiCompletionRequest.class);
        verify(openAiClient).complete(captor.capture());
        assertThat(captor.getValue().getSystemPrompt())
                .startsWith(SYSTEM_PROMPT)
                .contains("Luôn trả lời bằng tiếng Việt");
    }

    @Test
    void usesGpt4oForEvaluationFeatureWhenAdminPicksEnterpriseEvaluator() {
        // Arrange: feature chấm điểm + evaluator GPT4O_ENTERPRISE trên provider openai
        String evalFeature = "AI_INTERVIEW_EVALUATE";
        stubFeature(evalFeature, "ENFORCE", 1, SYSTEM_PROMPT, true);
        seedBalance(GRANT, 0L);
        when(aiRuntimeSettings.evaluatorModel()).thenReturn("GPT4O_ENTERPRISE");
        when(openAiClient.complete(any())).thenReturn(response("{\"name\":\"ok\"}", usage(10, 10)));

        // Act: dùng handler có sẵn làm handler chấm điểm
        template.execute(evalFeature, "cv-text", "req-eval", null, handler);

        // Assert: request và usage log đều ghi model thực tế đã gọi
        ArgumentCaptor<AiCompletionRequest> captor = ArgumentCaptor.forClass(AiCompletionRequest.class);
        verify(openAiClient).complete(captor.capture());
        assertThat(captor.getValue().getModel()).isEqualTo("gpt-4o");
        assertThat(usageLogs).hasSize(1);
        assertThat(usageLogs.get(0).getModel()).isEqualTo("gpt-4o");
    }

    @Test
    void notChargeableFeatureWritesUsageLogWithRealProviderCostButNoLedgerEntries() {
        // Arrange: EXTRACT_JD_SKILLS là chargeable=false
        String featureCode = ExtractJdSkillsHandler.FEATURE_CODE;
        stubFeature(featureCode, "ENFORCE", 1, SYSTEM_PROMPT, false);
        seedBalance(0L, 0L);
        when(openAiClient.complete(any()))
                .thenReturn(response("{\"skills\":[\"Java\",\"Spring Boot\"]}", usage(1200, 80)));

        // Act
        AiExecutionResult<List<String>> result = template.execute(featureCode, "JD text", "req-jd", null);

        // Assert: không có bút toán credit nào (không reserve/settle) và không trừ số dư
        assertThat(result.getValue()).containsExactly("Java", "Spring Boot");
        assertThat(result.getBilledMicro()).isZero();
        assertThat(ledger).isEmpty();

        // Assert: vẫn ghi usage log với chi phí provider thật (AC-FEATURE-CFG-06)
        long expectedProviderCost = 1200L * 150 + 80L * 600;
        assertThat(result.getProviderCostMicro()).isEqualTo(expectedProviderCost);
        assertThat(usageLogs).hasSize(1);
        assertThat(usageLogs.get(0).getFeatureCode()).isEqualTo(featureCode);
        assertThat(usageLogs.get(0).getProviderCostMicro()).isEqualTo(expectedProviderCost);
        assertThat(usageLogs.get(0).getBilledMicro()).isZero();
        assertThat(usageLogs.get(0).getOutcome()).isEqualTo(AiUsageLogService.OUTCOME_SUCCESS);
    }

    @Test
    void twentyFirstRequestInOneMinuteIsRateLimited() {
        // Arrange
        stubFeature("ENFORCE", 1);
        seedBalance(GRANT, 0L);
        when(openAiClient.complete(any())).thenReturn(response("{\"name\":\"ok\"}", usage(10, 10)));

        // Act: 20 request đầu thành công
        for (int i = 0; i < 20; i++) {
            template.execute(FEATURE, "cv-text", "req-rate-" + i, null);
        }

        // Assert: request thứ 21 bị 429, không gọi provider
        assertThatThrownBy(() -> template.execute(FEATURE, "cv-text", "req-rate-20", null))
                .isInstanceOfSatisfying(AiRateLimitExceededException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(AiRateLimitExceededException.CODE);
                    assertThat(ex.getRetryAfterSeconds()).isEqualTo(AiRateLimiter.RETRY_AFTER_SECONDS);
                });
        verify(openAiClient, times(20)).complete(any());
    }

    @Test
    void featureDisabledReturns503WithoutCallingProvider() {
        // Arrange
        stubFeature("ENFORCE", 1);
        AiFeatureConfig disabled = featureConfigRepository.findById(FEATURE).orElseThrow();
        disabled.setEnabled(false);
        featureConfigService.clearCache();

        // Act + Assert
        assertThatThrownBy(() -> template.execute(FEATURE, "cv-text", "req-8", null))
                .isInstanceOf(com.aiinterview.platform.common.exception.AiFeatureDisabledException.class);
        verify(openAiClient, never()).complete(any());
        assertThat(usageLogs).isEmpty();
    }

    // ------------------------------------------------------------------
    // Fixture
    // ------------------------------------------------------------------

    private void stubFeature(String billingMode, int maxAttempts) {
        stubFeature(FEATURE, billingMode, maxAttempts, SYSTEM_PROMPT, true);
    }

    private void stubFeature(String featureCode, String billingMode, int maxAttempts,
                             String systemPrompt, boolean chargeable) {
        AiFeatureConfig config = AiFeatureConfig.builder()
                .featureCode(featureCode)
                .provider(PROVIDER)
                .model(MODEL)
                .systemPrompt(systemPrompt)
                .maxOutputTokens(2048)
                .maxInputTokens(32000)
                .maxAttempts(maxAttempts)
                .temperature(0.3)
                .chargeable(chargeable)
                .billingMode(billingMode)
                .enabled(true)
                .build();
        when(featureConfigRepository.findById(featureCode)).thenReturn(Optional.of(config));
        featureConfigService.clearCache();
    }

    /** balanceMicro = số dư hiện tại; grantUsedMicro = phần grant đã tiêu. */
    private void seedBalance(long balanceMicro, long grantUsedMicro) {
        balance.setBalanceMicro(balanceMicro);
        periodRef.set(AiCreditPeriod.builder()
                .user(user)
                .period(ledgerService.currentPeriod())
                .grantedMicro(GRANT)
                .grantUsedMicro(grantUsedMicro)
                .paidUsedMicro(0L)
                .build());
        if (balanceMicro > 0) {
            ledger.add(AiCreditTx.builder()
                    .requestId("seed-grant")
                    .entryType(CreditLedgerService.ENTRY_GRANT)
                    .amountMicro(balanceMicro)
                    .balanceAfterMicro(balanceMicro)
                    .status(CreditLedgerService.STATUS_GRANTED)
                    .user(user)
                    .build());
        }
    }

    private Optional<AiPrice> stubPrice(String unit) {
        return switch (unit) {
            case AiPricingService.UNIT_TEXT_INPUT -> Optional.of(price(1L, unit, 150));
            case AiPricingService.UNIT_TEXT_OUTPUT -> Optional.of(price(2L, unit, 600));
            default -> Optional.empty();
        };
    }

    private static AiPrice price(Long id, String unit, long microPerUnit) {
        return AiPrice.builder()
                .id(id)
                .provider(PROVIDER)
                .model(MODEL)
                .unit(unit)
                .priceMicroPerUnit(microPerUnit)
                .effectiveFrom(Instant.parse("2026-01-01T00:00:00Z"))
                .build();
    }

    private void stubLedgerRepositories() {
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
        when(txRepository.findFirstByIdempotencyKey(anyString())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            return ledger.stream().filter(tx -> key.equals(tx.getIdempotencyKey())).findFirst();
        });
        when(txRepository.findByStatusAndExpiresAtBefore(eq(CreditLedgerService.STATUS_RESERVED),
                any(LocalDateTime.class))).thenReturn(List.of());
    }

    private AiResponse response(String content, AiUsage usage) {
        return AiResponse.builder()
                .content(content)
                .usage(usage)
                .finishReason("stop")
                .model(MODEL)
                .provider(PROVIDER)
                .build();
    }

    private static AiUsage usage(int promptTokens, int completionTokens) {
        return AiUsage.builder()
                .promptTokens(promptTokens)
                .completionTokens(completionTokens)
                .totalTokens(promptTokens + completionTokens)
                .build();
    }

    private List<AiCreditTx> usageEntries() {
        return ledger.stream()
                .filter(tx -> CreditLedgerService.ENTRY_USAGE.equals(tx.getEntryType()))
                .toList();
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

    /** Handler mẫu: kiểm tra schema bằng {@link AiResponseValidator} như feature thật. */
    private final class CvHandler implements AiFeatureHandler<String> {

        private final AiResponseValidator validator;

        private CvHandler(AiResponseValidator validator) {
            this.validator = validator;
        }

        @Override
        public String featureCode() {
            return FEATURE;
        }

        @Override
        public AiCompletionRequest buildRequest(Object input, String retryFeedback) {
            // Cố tình gửi cấu hình "client" để chứng minh template luôn thắng (INV-8).
            return AiCompletionRequest.builder()
                    .systemPrompt("CLIENT-SUPPLIED-SYSTEM")
                    .userPrompt(String.valueOf(input))
                    .model("client-model")
                    .maxOutputTokens(99)
                    .build();
        }

        @Override
        public String parse(AiResponse response) {
            JsonNode node = validator.requireJsonObject(response);
            if (!node.hasNonNull("name")) {
                throw new AiInvalidOutputException("field `name` thiếu");
            }
            return node.get("name").asText();
        }
    }
}

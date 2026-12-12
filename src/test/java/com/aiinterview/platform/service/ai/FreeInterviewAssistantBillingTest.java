package com.aiinterview.platform.service.ai;

import com.aiinterview.platform.common.exception.AiUpstreamException;
import com.aiinterview.platform.config.AIConfig;
import com.aiinterview.platform.service.admin.AiRuntimeSettings;
import com.aiinterview.platform.model.dto.request.GenerateQuestionRequest;
import com.aiinterview.platform.model.dto.request.EvaluateFreeInterviewRequest;
import com.aiinterview.platform.model.entity.AiFeatureConfig;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.service.ai.credit.*;
import com.aiinterview.platform.service.ai.credit.model.*;
import com.aiinterview.platform.service.infra.OpenAiClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real execution template and service parsers; mock only external boundaries. */
class FreeInterviewAssistantBillingTest {
    private final AiFeatureConfigService config = mock(AiFeatureConfigService.class);
    private final AiPricingService pricing = mock(AiPricingService.class);
    private final CreditLedgerService ledger = mock(CreditLedgerService.class);
    private final OpenAiClient provider = mock(OpenAiClient.class);
    private FreeInterviewAssistantService service;

    @BeforeEach
    void setup() {
        User user = User.builder().id(7L).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
        when(config.getRequired(anyString())).thenAnswer(call -> AiFeatureConfig.builder()
                .featureCode(call.getArgument(0)).provider("openai").model("test")
                .chargeable(true).billingMode("ENFORCE").maxAttempts(2).maxOutputTokens(100).build());
        AiResolvedPrice price = AiResolvedPrice.builder().provider("openai").model("test").build();
        when(pricing.resolvePrice(any())).thenReturn(price);
        when(pricing.estimateReserveMicro(any(), any(), any(), anyInt())).thenReturn(100L);
        when(pricing.computeProviderCostMicro(any(), any(AiUsage.class))).thenReturn(10L);
        when(pricing.computeBilledMicro(any(), any())).thenAnswer(call ->
                ((AiUsage) call.getArgument(1)).getCompletionTokens().longValue());
        when(ledger.settle(anyString(), anyLong(), anyLong(), any(), anyString()))
                .thenAnswer(call -> AiSettleResult.builder().billedMicro(call.getArgument(1))
                        .balanceAfterMicro(900L).build());
        AiRuntimeSettings runtimeSettings = mock(AiRuntimeSettings.class);
        when(runtimeSettings.promptConfig()).thenReturn("");
        when(runtimeSettings.evaluatorModel()).thenReturn("SMART_EVALUATOR_V2_5");
        AIConfig aiConfig = new AIConfig();
        aiConfig.setModel("gpt-4o-mini");
        AiExecutionTemplate template = new AiExecutionTemplate(config, pricing, ledger, provider,
                mock(AiUsageLogService.class), mock(AiRateLimiter.class), runtimeSettings, aiConfig, List.of());
        service = new FreeInterviewAssistantService(template, new ObjectMapper());
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"questionText\":\"  \"}", "{\"questionText\":42}", "[]", "null", "not-json"})
    void invalidQuestion_refundsWithoutSettling(String content) {
        when(provider.complete(any())).thenReturn(response(content, 10));
        assertThatThrownBy(() -> service.generateQuestion(questionRequest()))
                .isInstanceOf(AiUpstreamException.class);
        verify(ledger, never()).settle(anyString(), anyLong(), anyLong(), any(), any());
        verify(ledger).refund(anyString());
        verify(provider, times(2)).complete(any());
    }

    @Test
    void invalidThenValidQuestion_settlesOnlyWinningUsage() {
        when(provider.complete(any())).thenReturn(response("{}", 90),
                response("{\"questionText\":\"Explain your project\"}", 20));
        var result = service.generateQuestion(questionRequest());
        assertThat(result.questionText()).isEqualTo("Explain your project");
        verify(ledger).settle(anyString(), eq(20L), eq(20L), any(), anyString());
        verify(ledger, never()).refund(anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "101", "-1", "1.5", "\"80\"", "4294967296"})
    void invalidRubric_refundsWithoutSettling(String score) {
        String content = "{\"chuyenMon\":" + score
                + ",\"duAn\":80,\"tuDuy\":80,\"truyenDat\":80,\"mucKhop\":80}";
        when(provider.complete(any())).thenReturn(response(content, 10));
        assertThatThrownBy(() -> service.evaluate(new EvaluateFreeInterviewRequest("Developer", "JD", List.of())))
                .isInstanceOf(AiUpstreamException.class);
        verify(ledger, never()).settle(anyString(), anyLong(), anyLong(), any(), any());
        verify(ledger).refund(anyString());
    }

    @Test
    void validRubric_settlesNormally() {
        when(provider.complete(any())).thenReturn(response(
                "{\"chuyenMon\":0,\"duAn\":100,\"tuDuy\":80,\"truyenDat\":80,\"mucKhop\":80}", 30));
        service.evaluate(new EvaluateFreeInterviewRequest("Developer", "JD", List.of()));
        verify(ledger).settle(anyString(), eq(30L), eq(10L), any(), anyString());
        verify(ledger, never()).refund(anyString());
    }

    private GenerateQuestionRequest questionRequest() {
        return new GenerateQuestionRequest("Developer", "JD", "CV", List.of());
    }

    private AiResponse response(String content, int outputTokens) {
        return AiResponse.builder().content(content).finishReason("stop")
                .usage(AiUsage.builder().promptTokens(10).completionTokens(outputTokens)
                        .totalTokens(10 + outputTokens).build()).build();
    }
}

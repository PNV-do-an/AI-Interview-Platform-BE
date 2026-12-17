package com.aiinterview.platform.service.infra;

import com.aiinterview.platform.config.AIConfig;
import com.aiinterview.platform.service.ai.credit.model.AiResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Parse usage/finishReason từ payload provider giả — không gọi mạng.
 *
 * <p>Mỗi test chia 3 khối comment Arrange → Act → Assert.</p>
 */
class OpenAiClientUsageParseTest {

    private OpenAiClient client;

    @Test
    void malformedUsageFailsClosedWithoutCoercion() {
        for (String usage : java.util.List.of("{}", "{\"prompt_tokens\":1}",
                "{\"prompt_tokens\":-1,\"completion_tokens\":2}",
                "{\"prompt_tokens\":\"1\",\"completion_tokens\":2}",
                "{\"prompt_tokens\":1.5,\"completion_tokens\":2}",
                "{\"prompt_tokens\":2147483648,\"completion_tokens\":2}",
                "{\"prompt_tokens\":1,\"completion_tokens\":2,\"total_tokens\":-1}")) {
            assertThat(client.parseOpenAiResponse("{\"usage\":" + usage + "}", "model").getUsage()).isNull();
        }
        assertThat(client.parseGeminiResponse("{\"usageMetadata\":{\"promptTokenCount\":1}}", "model").getUsage()).isNull();
    }

    @Test
    void finishReasonsAreNormalizedAndRejectedByValidator() {
        var validator = new com.aiinterview.platform.service.ai.credit.AiResponseValidator(new ObjectMapper());
        for (String reason : java.util.List.of("MAX_TOKENS", "SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII")) {
            AiResponse response = client.parseGeminiResponse("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"{}\"}]},\"finishReason\":\"" + reason + "\"}]}", "model");
            assertThat(response.getFinishReason()).isEqualTo(reason.equals("MAX_TOKENS") ? "length" : "CONTENT_BLOCKED");
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> validator.requireJsonObject(response))
                    .isInstanceOf(com.aiinterview.platform.common.exception.AiInvalidOutputException.class);
        }
        assertThat(client.parseOpenAiResponse("{\"choices\":[{\"finish_reason\":\"content_filter\"}]}", "model")
                .getFinishReason()).isEqualTo("CONTENT_BLOCKED");
    }

    @Test
    void requestProviderOverridesGlobalProvider() {
        var rest = (org.springframework.web.client.RestTemplate) org.springframework.test.util.ReflectionTestUtils.getField(client, "restTemplate");
        var server = org.springframework.test.web.client.MockRestServiceServer.bindTo(rest).build();
        server.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo(
                        "https://api.openai.com/v1/models/test-model:generateContent"))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.header("x-goog-api-key", "test-key"))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess(
                        "{\"candidates\":[{\"finishReason\":\"STOP\"}]}", org.springframework.http.MediaType.APPLICATION_JSON));
        assertThat(client.complete(com.aiinterview.platform.service.ai.credit.model.AiCompletionRequest.builder()
                .provider("gemini").model("test-model").userPrompt("hello").build()).getProvider()).isEqualTo("gemini");
        server.verify();
    }

    @Test
    void geminiRequestPrefersDedicatedKeyOverSharedOpenAiKey() {
        AIConfig config = new AIConfig();
        config.setApiKey("legacy-key");
        config.setLiveApiKey("gemini-key");
        config.setBaseUrl("https://generativelanguage.googleapis.com/v1beta");
        var geminiClient = new OpenAiClient(config, new ObjectMapper());
        var rest = (org.springframework.web.client.RestTemplate) org.springframework.test.util.ReflectionTestUtils
                .getField(geminiClient, "restTemplate");
        var server = org.springframework.test.web.client.MockRestServiceServer.bindTo(rest).build();
        server.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo(
                        "https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-lite-latest:generateContent"))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.header("x-goog-api-key", "gemini-key"))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess(
                        "{\"candidates\":[{\"finishReason\":\"STOP\"}]}", org.springframework.http.MediaType.APPLICATION_JSON));

        geminiClient.complete(com.aiinterview.platform.service.ai.credit.model.AiCompletionRequest.builder()
                .provider("gemini").model("gemini-flash-lite-latest").userPrompt("hello").build());
        server.verify();
    }

    @BeforeEach
    void setUp() {
        AIConfig config = new AIConfig();
        config.setProvider("openai");
        config.setApiKey("test-key");
        config.setLiveApiKey("test-key");
        client = new OpenAiClient(config, new ObjectMapper());
    }

    @Test
    void geminiDeploymentRejectsOpenAiFeatureBeforeHttpRequest() {
        AIConfig config = new AIConfig();
        config.setProvider("gemini");
        config.setLiveApiKey("gemini-key");
        var geminiClient = new OpenAiClient(config, new ObjectMapper());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> geminiClient.complete(
                com.aiinterview.platform.service.ai.credit.model.AiCompletionRequest.builder()
                        .provider("openai").model("gpt-4o-mini").userPrompt("hello").build()))
                .hasMessageContaining("chưa được cấu hình cho Gemini");
    }

    @Test
    void parseOpenAiResponseKeepsContentUsageAndFinishReason() {
        // Arrange: payload OpenAI-compatible có đủ usage
        String payload = """
                {
                  "model": "gpt-4o-mini",
                  "choices": [
                    {"message": {"content": "{\\"ok\\":true}"}, "finish_reason": "stop"}
                  ],
                  "usage": {"prompt_tokens": 3000, "completion_tokens": 1000, "total_tokens": 4000}
                }
                """;

        // Act
        AiResponse response = client.parseOpenAiResponse(payload, "fallback-model");

        // Assert
        assertThat(response.getProvider()).isEqualTo("openai");
        assertThat(response.getModel()).isEqualTo("gpt-4o-mini");
        assertThat(response.getContent()).isEqualTo("{\"ok\":true}");
        assertThat(response.getFinishReason()).isEqualTo("stop");
        assertThat(response.getUsage()).isNotNull();
        assertThat(response.getUsage().getPromptTokens()).isEqualTo(3000);
        assertThat(response.getUsage().getCompletionTokens()).isEqualTo(1000);
        assertThat(response.getUsage().getTotalTokens()).isEqualTo(4000);
    }

    @Test
    void parseOpenAiResponseWithoutUsageReturnsNullUsageInsteadOfThrowing() {
        // Arrange: provider không trả khối usage
        String payload = """
                {"model":"gpt-4o-mini","choices":[{"message":{"content":"hello"},"finish_reason":"stop"}]}
                """;

        // Act
        AiResponse response = client.parseOpenAiResponse(payload, "fallback-model");

        // Assert: tầng trên sẽ fail-closed, transport không ném lỗi riêng
        assertThat(response.getContent()).isEqualTo("hello");
        assertThat(response.getUsage()).isNull();
    }

    @Test
    void parseGeminiResponseMapsUsageMetadata() {
        // Arrange
        String payload = """
                {
                  "modelVersion": "gemini-1.5-flash",
                  "candidates": [
                    {"content": {"parts": [{"text": "xin chào"}]}, "finishReason": "STOP"}
                  ],
                  "usageMetadata": {
                    "promptTokenCount": 120,
                    "candidatesTokenCount": 30,
                    "totalTokenCount": 150
                  }
                }
                """;

        // Act
        AiResponse response = client.parseGeminiResponse(payload, "fallback-model");

        // Assert
        assertThat(response.getProvider()).isEqualTo("gemini");
        assertThat(response.getModel()).isEqualTo("gemini-1.5-flash");
        assertThat(response.getContent()).isEqualTo("xin chào");
        assertThat(response.getFinishReason()).isEqualTo("stop");
        assertThat(response.getUsage()).isNotNull();
        assertThat(response.getUsage().getPromptTokens()).isEqualTo(120);
        assertThat(response.getUsage().getCompletionTokens()).isEqualTo(30);
        assertThat(response.getUsage().getTotalTokens()).isEqualTo(150);
    }

    @Test
    void parseGeminiBlockedContentMapsToContentBlockedFinishReason() {
        // Arrange: Gemini chặn nội dung, không có candidates
        String payload = """
                {
                  "promptFeedback": {"blockReason": "SAFETY"},
                  "usageMetadata": {"promptTokenCount": 10, "candidatesTokenCount": 0, "totalTokenCount": 10}
                }
                """;

        // Act
        AiResponse response = client.parseGeminiResponse(payload, "fallback-model");

        // Assert
        assertThat(response.getFinishReason()).isEqualTo("CONTENT_BLOCKED");
        assertThat(response.getContent()).isNull();
        assertThat(response.getUsage().getPromptTokens()).isEqualTo(10);
    }
}

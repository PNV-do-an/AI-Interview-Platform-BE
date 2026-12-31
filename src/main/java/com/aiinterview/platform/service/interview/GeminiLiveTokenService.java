package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.common.exception.AIServiceException;
import com.aiinterview.platform.config.AIConfig;
import com.aiinterview.platform.model.dto.response.LiveSessionTokenResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Cấp ephemeral token cho Gemini Live (client-to-server): API key chỉ nằm ở BE,
 * browser nhận token ngắn hạn (1 lần dùng, TTL cấu hình) để nối thẳng tới Live API.
 *
 * <p>Tham chiếu: ai.google.dev/gemini-api/docs/ephemeral-tokens và live-api/get-started-websocket.
 * Cấu hình (model, voice, system instruction, transcript) được khoá vào token để browser
 * không đổi được nội dung buổi phỏng vấn.</p>
 */
@Slf4j
@Service
public class GeminiLiveTokenService {

    static final String WS_PATH =
            "/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContentConstrained";
    /** Token chỉ dùng được 1 lần và phải mở phiên trong 1 phút (mặc định Google). */
    private static final long NEW_SESSION_WINDOW_SECONDS = 60;

    private final AIConfig aiConfig;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;

    public GeminiLiveTokenService(AIConfig aiConfig, ObjectMapper objectMapper) {
        this.aiConfig = aiConfig;
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(15_000);
        factory.setReadTimeout(30_000);
        this.restTemplate = new RestTemplate(factory);
    }

    public LiveSessionTokenResponse mint(String systemInstruction) {
        return mint(systemInstruction, aiConfig.getLiveMaxMinutes());
    }

    public LiveSessionTokenResponse mint(String systemInstruction, int maxMinutes) {
        int effectiveMaxMinutes = maxMinutes > 0 ? maxMinutes : aiConfig.getLiveMaxMinutes();
        String apiKey = resolveApiKey();
        String model = normalizeModel(aiConfig.getLiveModel());
        Map<String, Object> setup = buildSetup(model, systemInstruction);

        Instant now = Instant.now();
        long ttlMinutes = Math.max(aiConfig.getLiveTokenTtlMinutes(), effectiveMaxMinutes + 5L);
        Instant expiresAt = now.plus(ttlMinutes, ChronoUnit.MINUTES);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("uses", 1);
        body.put("expireTime", expiresAt.toString());
        body.put("newSessionExpireTime", now.plusSeconds(NEW_SESSION_WINDOW_SECONDS).toString());
        body.put("bidiGenerateContentSetup", setup);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("x-goog-api-key", apiKey);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(body, headers);
        String url = trimTrailingSlash(aiConfig.getLiveApiBaseUrl()) + "/v1beta/auth_tokens";

        try {
            ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.POST, entity, String.class);
            JsonNode node = objectMapper.readTree(response.getBody());
            String token = node.path("name").asText("");
            if (token.isBlank()) {
                throw new AIServiceException("Gemini không trả về ephemeral token");
            }
            return LiveSessionTokenResponse.builder()
                    .token(token)
                    .model(model)
                    .websocketUrl(websocketUrl())
                    .voiceName(aiConfig.getLiveVoice())
                    .language(InterviewContextService.LANGUAGE)
                    .maxMinutes(effectiveMaxMinutes)
                    .maxOffTopicStrikes(aiConfig.getLiveMaxOffTopicStrikes())
                    .expiresAt(expiresAt)
                    .setup(setup)
                    .build();
        } catch (RestClientException e) {
            log.warn("Mint Gemini Live token thất bại: {}", e.getMessage());
            throw new AIServiceException("Không kết nối được Gemini Live: " + e.getMessage(), e);
        } catch (AIServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new AIServiceException("Không đọc được phản hồi cấp token của Gemini", e);
        }
    }

    Map<String, Object> buildSetup(String model, String systemInstruction) {
        Map<String, Object> voiceConfig = Map.of(
                "voiceConfig", Map.of(
                        "prebuiltVoiceConfig", Map.of("voiceName", aiConfig.getLiveVoice())));
        Map<String, Object> generationConfig = new LinkedHashMap<>();
        generationConfig.put("responseModalities", List.of("AUDIO"));
        generationConfig.put("speechConfig", voiceConfig);
        if (aiConfig.getLiveMaxOutputTokens() > 0) {
            generationConfig.put("maxOutputTokens", aiConfig.getLiveMaxOutputTokens());
        }

        Map<String, Object> setup = new LinkedHashMap<>();
        setup.put("model", "models/" + model);
        setup.put("generationConfig", generationConfig);
        if (systemInstruction != null && !systemInstruction.isBlank()) {
            setup.put("systemInstruction", Map.of("parts", List.of(Map.of("text", systemInstruction))));
        }
        setup.put("inputAudioTranscription", Map.of());
        setup.put("outputAudioTranscription", Map.of());
        return setup;
    }

    /**
     * Key riêng cho Live API; chỉ fallback sang key chung khi provider text cũng là Gemini,
     * tránh gửi nhầm OpenAI key sang Google.
     */
    private String resolveApiKey() {
        String liveKey = aiConfig.getLiveApiKey();
        if (liveKey != null && !liveKey.isBlank()) {
            return liveKey.trim();
        }
        if ("gemini".equalsIgnoreCase(aiConfig.getProvider())
                && aiConfig.getApiKey() != null && !aiConfig.getApiKey().isBlank()) {
            return aiConfig.getApiKey().trim();
        }
        throw new AIServiceException(
                "Chưa cấu hình GEMINI_API_KEY cho phỏng vấn thoại AI Live");
    }

    private String websocketUrl() {
        String base = trimTrailingSlash(aiConfig.getLiveApiBaseUrl());
        String wsBase = base.startsWith("https://")
                ? "wss://" + base.substring("https://".length())
                : base.startsWith("http://")
                ? "ws://" + base.substring("http://".length())
                : base;
        return wsBase + WS_PATH;
    }

    private static String normalizeModel(String model) {
        if (model == null || model.isBlank()) {
            return "gemini-4-live";
        }
        String trimmed = model.trim();
        return trimmed.startsWith("models/") ? trimmed.substring("models/".length()) : trimmed;
    }

    private static String trimTrailingSlash(String url) {
        if (url == null || url.isBlank()) {
            return "https://generativelanguage.googleapis.com";
        }
        String trimmed = url.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}

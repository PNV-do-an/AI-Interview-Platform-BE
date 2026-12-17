package com.aiinterview.platform.service.infra;

import com.aiinterview.platform.common.exception.AIServiceException;
import com.aiinterview.platform.config.AIConfig;
import com.aiinterview.platform.service.ai.credit.AiResponseValidator;
import com.aiinterview.platform.service.ai.credit.model.AiCompletionRequest;
import com.aiinterview.platform.service.ai.credit.model.AiResponse;
import com.aiinterview.platform.service.ai.credit.model.AiUsage;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@Slf4j
public class OpenAiClient {

    private static final int MAX_ATTEMPTS = 2;

    private final AIConfig aiConfig;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;

    public OpenAiClient(AIConfig aiConfig, ObjectMapper objectMapper) {
        this.aiConfig = aiConfig;
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(15_000);
        factory.setReadTimeout(60_000);
        this.restTemplate = new RestTemplate(factory);
    }

    /**
     * Gọi provider đúng MỘT lần, không retry, trả về content + usage + finishReason.
     *
     * <p>Đây là transport duy nhất cho khung metering. Không có khối {@code usage}
     * thì {@code AiResponse.usage == null} (tầng trên fail-closed), không ném lỗi riêng.</p>
     */
    public AiResponse complete(AiCompletionRequest req) {
        if (req == null || req.getUserPrompt() == null) {
            throw new AIServiceException("Prompt rỗng, không thể gọi AI");
        }
        if (req.getAudioData() != null) {
            return completeAudio(req.getAudioData(), req.getAudioFilename());
        }
        String model = req.getModel() != null && !req.getModel().isBlank()
                ? req.getModel() : aiConfig.getModel();
        String provider = req.getProvider() == null ? aiConfig.getProvider() : req.getProvider();
        if (!"openai".equalsIgnoreCase(provider) && !"gemini".equalsIgnoreCase(provider)) {
            throw new AIServiceException("Unsupported AI provider: " + provider);
        }
        if ("gemini".equalsIgnoreCase(aiConfig.getProvider()) && !"gemini".equalsIgnoreCase(provider)) {
            throw new AIServiceException("Tính năng AI chưa được cấu hình cho Gemini: " + provider);
        }
        boolean gemini = "gemini".equalsIgnoreCase(provider);

        String apiKey = gemini ? aiConfig.getLiveApiKey() : aiConfig.getApiKey();
        if (apiKey == null || apiKey.isBlank()) {
            throw new AIServiceException(gemini
                    ? "Chưa cấu hình GEMINI_API_KEY cho Gemini"
                    : "Chưa cấu hình OPENAI_API_KEY");
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, Object>> entity;
        String url;
        if (gemini) {
            headers.set("x-goog-api-key", apiKey);
            entity = new HttpEntity<>(buildGeminiBody(req), headers);
            url = aiConfig.getBaseUrl() + "/models/" + model + ":generateContent";
        } else {
            headers.setBearerAuth(apiKey);
            entity = new HttpEntity<>(buildOpenAiBody(req, model), headers);
            url = aiConfig.getBaseUrl() + "/chat/completions";
        }

        try {
            ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.POST, entity, String.class);
            return gemini
                    ? parseGeminiResponse(response.getBody(), model)
                    : parseOpenAiResponse(response.getBody(), model);
        } catch (RestClientException e) {
            log.warn("ai.provider.failure provider={} model={} status={} errorType={} exceptionType={}",
                    provider, model,
                    e instanceof org.springframework.web.client.HttpStatusCodeException http
                            ? http.getStatusCode().value() : null,
                    e instanceof org.springframework.web.client.ResourceAccessException
                            ? "NETWORK_OR_TIMEOUT" : "UPSTREAM_ERROR",
                    e.getClass().getSimpleName());
            throw new AIServiceException(
                    (gemini ? "Lỗi khi gọi Gemini model=" : "Lỗi khi gọi OpenAI model=") + model + ": " + e.getMessage(), e);
        }
    }

    private AiResponse completeAudio(byte[] audioData, String filename) {
        String text = transcribeAudio(audioData, filename);
        return AiResponse.builder().content(text).provider(aiConfig.getProvider())
                .model(isGemini() ? aiConfig.getModel() : aiConfig.getWhisperModel())
                .usage(null).build();
    }

    private Map<String, Object> buildOpenAiBody(AiCompletionRequest req, String model) {
        List<Map<String, Object>> messages = new ArrayList<>();
        if (req.getSystemPrompt() != null && !req.getSystemPrompt().isBlank()) {
            Map<String, Object> system = new LinkedHashMap<>();
            system.put("role", "system");
            system.put("content", req.getSystemPrompt());
            messages.add(system);
        }
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("role", "user");
        user.put("content", req.getUserPrompt());
        messages.add(user);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", messages);
        body.put("max_tokens", req.getMaxOutputTokens() != null
                ? req.getMaxOutputTokens() : aiConfig.getMaxTokens());
        body.put("temperature", req.getTemperature() != null
                ? req.getTemperature() : aiConfig.getTemperature());
        if (req.getResponseFormat() != null) {
            body.put("response_format", Map.of("type", req.getResponseFormat()));
        }
        return body;
    }

    private Map<String, Object> buildGeminiBody(AiCompletionRequest req) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (req.getSystemPrompt() != null && !req.getSystemPrompt().isBlank()) {
            body.put("systemInstruction", Map.of("parts",
                    List.of(Map.of("text", req.getSystemPrompt()))));
        }
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("role", "user");
        content.put("parts", List.of(Map.of("text", req.getUserPrompt())));
        body.put("contents", List.of(content));

        Map<String, Object> generationConfig = new LinkedHashMap<>();
        if (req.getResponseFormat() != null) {
            generationConfig.put("responseMimeType", "application/json");
        }
        generationConfig.put("maxOutputTokens", req.getMaxOutputTokens() != null
                ? req.getMaxOutputTokens() : aiConfig.getMaxTokens());
        generationConfig.put("temperature", req.getTemperature() != null
                ? req.getTemperature() : aiConfig.getTemperature());
        body.put("generationConfig", generationConfig);
        return body;
    }

    /** Parse response OpenAI-compatible; package-private để unit test không cần mạng. */
    AiResponse parseOpenAiResponse(String responseBody, String fallbackModel) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode error = root.get("error");
            if (error != null) {
                throw new AIServiceException("OpenAI trả lỗi: " + error.path("message").asText());
            }
            JsonNode choice = root.path("choices").path(0);
            String content = choice.path("message").path("content").asText(null);
            return AiResponse.builder()
                    .content(content)
                    .usage(parseOpenAiUsage(root.get("usage")))
                    .finishReason(AiResponseValidator.normalizeFinishReason(choice.path("finish_reason").asText(null)))
                    .model(root.path("model").asText(fallbackModel))
                    .provider("openai")
                    .build();
        } catch (AIServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new AIServiceException("Không parse được response từ OpenAI", e);
        }
    }

    /** Parse response Gemini; package-private để unit test không cần mạng. */
    AiResponse parseGeminiResponse(String responseBody, String fallbackModel) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode error = root.get("error");
            if (error != null) {
                throw new AIServiceException("Gemini trả lỗi: " + error.path("message").asText());
            }
            AiUsage usage = parseGeminiUsage(root.get("usageMetadata"));
            String blockReason = root.path("promptFeedback").path("blockReason").asText(null);
            JsonNode candidates = root.path("candidates");
            if (!candidates.isArray() || candidates.isEmpty()) {
                return AiResponse.builder()
                        .content(null)
                        .usage(usage)
                        .finishReason(blockReason != null ? "CONTENT_BLOCKED" : null)
                        .model(root.path("modelVersion").asText(fallbackModel))
                        .provider("gemini")
                        .build();
            }
            JsonNode candidate = candidates.get(0);
            StringBuilder text = new StringBuilder();
            for (JsonNode part : candidate.path("content").path("parts")) {
                text.append(part.path("text").asText());
            }
            return AiResponse.builder()
                    .content(text.toString().trim())
                    .usage(usage)
                    .finishReason(blockReason != null
                            ? "CONTENT_BLOCKED"
                            : AiResponseValidator.normalizeFinishReason(candidate.path("finishReason").asText(null)))
                    .model(root.path("modelVersion").asText(fallbackModel))
                    .provider("gemini")
                    .build();
        } catch (AIServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new AIServiceException("Không parse được response từ Gemini", e);
        }
    }

    private AiUsage parseOpenAiUsage(JsonNode node) {
        return parseUsage(node, "prompt_tokens", "completion_tokens", "total_tokens");
    }

    private AiUsage parseGeminiUsage(JsonNode node) {
        return parseUsage(node, "promptTokenCount", "candidatesTokenCount", "totalTokenCount");
    }

    private AiUsage parseUsage(JsonNode node, String inputKey, String outputKey, String totalKey) {
        if (node == null || !node.isObject()) return null;
        Integer input = nonnegativeInt(node.get(inputKey));
        Integer output = nonnegativeInt(node.get(outputKey));
        if (input == null || output == null) return null;
        Integer total = nonnegativeInt(node.get(totalKey));
        if (node.has(totalKey) && total == null) return null;
        if (total == null) {
            long sum = (long) input + output;
            if (sum > Integer.MAX_VALUE) return null;
            total = (int) sum;
        }
        return AiUsage.builder().promptTokens(input).completionTokens(output).totalTokens(total).build();
    }

    private Integer nonnegativeInt(JsonNode node) {
        return node != null && node.isIntegralNumber() && node.canConvertToInt() && node.intValue() >= 0
                ? node.intValue() : null;
    }

    /**
     * @deprecated dùng {@link #complete(AiCompletionRequest)} để lấy usage và để khung
     * chung điều khiển retry.
     */
    @Deprecated(forRemoval = true)
    public String chat(String userPrompt) {
        return chat(userPrompt, aiConfig.getModel());
    }

    /**
     * @deprecated dùng {@link #complete(AiCompletionRequest)}.
     * TODO(milestone-cuoi): xoá sau khi 8 call site chuyển sang khung chung (AC-MIG-04).
     */
    @Deprecated(forRemoval = true)
    public String chat(String userPrompt, String model) {
        AiResponse response = complete(AiCompletionRequest.builder()
                .userPrompt(userPrompt)
                .model(model)
                .maxOutputTokens(aiConfig.getMaxTokens())
                .temperature(aiConfig.getTemperature())
                .responseFormat("json_object")
                .build());
        return requireContent(response);
    }

    private String requireContent(AiResponse response) {
        if (response.getFinishReason() != null && response.getFinishReason().startsWith("CONTENT_BLOCKED")) {
            throw new AIServiceException("Gemini chặn nội dung: " + response.getFinishReason());
        }
        if (response.getContent() == null || response.getContent().isBlank()) {
            throw new AIServiceException("Provider không trả về nội dung");
        }
        return response.getContent();
    }

    /**
     * @deprecated dùng {@link #complete(AiCompletionRequest)}.
     */
    @Deprecated(forRemoval = true)
    public String chatEval(String userPrompt) {
        return chat(userPrompt, aiConfig.getEvalModel());
    }

    /**
     * @deprecated dùng {@link #complete(AiCompletionRequest)}.
     * TODO(milestone-cuoi): xoá sau khi 8 call site đã chuyển.
     */
    @Deprecated(forRemoval = true)
    public JsonNode chatJson(String userPrompt) {
        return chatJson(userPrompt, aiConfig.getModel());
    }

    @Deprecated(forRemoval = true)
    public JsonNode chatJson(String userPrompt, String model) {
        String content = chat(userPrompt, model);
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                return objectMapper.readTree(stripCodeFences(content));
            } catch (JsonProcessingException e) {
                if (attempt < MAX_ATTEMPTS) {
                    log.warn("AI JSON response không hợp lệ (attempt {}). Retry...", attempt);
                    content = chat(userPrompt, model);
                } else {
                    log.error("AI JSON parsing thất bại sau {} lần thử. Raw content: {}", MAX_ATTEMPTS, content);
                    throw new AIServiceException("AI trả dữ liệu không hợp lệ", e);
                }
            }
        }
        throw new AIServiceException("AI trả dữ liệu không hợp lệ");
    }

    /**
     * @deprecated dùng {@link #complete(AiCompletionRequest)}.
     */
    @Deprecated(forRemoval = true)
    public JsonNode chatJsonEval(String userPrompt) {
        return chatJson(userPrompt, aiConfig.getEvalModel());
    }

    private void assertApiKeyConfigured() {
        String key = isGemini() ? aiConfig.getLiveApiKey() : aiConfig.getApiKey();
        if (key == null || key.isBlank()) {
            throw new AIServiceException(isGemini()
                    ? "GEMINI_API_KEY chưa được cấu hình"
                    : "OPENAI_API_KEY chưa được cấu hình");
        }
    }

    private boolean isGemini() {
        return "gemini".equalsIgnoreCase(aiConfig.getProvider());
    }

    private String extractGeminiText(String responseBody) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode error = root.get("error");
            if (error != null) {
                throw new AIServiceException("Gemini trả lỗi: " + error.path("message").asText());
            }
            JsonNode candidates = root.path("candidates");
            if (!candidates.isArray() || candidates.isEmpty()) {
                String blockReason = root.path("promptFeedback").path("blockReason").asText(null);
                if (blockReason != null) {
                    throw new AIServiceException("Gemini chặn nội dung: " + blockReason);
                }
                throw new AIServiceException("Gemini không trả về nội dung");
            }
            JsonNode parts = candidates.get(0).path("content").path("parts");
            StringBuilder text = new StringBuilder();
            for (JsonNode part : parts) {
                text.append(part.path("text").asText());
            }
            if (text.toString().isBlank()) {
                throw new AIServiceException("Gemini không trả về nội dung");
            }
            return text.toString().trim();
        } catch (AIServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new AIServiceException("Không parse được response từ Gemini", e);
        }
    }

    public String transcribeAudio(byte[] audioData, String filename) {
        assertApiKeyConfigured();
        if (isGemini()) {
            return geminiTranscribe(audioData, filename);
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.setBearerAuth(aiConfig.getApiKey());

        ByteArrayResource fileResource = new ByteArrayResource(audioData) {
            @Override
            public String getFilename() {
                return filename == null || filename.isBlank() ? "audio.webm" : filename;
            }
        };

        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("model", aiConfig.getWhisperModel());
        form.add("file", fileResource);
        form.add("response_format", "json");

        HttpEntity<MultiValueMap<String, Object>> entity = new HttpEntity<>(form, headers);
        try {
            ResponseEntity<String> response = restTemplate.exchange(
                    aiConfig.getBaseUrl() + "/audio/transcriptions",
                    HttpMethod.POST,
                    entity,
                    String.class);
            JsonNode root = objectMapper.readTree(response.getBody());
            JsonNode error = root.get("error");
            if (error != null) {
                throw new AIServiceException("OpenAI transcription lỗi: " + error.path("message").asText());
            }
            String text = root.path("text").asText();
            if (text == null || text.isBlank()) {
                throw new AIServiceException("Whisper không trả về nội dung transcription");
            }
            return text.trim();
        } catch (AIServiceException e) {
            throw e;
        } catch (RestClientException e) {
            throw new AIServiceException("Lỗi khi gọi OpenAI Whisper: " + e.getMessage(), e);
        } catch (Exception e) {
            throw new AIServiceException("Không parse được kết quả transcription từ OpenAI", e);
        }
    }

    private String geminiTranscribe(byte[] audioData, String filename) {
        Map<String, Object> inlineData = new LinkedHashMap<>();
        inlineData.put("mime_type", guessAudioMime(filename));
        inlineData.put("data", Base64.getEncoder().encodeToString(audioData));

        Map<String, Object> content = new LinkedHashMap<>();
        content.put("parts", List.of(
                Map.of("text", "Transcribe the audio provided in the inline_data below. "
                        + "Return ONLY the verbatim transcribed text. No JSON, no quotes, no extra words."),
                Map.of("inline_data", inlineData)));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("contents", List.of(content));

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("x-goog-api-key", aiConfig.getLiveApiKey());

        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(body, headers);
        try {
            return callGemini(aiConfig.getBaseUrl() + "/models/" + aiConfig.getModel() + ":generateContent", entity);
        } catch (AIServiceException e) {
            String msg = e.getMessage();
            if (msg != null && (msg.contains("400") || msg.contains("INVALID_ARGUMENT"))) {
                throw new AIServiceException(
                        "Gemini từ chối audio: " + guessAudioMime(filename)
                                + " (webm/ogg/mp4 không được hỗ trợ; chỉ nhận WAV/PCM). "
                                + "Với provider openai (whisper-1), ghi âm webm từ trình duyệt vẫn hoạt động bình thường.",
                        e);
            }
            throw e;
        }
    }

    private String callGemini(String url, HttpEntity<?> entity) {
        RestClientException lastError = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.POST, entity, String.class);
                return extractGeminiText(response.getBody());
            } catch (HttpServerErrorException.ServiceUnavailable e) {
                lastError = e;
                if (attempt == 3) {
                    throw new AIServiceException("Lỗi khi gọi Gemini: " + e.getMessage(), e);
                }
                log.warn("Gemini quá tải (attempt {}) — retry sau {}s", attempt, attempt * 2L);
                try {
                    Thread.sleep(attempt * 2000L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new AIServiceException("Retry Gemini bị gián đoạn", ie);
                }
            } catch (RestClientException e) {
                throw new AIServiceException("Lỗi khi gọi Gemini: " + e.getMessage(), e);
            }
        }
        throw new AIServiceException(
                "Lỗi khi gọi Gemini sau khi retry: " + (lastError != null ? lastError.getMessage() : "unknown"), lastError);
    }

    private String guessAudioMime(String filename) {
        if (filename == null || filename.isBlank()) {
            return "audio/pcm";
        }
        String lower = filename.toLowerCase();
        if (lower.endsWith(".wav")) return "audio/pcm";
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        if (lower.endsWith(".m4a")) return "audio/mp4";
        if (lower.endsWith(".aac")) return "audio/aac";
        if (lower.endsWith(".ogg")) return "audio/ogg";
        if (lower.endsWith(".opus")) return "audio/ogg";
        if (lower.endsWith(".flac")) return "audio/flac";
        if (lower.endsWith(".mp4")) return "audio/mp4";
        return "audio/webm";
    }

    private String stripCodeFences(String content) {
        if (content == null) {
            return "{}";
        }
        String text = content.trim();
        if (text.startsWith("```")) {
            int firstNewline = text.indexOf('\n');
            if (firstNewline >= 0) {
                text = text.substring(firstNewline + 1);
            }
            int lastFence = text.lastIndexOf("```");
            if (lastFence >= 0) {
                text = text.substring(0, lastFence);
            }
        }
        int firstBrace = text.indexOf('{');
        int lastBrace = text.lastIndexOf('}');
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            text = text.substring(firstBrace, lastBrace + 1);
        }
        return text.trim();
    }
}

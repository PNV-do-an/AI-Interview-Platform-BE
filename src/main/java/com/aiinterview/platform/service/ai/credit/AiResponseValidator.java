package com.aiinterview.platform.service.ai.credit;

import com.aiinterview.platform.common.exception.AiInvalidOutputException;
import com.aiinterview.platform.service.ai.credit.model.AiResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Bộ kiểm tra output dùng chung cho mọi {@link AiFeatureHandler}.
 *
 * <p>Mục tiêu là chuẩn hoá hai việc dễ làm sai ở từng handler: (1) chặn nội dung
 * rỗng/bị cắt, (2) bóc code fence và parse JSON. Thông điệp lỗi luôn cụ thể vì nó
 * được đưa nguyên văn vào prompt của lần thử sau (AC-METERING-06).</p>
 */
@Component
@RequiredArgsConstructor
public class AiResponseValidator {

    public static final String FINISH_STOP = "stop";
    public static final String FINISH_LENGTH = "length";
    /** Gemini trả {@code blockReason} và {@code OpenAiClient} map thành giá trị này. */
    public static final String FINISH_CONTENT_BLOCKED = "CONTENT_BLOCKED";

    private final ObjectMapper objectMapper;

    /** {@code true} nếu output bị cắt do chạm {@code max_output_tokens}. */
    public static boolean isTruncated(AiResponse response) {
        return response != null && FINISH_LENGTH.equals(normalizeFinishReason(response.getFinishReason()));
    }

    /** {@code true} nếu provider chặn nội dung (content filter) — không retry được. */
    public static boolean isContentBlocked(AiResponse response) {
        return response != null && FINISH_CONTENT_BLOCKED.equals(normalizeFinishReason(response.getFinishReason()));
    }

    public static String normalizeFinishReason(String reason) {
        if (reason == null) return null;
        return switch (reason.trim().toUpperCase(java.util.Locale.ROOT)) {
            case "STOP" -> FINISH_STOP;
            case "LENGTH", "MAX_TOKENS" -> FINISH_LENGTH;
            case "CONTENT_BLOCKED", "CONTENT_FILTER", "SAFETY", "RECITATION", "BLOCKLIST",
                    "PROHIBITED_CONTENT", "SPII", "IMAGE_SAFETY", "IMAGE_PROHIBITED_CONTENT" -> FINISH_CONTENT_BLOCKED;
            default -> reason.trim();
        };
    }

    /**
     * Trả về nội dung đã trim hoặc ném lỗi nếu rỗng.
     *
     * @throws AiInvalidOutputException khi provider trả nội dung rỗng
     */
    public String requireContent(AiResponse response) {
        if (isTruncated(response) || isContentBlocked(response)) {
            throw new AiInvalidOutputException("Provider output is truncated or blocked");
        }
        String content = response == null ? null : response.getContent();
        if (content == null || content.isBlank()) {
            throw new AiInvalidOutputException("Nội dung trả về rỗng");
        }
        return content.trim();
    }

    /**
     * Parse nội dung thành JSON object (cho phép bọc trong code fence ```json).
     *
     * @throws AiInvalidOutputException khi không phải JSON hoặc không phải object
     */
    public JsonNode requireJsonObject(AiResponse response) {
        String content = stripCodeFences(requireContent(response));
        JsonNode node;
        try {
            node = objectMapper.readTree(content);
        } catch (JsonProcessingException e) {
            throw new AiInvalidOutputException("JSON không hợp lệ: " + rootMessage(e));
        }
        if (node == null || !node.isObject()) {
            throw new AiInvalidOutputException("JSON không hợp lệ: cần một object ở cấp gốc");
        }
        return node;
    }

    private static String stripCodeFences(String content) {
        String trimmed = content.trim();
        if (!trimmed.startsWith("```")) {
            return trimmed;
        }
        int firstNewline = trimmed.indexOf('\n');
        if (firstNewline < 0) {
            return trimmed;
        }
        String body = trimmed.substring(firstNewline + 1);
        int closing = body.lastIndexOf("```");
        return closing >= 0 ? body.substring(0, closing).trim() : body.trim();
    }

    private static String rootMessage(Exception e) {
        String message = e.getMessage();
        if (message == null) {
            return "không đọc được nội dung";
        }
        int lineBreak = message.indexOf('\n');
        return lineBreak >= 0 ? message.substring(0, lineBreak) : message;
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }
}

package com.aiinterview.platform.service.ai.credit;

import com.aiinterview.platform.common.exception.AiInvalidOutputException;
import com.aiinterview.platform.service.ai.credit.model.AiCompletionRequest;
import com.aiinterview.platform.service.ai.credit.model.AiResponse;

/**
 * Nghiệp vụ riêng của một chức năng AI; đây là hợp đồng để thêm feature mới mà
 * <b>không sửa khung chung</b> (US-03).
 *
 * <p>Khung {@link AiExecutionTemplate} chịu trách nhiệm: đọc cấu hình server,
 * rate limit, reserve/settle/refund, gọi provider, log usage và nối phản hồi lỗi
 * của lần thử trước vào prompt. Handler chỉ lo dựng dữ liệu thô và kiểm tra output.</p>
 *
 * @param <T> kiểu kết quả trả về cho caller
 */
public interface AiFeatureHandler<T> {

    /** Mã feature, phải khớp {@code ai_feature_config.feature_code}. */
    String featureCode();

    /**
     * Dựng request chứa <b>dữ liệu thô</b> của người dùng.
     *
     * <p>Khung sẽ ghi đè {@code systemPrompt}/{@code model}/{@code maxOutputTokens}/
     * {@code temperature} bằng cấu hình server (client không ghi đè được — INV-8) và
     * tự nối khối {@code Lần trước output không hợp lệ: ...} vào {@code userPrompt}
     * khi {@code retryFeedback != null}. Vì vậy handler <b>không</b> nên nối lại
     * phản hồi lỗi vào {@code userPrompt}.</p>
     *
     * @param input         dữ liệu thô do service nghiệp vụ truyền vào
     * @param retryFeedback lỗi cụ thể của lần thử trước; {@code null} ở lần thử 1
     */
    AiCompletionRequest buildRequest(Object input, String retryFeedback);

    /**
     * Điểm kiểm tra output <b>duy nhất</b> của feature.
     *
     * <p>Phải ném {@link AiInvalidOutputException} với thông điệp cụ thể khi nội dung
     * rỗng, sai schema, thiếu trường hoặc bị cắt, để khung dùng chính thông điệp đó
     * làm phản hồi cho lần thử sau (AC-METERING-06).</p>
     */
    T parse(AiResponse response);
}

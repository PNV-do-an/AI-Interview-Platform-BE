package com.aiinterview.platform.service.ai.credit.handler;

import com.aiinterview.platform.model.dto.response.CvParseResponse;
import com.aiinterview.platform.service.ai.credit.AiFeatureHandler;
import com.aiinterview.platform.service.ai.credit.AiResponseValidator;
import com.aiinterview.platform.service.ai.credit.model.AiCompletionRequest;
import com.aiinterview.platform.service.ai.credit.model.AiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Feature {@code SCAN_CV_TEXT}: phân tích CV do người dùng dán vào.
 *
 * <p>System = luật/schema (không chứa dữ liệu), user = CV thô. Phản hồi retry do
 * {@code AiExecutionTemplate} nối vào user message, handler không gửi lại CV lần nữa.</p>
 */
@Component
@RequiredArgsConstructor
public class ScanCvTextHandler implements AiFeatureHandler<CvParseResponse> {

    public static final String FEATURE_CODE = "SCAN_CV_TEXT";

    private final AiResponseValidator validator;

    @Override
    public String featureCode() {
        return FEATURE_CODE;
    }

    @Override
    public AiCompletionRequest buildRequest(Object input, String retryFeedback) {
        // Feedback được khung nối vào user prompt; handler chỉ dựng dữ liệu thô.
        return CvScanHandlerSupport.request(input);
    }

    @Override
    public CvParseResponse parse(AiResponse response) {
        return CvScanHandlerSupport.parse(validator, response);
    }
}

package com.aiinterview.platform.service.ai.credit.handler;

import com.aiinterview.platform.model.dto.response.CvParseResponse;
import com.aiinterview.platform.service.ai.credit.AiFeatureHandler;
import com.aiinterview.platform.service.ai.credit.AiResponseValidator;
import com.aiinterview.platform.service.ai.credit.model.AiCompletionRequest;
import com.aiinterview.platform.service.ai.credit.model.AiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Feature {@code SCAN_CV_UPLOAD}: phân tích CV từ file người dùng tải lên.
 *
 * <p>Cùng luật/schema với {@link ScanCvTextHandler}; khác nhau ở endpoint và cách lấy
 * dữ liệu thô (file đã được service đọc thành text trước khi gọi khung).</p>
 */
@Component
@RequiredArgsConstructor
public class ScanCvUploadHandler implements AiFeatureHandler<CvParseResponse> {

    public static final String FEATURE_CODE = "SCAN_CV_UPLOAD";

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

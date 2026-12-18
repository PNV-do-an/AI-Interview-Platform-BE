package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.model.dto.request.InterviewEvaluationRequest;
import com.aiinterview.platform.model.dto.request.StartInterviewRequest;
import com.aiinterview.platform.model.dto.request.SubmitAnswerRequest;
import com.aiinterview.platform.model.dto.response.InterviewAnswerResponse;
import com.aiinterview.platform.model.dto.response.InterviewCompetencyScoresResponse;
import com.aiinterview.platform.model.dto.response.InterviewReportResponse;
import com.aiinterview.platform.model.dto.response.InterviewResultResponse;
import com.aiinterview.platform.model.dto.response.InterviewRuntimeConfigResponse;
import com.aiinterview.platform.model.dto.response.InterviewSessionResponse;
import com.aiinterview.platform.model.dto.response.LiveSessionTokenResponse;
import com.aiinterview.platform.model.entity.User;
import org.springframework.data.domain.Page;

public interface MockInterviewService {

    InterviewSessionResponse start(User candidate, StartInterviewRequest request);

    /**
     * Tham số AI Interview admin đang áp; FE đọc trước khi mở phiên.
     * Số câu mặc định đã được kẹp theo trần gói của chính ứng viên.
     */
    InterviewRuntimeConfigResponse getRuntimeConfig(User candidate);

    InterviewAnswerResponse submitAnswer(User candidate, Long sessionId, SubmitAnswerRequest request);

    /**
     * Cấp ephemeral token Gemini Live cho phiên AI_LIVE đang mở của chính ứng viên.
     * Token ngắn hạn thay cho API key; cấu hình buổi phỏng vấn do BE khoá vào token.
     */
    LiveSessionTokenResponse mintLiveToken(User candidate, Long sessionId);

    /** Kết thúc phiên; phiên AVATAR tự tạo báo cáo rubric từ transcript, không cần ứng viên nộp. */
    InterviewResultResponse finish(User candidate, Long sessionId);

    /**
     * Nộp rubric 5 chiều do AI service chấm cho phiên AVATAR đã COMPLETED.
     * Có thể thay báo cáo tự động đúng một lần; sau đó báo cáo là snapshot cố định.
     */
    InterviewReportResponse submitEvaluation(User candidate, Long sessionId, InterviewEvaluationRequest request);

    /** Báo cáo avatar — chỉ chính chủ phiên đọc được (Phạm vi 6 spec 012). */
    InterviewReportResponse getReport(User candidate, Long sessionId);

    InterviewResultResponse getResult(User candidate, Long sessionId);

    Page<InterviewSessionResponse> getMySessions(User candidate, int page, int size);

    InterviewCompetencyScoresResponse getMyCompetencyScores(User candidate);

    /** Xóa hẳn một phiên luyện của chính ứng viên kèm câu trả lời và báo cáo của nó. */
    void deleteSession(User candidate, Long sessionId);
}

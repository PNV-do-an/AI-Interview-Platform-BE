package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.common.AiCreditHeaders;
import com.aiinterview.platform.common.exception.AiInvalidOutputException;
import com.aiinterview.platform.model.entity.InterviewAnswer;
import com.aiinterview.platform.service.ai.credit.AiExecutionTemplate;
import com.aiinterview.platform.service.ai.credit.DelegatingAiFeatureHandler;
import com.aiinterview.platform.service.ai.credit.model.AiCompletionRequest;
import com.aiinterview.platform.service.ai.credit.model.AiResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sinh báo cáo AI cuối buổi phỏng vấn thoại (bước 7 của quy trình): chấm 5 chiều rubric,
 * điểm mạnh/điểm cần cải thiện và nhận xét từng lượt từ chính transcript.
 *
 * <p>Dùng feature {@code AI_INTERVIEW_EVALUATE} của khung metering hiện có (provider/model
 * do admin cấu hình trong DB). Lỗi AI/thiếu key/thiếu credit đều ném ra cho caller fallback
 * sang rubric tất định, không làm hỏng thao tác kết thúc phiên.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiLiveReportService {

    public static final String RUBRIC_VERSION = "v1-ai-live-2026-12";
    public static final String OFF_TOPIC_RUBRIC_VERSION = "v1-ai-live-off-topic-2026-12";
    private static final String FEATURE_CODE = "AI_INTERVIEW_EVALUATE";
    private static final List<String> DIMENSIONS =
            List.of("chuyenMon", "duAn", "tuDuy", "truyenDat", "mucKhop");
    private static final int MAX_TRANSCRIPT_TURNS = 30;
    private static final int MAX_ANSWER_CHARS = 1200;

    private final AiExecutionTemplate aiExecutionTemplate;
    private final ObjectMapper objectMapper;

    public Evaluation evaluate(InterviewContext context, String jobTitle, List<InterviewAnswer> answers) {
        return evaluate(context, jobTitle, answers, 0);
    }

    public Evaluation evaluate(InterviewContext context, String jobTitle, List<InterviewAnswer> answers,
                               int offTopicCount) {
        String prompt = buildPrompt(context, jobTitle, answers, Math.max(0, offTopicCount));
        var result = aiExecutionTemplate.execute(FEATURE_CODE, prompt,
                AiCreditHeaders.currentRequestId(), AiCreditHeaders.currentIdempotencyKey(),
                new DelegatingAiFeatureHandler<Evaluation>(FEATURE_CODE,
                        (ignored, retry) -> AiCompletionRequest.builder()
                                .userPrompt(prompt + (retry == null
                                        ? "" : "\n\nLần trước output không hợp lệ: " + retry))
                                .responseFormat("json_object")
                                .build(),
                        this::parse));
        return result.getValue();
    }

    private Evaluation parse(AiResponse response) {
        JsonNode node = readTree(response);
        int[] dims = new int[DIMENSIONS.size()];
        for (int i = 0; i < DIMENSIONS.size(); i++) {
            JsonNode score = node.path(DIMENSIONS.get(i));
            if (!score.isIntegralNumber() || score.intValue() < 0 || score.intValue() > 100) {
                throw new AiInvalidOutputException(
                        DIMENSIONS.get(i) + " phải là số nguyên 0..100");
            }
            dims[i] = score.intValue();
        }
        Map<Integer, AnswerFeedback> evaluations = new LinkedHashMap<>();
        JsonNode answerNodes = node.path("answers");
        if (answerNodes.isArray()) {
            for (JsonNode item : answerNodes) {
                JsonNode index = item.path("index");
                if (!index.isIntegralNumber()) {
                    continue;
                }
                int score = item.path("score").isIntegralNumber()
                        ? clamp(item.path("score").intValue()) : 0;
                String feedback = item.path("feedback").asText("").trim();
                if (feedback.length() > 2000) {
                    feedback = feedback.substring(0, 2000);
                }
                evaluations.put(index.intValue(), new AnswerFeedback(score, feedback));
            }
        }
        return new Evaluation(dims[0], dims[1], dims[2], dims[3], dims[4],
                node.path("strengths").asText("").trim(),
                node.path("improvements").asText("").trim(),
                evaluations);
    }

    private JsonNode readTree(AiResponse response) {
        try {
            JsonNode node = objectMapper.readTree(response.getContent());
            if (node == null || !node.isObject()) {
                throw new AiInvalidOutputException("AI report phải là JSON object");
            }
            return node;
        } catch (AiInvalidOutputException e) {
            throw e;
        } catch (Exception e) {
            throw new AiInvalidOutputException("AI report không phải JSON hợp lệ");
        }
    }

    String buildPrompt(InterviewContext context, String jobTitle, List<InterviewAnswer> answers,
                       int offTopicCount) {
        StringBuilder transcript = new StringBuilder();
        int turns = 0;
        for (InterviewAnswer answer : answers) {
            if (answer.getAnswerText() == null || answer.getAnswerText().isBlank()) {
                continue;
            }
            if (turns >= MAX_TRANSCRIPT_TURNS) {
                break;
            }
            transcript.append("Q").append(answer.getQuestionIndex() + 1).append(": ")
                    .append(safe(answer.getQuestion())).append('\n');
            transcript.append("A").append(answer.getQuestionIndex() + 1).append(": ")
                    .append(truncate(answer.getAnswerText().trim(), MAX_ANSWER_CHARS)).append("\n\n");
            turns++;
        }
        String offTopicSection = offTopicCount > 0
                ? ("\nLưu ý về tác phong phỏng vấn:\n"
                  + "- Ứng viên có %d lượt nói/hỏi lệch khỏi phạm vi phỏng vấn (đã bị lọc khỏi transcript).\n"
                  + "- Hãy phản ánh sự thiếu tập trung này vào điểm truyền đạt (truyenDat), mức khớp (mucKhop) và nêu rõ trong mục improvements.\n")
                        .formatted(offTopicCount)
                : "";
        return """
                Bạn là chuyên gia tuyển dụng đang chấm một buổi phỏng vấn thoại tiếng Việt.
                Vị trí: %s
                Bối cảnh buổi phỏng vấn:
                - Hồ sơ ứng viên: %s
                - Kỹ năng CV: %s
                - Kinh nghiệm CV: %s
                - Yêu cầu công việc: %s
                - Chủ đề đã đào sâu: %s
                %s
                Transcript (Q = người phỏng vấn, A = ứng viên):
                %s

                Chấm buổi phỏng vấn và trả về ĐÚNG một JSON object:
                {
                  "chuyenMon": 0..100,
                  "duAn": 0..100,
                  "tuDuy": 0..100,
                  "truyenDat": 0..100,
                  "mucKhop": 0..100,
                  "strengths": "2-4 gạch đầu dòng điểm mạnh, tiếng Việt",
                  "improvements": "2-4 gạch đầu dòng cần cải thiện, tiếng Việt",
                  "answers": [
                    {"index": 0, "score": 0..100, "feedback": "1-3 câu nhận xét dựa trên chính câu trả lời"}
                  ]
                }
                Quy tắc:
                - Điểm là số nguyên 0..100; chuyên môn = độ chính xác kỹ thuật, dự án = dẫn chứng thực tế,
                  tư duy = lập luận/giải quyết vấn đề, truyền đạt = mạch lạc, mức khớp = phù hợp JD.
                - Mỗi "index" là questionIndex của lượt trong transcript; chỉ nhận xét lượt có câu trả lời.
                - Không markdown, không field ngoài schema, không bịa nội dung ứng viên chưa nói.
                """.formatted(
                safe(jobTitle),
                safe(context.candidateSummary()),
                join(context.skills()),
                join(context.experienceHighlights()),
                join(context.jobRequirements()),
                join(context.focusTopics()),
                offTopicSection,
                transcript.isEmpty() ? "(chưa có lượt trả lời)" : transcript.toString());
    }

    private static String join(List<String> items) {
        return items == null || items.isEmpty() ? "(chưa có)" : String.join("; ", items);
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max - 1) + "…";
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(100, value));
    }

    public record AnswerFeedback(int score, String feedback) {
    }

    public record Evaluation(int chuyenMon, int duAn, int tuDuy, int truyenDat, int mucKhop,
                             String strengths, String improvements,
                             Map<Integer, AnswerFeedback> answers) {

        public int overallScore() {
            return (int) Math.round(
                    (chuyenMon + duAn + tuDuy + truyenDat + mucKhop) / 5.0);
        }
    }
}

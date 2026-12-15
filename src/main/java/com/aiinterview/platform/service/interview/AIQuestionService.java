package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.model.dto.AiProgramSummary;
import com.aiinterview.platform.model.dto.ProgramAnswerSample;
import com.aiinterview.platform.model.dto.SetGeneration;
import com.aiinterview.platform.model.dto.SetGenerationContext;
import com.aiinterview.platform.model.dto.response.AnswerEvaluationResponse;
import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionType;
import com.aiinterview.platform.model.enums.QuestionArchetype;

import java.util.List;
import java.util.Map;

public interface AIQuestionService {

    List<Question> generateQuestions(String position, String skill,
                                     Map<DifficultyLevel, Integer> distribution,
                                     QuestionType type, int count);

    /**
     * Sinh một bộ câu hỏi theo prompt contract 5 khối (spec 2026-11-24 §6): theme + concept ở root,
     * mỗi câu kèm archetype. Kết quả là dữ liệu thô — chưa dựng entity, chưa persist.
     */
    SetGeneration generateSet(SetGenerationContext ctx);

    AnswerEvaluationResponse evaluateAnswer(String questionText, String expectedAnswer,
                                            String questionExplanation, String userAnswer);

    /**
     * Nhận xét tổng cho một program theo dữ liệu đã trả lời (spec 2026-11-24 §13.5).
     * Chỉ nhận mẫu câu có thật trong {@code study_answer} — không gửi nội dung user chưa học.
     */
    /** Uses a captured immutable rubric revision. MCQ callers must keep deterministic grading. */
    QuestionArchetype classifyArchetype(String questionText);

    AnswerEvaluationResponse evaluateAnswer(QuestionArchetype archetype, String questionText,
            String expectedAnswer, String questionExplanation, String userAnswer);

    AiProgramSummary evaluateProgramProgress(List<ProgramAnswerSample> samples);

    String buildCacheKey(String position, String skill, DifficultyLevel difficulty, String questionText);
}
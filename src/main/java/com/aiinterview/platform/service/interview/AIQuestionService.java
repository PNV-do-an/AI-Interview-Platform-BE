package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.model.dto.SetGeneration;
import com.aiinterview.platform.model.dto.SetGenerationContext;
import com.aiinterview.platform.model.dto.response.AnswerEvaluationResponse;
import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionType;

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

    String buildCacheKey(String position, String skill, DifficultyLevel difficulty, String questionText);
}
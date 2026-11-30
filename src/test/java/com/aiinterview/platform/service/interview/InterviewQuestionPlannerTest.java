package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.InterviewStyle;
import com.aiinterview.platform.model.enums.QuestionArchetype;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Kế hoạch câu hỏi phỏng vấn (spec 2026-11-24 §12.3): chia câu cho skill, quota archetype theo
 * phong cách, cắt câu lấy được về quota.
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>.</p>
 */
class InterviewQuestionPlannerTest {

    private final InterviewQuestionPlanner planner = new InterviewQuestionPlanner();

    @Test
    void capsTheNumberOfSkillsOfOneSession() {
        // Arrange + Act + Assert: mỗi skill gánh tối đa 5 câu, trần 4 skill
        assertThat(planner.skillCount(3)).isEqualTo(1);
        assertThat(planner.skillCount(5)).isEqualTo(1);
        assertThat(planner.skillCount(6)).isEqualTo(2);
        assertThat(planner.skillCount(10)).isEqualTo(2);
        assertThat(planner.skillCount(11)).isEqualTo(3);
        assertThat(planner.skillCount(25)).isEqualTo(InterviewQuestionPlanner.MAX_SKILLS);
    }

    @Test
    void sharesQuestionsAcrossSkillsWithTheRemainderFirst() {
        // Arrange + Act: cùng một JD phải ra cùng quota, phần dư dồn về skill đầu
        List<Integer> twoSkills = planner.skillQuotas(6, 2);
        List<Integer> threeSkills = planner.skillQuotas(10, 3);

        // Assert
        assertThat(twoSkills).containsExactly(3, 3);
        assertThat(threeSkills).containsExactly(4, 3, 3);
        assertThat(threeSkills).hasSize(3);
        assertThat(threeSkills.stream().mapToInt(Integer::intValue).sum()).isEqualTo(10);
    }

    @Test
    void splitsArchetypeQuotaByStyleAndKeepsTheTotal() {
        // Arrange + Act + Assert: quota luôn cộng đúng tổng số câu, cho mọi style và mọi cỡ buổi
        for (InterviewStyle style : InterviewStyle.values()) {
            for (int total = 3; total <= 10; total++) {
                Map<QuestionArchetype, Integer> quota = planner.archetypeQuota(total, style);
                assertThat(quota.values().stream().mapToInt(Integer::intValue).sum())
                        .as("style %s với %d câu", style, total)
                        .isEqualTo(total);
            }
        }
    }

    @Test
    void leansTechnicalStyleTowardDefinitions() {
        // Arrange + Act: 10 câu thiên lý thuyết
        Map<QuestionArchetype, Integer> quota = planner.archetypeQuota(10, InterviewStyle.TECHNICAL);

        // Assert: định nghĩa/so sánh chiếm đa số, không có câu tình huống mở
        assertThat(quota.get(QuestionArchetype.DEFINITION)).isEqualTo(4);
        assertThat(quota.get(QuestionArchetype.COMPARISON)).isEqualTo(3);
        assertThat(quota.getOrDefault(QuestionArchetype.SCENARIO, 0)).isZero();
    }

    @Test
    void trimsToQuotaAndFillsTheGapFromOtherArchetypes() {
        // Arrange: quota muốn 3 định nghĩa + 1 debug nhưng chỉ có 1 định nghĩa
        Map<QuestionArchetype, Integer> quota = new EnumMap<>(QuestionArchetype.class);
        quota.put(QuestionArchetype.DEFINITION, 3);
        quota.put(QuestionArchetype.DEBUGGING, 1);
        List<Question> candidates = new ArrayList<>();
        candidates.add(question(1L, QuestionArchetype.DEFINITION));
        candidates.add(question(2L, QuestionArchetype.DEBUGGING));
        candidates.add(question(3L, QuestionArchetype.DEBUGGING));
        candidates.add(question(4L, QuestionArchetype.DEBUGGING));

        // Act
        List<Question> picked = planner.trim(candidates, quota);

        // Assert: vẫn đủ 4 câu, phần thiếu định nghĩa bù bằng debug còn dư
        assertThat(picked).extracting(Question::getId).containsExactly(1L, 2L, 3L, 4L);
        assertThat(picked).extracting(Question::getArchetype)
                .containsExactly(QuestionArchetype.DEFINITION, QuestionArchetype.DEBUGGING,
                        QuestionArchetype.DEBUGGING, QuestionArchetype.DEBUGGING);
    }

    @Test
    void keepsQuestionsWithoutArchetypeAndTreatsThemAsDefinitions() {
        // Arrange: câu cũ chưa gắn archetype vẫn phải dùng được
        Map<QuestionArchetype, Integer> quota = new EnumMap<>(QuestionArchetype.class);
        quota.put(QuestionArchetype.DEFINITION, 1);
        List<Question> candidates = List.of(question(9L, null));

        // Act
        List<Question> picked = planner.trim(candidates, quota);

        // Assert
        assertThat(picked).extracting(Question::getId).containsExactly(9L);
    }

    @Test
    void derivesDifficultyFromExperienceText() {
        // Arrange + Act + Assert
        assertThat(planner.difficultyOf("Fresher", "Backend Developer")).isEqualTo(DifficultyLevel.BEGINNER);
        assertThat(planner.difficultyOf("Senior", "Backend Developer")).isEqualTo(DifficultyLevel.ADVANCED);
        assertThat(planner.difficultyOf(null, "Middle Backend Engineer")).isEqualTo(DifficultyLevel.INTERMEDIATE);
        assertThat(planner.difficultyOf(null, null)).isEqualTo(DifficultyLevel.INTERMEDIATE);
    }

    private static Question question(Long id, QuestionArchetype archetype) {
        Question question = Question.builder()
                .questionText("question " + id)
                .archetype(archetype)
                .build();
        question.setId(id);
        return question;
    }
}

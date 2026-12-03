package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.InterviewStyle;
import com.aiinterview.platform.model.enums.QuestionArchetype;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Lập kế hoạch câu hỏi cho một buổi phỏng vấn (spec 2026-11-24 §12.3): chia số câu cho
 * từng skill theo JD, chọn quota archetype theo phong cách, và cắt câu lấy được về đúng quota.
 *
 * <p>Thuần tính toán, không đọc DB: nhờ vậy test được offline và bank chỉ lo phần
 * "query theo cell + sinh bộ khi thiếu".</p>
 */
@Component
public class InterviewQuestionPlanner {

    /** Trần số skill của một buổi — nhiều hơn thì mỗi skill chỉ còn 1–2 câu, loãng buổi phỏng vấn. */
    public static final int MAX_SKILLS = 4;

    /**
     * Số câu tối đa một skill nên gánh. Vượt ngưỡng này thì chia sang skill kế tiếp của JD, nhờ vậy
     * buổi 6–10 câu trải được 2–4 skill thay vì dồn hết vào skill đầu tiên.
     */
    private static final int QUESTIONS_PER_SKILL = 5;

    /** Số skill cần cho {@code totalQuestions} câu, clamp 1..{@link #MAX_SKILLS}. */
    public int skillCount(int totalQuestions) {
        int needed = (int) Math.ceil(Math.max(0, totalQuestions) / (double) QUESTIONS_PER_SKILL);
        return Math.max(1, Math.min(MAX_SKILLS, needed));
    }

    /**
     * Chia {@code totalQuestions} cho {@code skillCount} skill: phần dư dồn về các skill đầu
     * (thứ tự khai báo trong JD), nhờ vậy cùng một JD luôn ra cùng một quota.
     */
    public List<Integer> skillQuotas(int totalQuestions, int skillCount) {
        int count = Math.max(1, skillCount);
        int total = Math.max(0, totalQuestions);
        int base = total / count;
        int remainder = total % count;
        List<Integer> quotas = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            quotas.add(base + (i < remainder ? 1 : 0));
        }
        return quotas;
    }

    /** Quota archetype của buổi: phân phối {@code totalQuestions} theo trọng số của style. */
    public Map<QuestionArchetype, Integer> archetypeQuota(int totalQuestions, InterviewStyle style) {
        InterviewStyle effective = style == null ? InterviewStyle.BALANCED : style;
        Map<QuestionArchetype, Integer> weights = effective.archetypeWeights();
        int weightSum = weights.values().stream().mapToInt(Integer::intValue).sum();
        Map<QuestionArchetype, Integer> quota = new EnumMap<>(QuestionArchetype.class);
        if (weightSum == 0 || totalQuestions <= 0) {
            return quota;
        }
        // Phần nguyên trước, phần dư chia cho archetype có phần lẻ lớn nhất (largest remainder).
        Map<QuestionArchetype, Double> fractions = new EnumMap<>(QuestionArchetype.class);
        int allocated = 0;
        for (Map.Entry<QuestionArchetype, Integer> entry : weights.entrySet()) {
            double exact = totalQuestions * (double) entry.getValue() / weightSum;
            int floor = (int) Math.floor(exact);
            quota.put(entry.getKey(), floor);
            fractions.put(entry.getKey(), exact - floor);
            allocated += floor;
        }
        int left = totalQuestions - allocated;
        while (left > 0) {
            QuestionArchetype next = fractions.entrySet().stream()
                    .filter(entry -> entry.getValue() > 0)
                    .max(Map.Entry.<QuestionArchetype, Double>comparingByValue()
                            .thenComparing(entry -> -entry.getKey().ordinal()))
                    .map(Map.Entry::getKey)
                    .orElse(null);
            if (next == null) {
                break;
            }
            quota.merge(next, 1, Integer::sum);
            fractions.put(next, 0.0);
            left--;
        }
        return quota;
    }

    /**
     * Cắt danh sách câu lấy được về đúng quota archetype.
     *
     * <p>Lượt 1 lấy theo quota của từng archetype; lượt 2 bù phần thiếu (archetype không đủ câu)
     * bằng câu còn lại để buổi phỏng vấn vẫn đủ số câu — thiếu hẳn thì trả ít hơn quota, không lỗi.</p>
     */
    public List<Question> trim(List<Question> candidates, Map<QuestionArchetype, Integer> quota) {
        Map<QuestionArchetype, List<Question>> byArchetype = new EnumMap<>(QuestionArchetype.class);
        for (Question question : candidates == null ? List.<Question>of() : candidates) {
            byArchetype.computeIfAbsent(archetypeOf(question), key -> new ArrayList<>()).add(question);
        }
        int target = quota == null ? 0 : quota.values().stream().mapToInt(Integer::intValue).sum();
        Set<Question> used = Collections.newSetFromMap(new IdentityHashMap<>());
        List<Question> picked = new ArrayList<>();
        for (QuestionArchetype archetype : QuestionArchetype.values()) {
            int limit = quota == null ? 0 : quota.getOrDefault(archetype, 0);
            for (Question question : byArchetype.getOrDefault(archetype, List.of())) {
                if (limit == 0) {
                    break;
                }
                if (used.add(question)) {
                    picked.add(question);
                    limit--;
                }
            }
        }
        if (picked.size() < target) {
            for (QuestionArchetype archetype : QuestionArchetype.values()) {
                for (Question question : byArchetype.getOrDefault(archetype, List.of())) {
                    if (picked.size() >= target) {
                        return picked;
                    }
                    if (used.add(question)) {
                        picked.add(question);
                    }
                }
            }
        }
        return picked;
    }

    /**
     * Độ khó của buổi lấy từ cấp bậc khai trong JD (rơi về tiêu đề nếu cột cấp bậc trống).
     * Không có tín hiệu nào thì chọn INTERMEDIATE thay vì đoán bừa mức cao/thấp.
     */
    public DifficultyLevel difficultyOf(String experienceLevel, String title) {
        String text = ((experienceLevel == null ? "" : experienceLevel) + " "
                + (title == null ? "" : title)).toLowerCase(Locale.ROOT);
        if (text.contains("intern") || text.contains("fresher") || text.contains("junior")
                || text.contains("entry") || text.contains("thực tập")) {
            return DifficultyLevel.BEGINNER;
        }
        if (text.contains("senior") || text.contains("lead") || text.contains("principal")
                || text.contains("staff") || text.contains("manager") || text.contains("trưởng")) {
            return DifficultyLevel.ADVANCED;
        }
        return DifficultyLevel.INTERMEDIATE;
    }

    private QuestionArchetype archetypeOf(Question question) {
        // Câu cũ có thể chưa gắn archetype; hạ về DEFINITION thay vì loại khỏi buổi.
        return question.getArchetype() == null ? QuestionArchetype.DEFINITION : question.getArchetype();
    }
}

package com.aiinterview.platform.model.repository;

import com.aiinterview.platform.model.entity.QuestionSet;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionSetScope;
import com.aiinterview.platform.model.enums.QuestionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface QuestionSetRepository extends JpaRepository<QuestionSet, Long> {

    /** Dùng khi sinh set_name và khi race làm UNIQUE(set_name) ném lỗi. */
    Optional<QuestionSet> findBySetName(String setName);

    Optional<QuestionSet> findBySetNameAndIdNot(String setName, Long id);

    /** Số bộ hiện có của cell — đầu vào của set_name "<Level> <Skill> <n>". */
    long countBySkillKeyAndDifficultyAndQuestionTypeAndLanguage(
            String skillKey, DifficultyLevel difficulty, QuestionType questionType, String language);

    /** Toàn bộ bộ của cell — đầu vào của chọn câu và sắp thứ tự ưu tiên (spec §7.3). */
    List<QuestionSet> findBySkillKeyAndDifficultyAndQuestionTypeAndLanguageOrderByIdAsc(
            String skillKey, DifficultyLevel difficulty, QuestionType questionType, String language);

    long countBySubtopicId(Long subtopicId);

    /**
     * Số bộ của subtopic **trong một độ khó** — quota {@code sets-per-subtopic} tính theo
     * từng độ khó, nhờ vậy cùng một subtopic có được bộ EASY và bộ INTERMEDIATE.
     */
    long countBySubtopicIdAndDifficulty(Long subtopicId, DifficultyLevel difficulty);

    /** Bộ đang trỏ vào subtopic — đầu vào của gộp nhãn (spec §7.9). */
    List<QuestionSet> findBySubtopicId(Long subtopicId);

    /** Màn hậu kiểm: lọc theo skill/difficulty/scope, mới nhất trước (spec §7.7). */
    @Query("select s from QuestionSet s "
            + "where (:skillKey is null or s.skillKey = :skillKey) "
            + "and (:difficulty is null or s.difficulty = :difficulty) "
            + "and (:scope is null or s.scope = :scope) "
            + "order by s.id desc")
    Page<QuestionSet> search(@Param("skillKey") String skillKey,
                             @Param("difficulty") DifficultyLevel difficulty,
                             @Param("scope") QuestionSetScope scope,
                             Pageable pageable);
}

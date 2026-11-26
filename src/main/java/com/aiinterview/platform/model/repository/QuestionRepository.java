package com.aiinterview.platform.model.repository;

import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionReviewStatus;
import com.aiinterview.platform.model.enums.QuestionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface QuestionRepository extends JpaRepository<Question, Long>, JpaSpecificationExecutor<Question> {

    Page<Question> findByTopicId(Long topicId, Pageable pageable);

    List<Question> findByTopicId(Long topicId);

    Optional<Question> findByIdAndTopicId(Long id, Long topicId);

    long countByTopicId(Long topicId);

    List<Question> findByFingerprintIn(Collection<String> fingerprints);

    // acquire cấp nguyên bộ, không trộn câu — thứ tự ổn định để bản copy của topic
    // giữ đúng thứ tự dạng câu.
    List<Question> findBySetIdAndReviewStatusNotOrderByArchetypeAscIdAsc(
            Long setId, QuestionReviewStatus reviewStatus);

    // Câu trong cell (chỉ câu thuộc bộ, bỏ bản copy đã giao cho topic) — đầu vào khối
    // exclusions của prompt sinh bộ (spec §6).
    List<Question> findBySkillKeyAndDifficultyAndQuestionTypeAndLanguageAndSetIsNotNullOrderByCreatedAtDesc(
            String skillKey, DifficultyLevel difficulty, QuestionType type, String language, Pageable pageable);

    long countBySetIdAndReviewStatusNot(Long setId, QuestionReviewStatus reviewStatus);

    // Subtopic của câu gốc trong pool (bản copy ở topic không giữ set_id). Dùng cho
    // nextSteps của nhận xét tổng (§13.5) và thống kê yếu theo chủ đề.
    @Query("select q.id as questionId, st.subtopicKey as subtopicKey from Question q "
            + "join q.set s join s.subtopic st where q.id in :ids")
    List<QuestionSubtopicProjection> findSubtopicKeysByIds(@Param("ids") Collection<Long> ids);

    interface QuestionSubtopicProjection {
        Long getQuestionId();

        String getSubtopicKey();
    }
}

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

    long countBySetId(Long setId);

    /** Toàn bộ câu của bộ theo thứ tự dạng câu (màn hậu kiểm, spec §7.7). */
    List<Question> findBySetIdOrderByArchetypeAscIdAsc(Long setId);

    /** Đếm câu của mọi bộ thuộc subtopic — đầu vào bảng coverage (spec §7.9). */
    long countBySetSubtopicId(Long subtopicId);

    /** Chặn trùng khi admin thêm câu thủ công (spec §7.4). */
    boolean existsBySkillKeyAndContentKey(String skillKey, String contentKey);

    boolean existsBySkillKeyAndContentKeyAndIdNot(String skillKey, String contentKey, Long id);

    Optional<Question> findByIdAndSetId(Long id, Long setId);

    /**
     * Cảnh báo trùng chéo: cùng content_key nằm ở nhiều bộ trong cùng skill (spec §7.7).
     * Chỉ đọc, không ghi cờ.
     */
    @Query("select q.skillKey as skillKey, q.contentKey as contentKey, "
            + "count(distinct s.id) as setCount, count(q.id) as questionCount "
            + "from Question q join q.set s "
            + "where q.skillKey = :skillKey and q.contentKey is not null "
            + "group by q.skillKey, q.contentKey having count(distinct s.id) > 1")
    List<QuestionDuplicateProjection> findCrossSetDuplicates(@Param("skillKey") String skillKey);

    interface QuestionDuplicateProjection {
        String getSkillKey();

        String getContentKey();

        Long getSetCount();

        Long getQuestionCount();
    }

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

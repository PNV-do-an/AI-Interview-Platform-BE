package com.aiinterview.platform.model.dto;

import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.entity.QuestionSet;

import java.util.List;

/**
 * Bộ vừa sinh nhưng CHƯA persist (spec §7.2): gọi AI nằm ngoài transaction nên service chỉ
 * dựng object, caller ghi trong transaction ngắn theo thứ tự subtopic → set → câu.
 *
 * <p>{@code set.getSubtopic().getId() == null} nghĩa là subtopic do AI đề xuất và phải
 * persist trước, vì {@code question_set.subtopic_id} là NOT NULL.</p>
 */
public record PendingSet(QuestionSet set, List<Question> questions) {
}

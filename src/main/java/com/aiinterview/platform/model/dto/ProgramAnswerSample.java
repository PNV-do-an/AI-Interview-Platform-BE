package com.aiinterview.platform.model.dto;

import com.aiinterview.platform.model.enums.QuestionArchetype;

/**
 * Một dòng dữ liệu đã trả lời dùng làm input cho nhận xét tổng của AI (spec 2026-11-24 §13.5).
 *
 * <p>Chỉ truyền dữ liệu thật đã có trong {@code study_answer}: AI không được bịa nội dung
 * user chưa học, nên danh sách này thay cho việc gửi cả chương trình.</p>
 */
public record ProgramAnswerSample(String skillName, String subtopicKey,
                                  QuestionArchetype archetype, Double score) {
}

package com.aiinterview.platform.model.dto.request;

import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Form "user tự tạo bộ câu hỏi" — trường hợp **duy nhất** trong luồng chọn bộ làm tốn một lần gọi AI.
 *
 * <p>Ba trường quyết định chi phí: {@code difficulty} (cell), {@code targetSize} (số câu) và
 * {@code subtopicKey} (có thì AI bị khoá vào đúng subtopic đó). {@code focus} để trống nghĩa là
 * để AI tự chọn theme như luồng tự động.</p>
 */
@Data
public class CreateQuestionSetRequest {

    @NotBlank(message = "Tên kỹ năng không được để trống")
    @Size(max = 255, message = "Tên kỹ năng quá dài")
    private String skillName;

    @NotNull(message = "Phải chọn độ khó cho bộ câu hỏi")
    private DifficultyLevel difficulty;

    /** Mặc định ESSAY khi để trống — study hiện chỉ dùng một loại câu. */
    private QuestionType questionType;

    @Min(value = 5, message = "Mỗi bộ cần ít nhất 5 câu")
    @Max(value = 20, message = "Mỗi bộ tối đa 20 câu")
    private Integer targetSize;

    /** Null = để AI chọn nhãn trong taxonomy của skill. */
    @Size(max = 100, message = "Subtopic quá dài")
    private String subtopicKey;

    /** Chủ đề user muốn luyện, ví dụ "debug CI trên GitLab". Null = AI tự chọn theme. */
    @Size(max = 300, message = "Chủ đề quá dài")
    private String focus;
}
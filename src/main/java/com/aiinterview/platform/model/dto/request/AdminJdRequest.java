package com.aiinterview.platform.model.dto.request;

import com.aiinterview.platform.model.enums.JobStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * JD do STAFF nhập: vị trí + level chọn từ danh mục, kỹ năng tách sẵn thành NEED HAVE (bắt buộc) và
 * GOOD TO HAVE (có thể có). Không nhận bucket dạng chữ tự do — bucket là dữ liệu do người nhập quyết định.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminJdRequest {

    @NotBlank(message = "Tiêu đề JD không được để trống")
    @Size(max = 255, message = "Tiêu đề JD tối đa 255 ký tự")
    private String title;

    @NotBlank(message = "Tên công ty không được để trống")
    @Size(max = 255, message = "Tên công ty tối đa 255 ký tự")
    private String companyName;

    @NotNull(message = "Hãy chọn vị trí từ danh mục")
    private Long positionId;

    @NotBlank(message = "Hãy chọn level cho JD")
    private String level;

    /**
     * Bắt buộc: JD không có NEED HAVE thì không chấm được điểm phù hợp. Giới hạn 50 kỹ năng và 100
     * ký tự mỗi tên để một request không thể nhồi hàng nghìn dòng vào DB.
     */
    @NotEmpty(message = "Cần ít nhất một kỹ năng NEED HAVE")
    @Size(max = 50, message = "NEED HAVE tối đa 50 kỹ năng")
    private List<@NotBlank(message = "Tên kỹ năng không được để trống")
            @Size(max = 100, message = "Tên kỹ năng tối đa 100 ký tự") String> needHave;

    /** Rỗng nghĩa là JD không có yêu cầu đặc biệt (định danh NOTHING khi gợi ý). */
    @Size(max = 50, message = "GOOD TO HAVE tối đa 50 kỹ năng")
    private List<@Size(max = 100, message = "Tên kỹ năng tối đa 100 ký tự") String> goodToHave;

    @Size(max = 255, message = "Địa điểm tối đa 255 ký tự")
    private String location;

    @Size(max = 100, message = "Mức lương tối đa 100 ký tự")
    private String salaryRange;

    @Size(max = 50, message = "Hình thức làm việc tối đa 50 ký tự")
    private String employmentType;

    @Size(max = 20000, message = "Mô tả tối đa 20000 ký tự")
    private String description;

    @Size(max = 20000, message = "Yêu cầu tối đa 20000 ký tự")
    private String requirements;

    /**
     * Mặc định OPEN. STAFF chỉ được gửi {@code null} hoặc {@code OPEN} — trạng thái khác là quyền
     * của ADMIN (D-11), gửi lên sẽ nhận 403.
     */
    private JobStatus status;
}

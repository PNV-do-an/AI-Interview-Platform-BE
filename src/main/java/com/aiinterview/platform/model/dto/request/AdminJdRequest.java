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

    /** Bắt buộc: JD không có NEED HAVE thì không chấm được điểm phù hợp. */
    @NotEmpty(message = "Cần ít nhất một kỹ năng NEED HAVE")
    private List<@NotBlank(message = "Tên kỹ năng không được để trống") String> needHave;

    /** Rỗng nghĩa là JD không có yêu cầu đặc biệt (định danh NOTHING khi gợi ý). */
    private List<String> goodToHave;

    @Size(max = 255, message = "Địa điểm tối đa 255 ký tự")
    private String location;

    private String salaryRange;

    private String employmentType;

    private String description;

    private String requirements;

    /** Mặc định OPEN; gửi kèm khi STAFF muốn giữ JD ở trạng thái khác. */
    private JobStatus status;
}

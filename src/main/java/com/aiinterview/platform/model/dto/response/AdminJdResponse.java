package com.aiinterview.platform.model.dto.response;

import com.aiinterview.platform.model.dto.JdSkillRef;
import com.aiinterview.platform.model.enums.JobStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** JD vừa được STAFF tạo/sửa, kèm hai bộ kỹ năng đã chuẩn hóa để FE hiển thị lại ngay. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminJdResponse {

    private Long jobId;

    private String title;

    private String companyName;

    private Long positionId;

    private String positionName;

    private String level;

    private JobStatus status;

    private List<JdSkillRef> needHave;

    private List<JdSkillRef> goodToHave;
}

package com.aiinterview.platform.service.admin;

import com.aiinterview.platform.model.dto.request.PositionRequest;
import com.aiinterview.platform.model.dto.response.AdminPositionResponse;
import com.aiinterview.platform.service.ai.credit.model.AiExecutionResult;
import org.springframework.data.domain.Page;

import java.util.List;

public interface AdminPositionService {

    Page<AdminPositionResponse> getPositions(int page, int size, String search, Boolean active);

    AdminPositionResponse getPosition(Long id);

    AdminPositionResponse createPosition(PositionRequest request);

    AdminPositionResponse updatePosition(Long id, PositionRequest request);

    AdminPositionResponse changeStatus(Long id, boolean active);

    /**
     * Preview ky nang AI trich xuat tu JD truoc khi admin luu vi tri.
     *
     * <p>Feature {@code EXTRACT_JD_SKILLS} co {@code chargeable=false}: khong tao
     * but toan credit nhung van ghi {@code ai_usage_log} voi chi phi that
     * (AC-FEATURE-CFG-06). Controller dung {@code result} de gan header.</p>
     */
    AiExecutionResult<List<String>> extractSkills(String jdText);
}

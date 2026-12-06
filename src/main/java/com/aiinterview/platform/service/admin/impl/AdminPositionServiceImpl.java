package com.aiinterview.platform.service.admin.impl;

import com.aiinterview.platform.common.AiCreditHeaders;
import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.util.SkillMatcher;
import com.aiinterview.platform.model.dto.request.PositionRequest;
import com.aiinterview.platform.model.dto.response.AdminPositionResponse;
import com.aiinterview.platform.service.admin.AdminPositionService;
import com.aiinterview.platform.service.ai.credit.AiExecutionTemplate;
import com.aiinterview.platform.service.ai.credit.handler.ExtractJdSkillsHandler;
import com.aiinterview.platform.service.ai.credit.model.AiExecutionResult;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Nghiệp vụ danh mục vị trí: chuẩn hoá kỹ năng do admin nhập, và chỉ gọi AI khi admin
 * không nhập kỹ năng nào (tránh đốt token vô ích).
 *
 * <p><b>Transaction:</b> lớp này <b>không</b> có {@code @Transactional}. Lời gọi AI
 * ({@code EXTRACT_JD_SKILLS}) chạy ngoài transaction; mọi thao tác DB nằm trong
 * {@link AdminPositionPersistService} (AC-RESERVE-05 / INV-7).</p>
 */
@Service
@RequiredArgsConstructor
public class AdminPositionServiceImpl implements AdminPositionService {

    private static final int MAX_SKILLS = 30;

    private final AdminPositionPersistService persistService;
    private final AiExecutionTemplate aiExecutionTemplate;

    @Override
    public Page<AdminPositionResponse> getPositions(int page, int size, String search, Boolean active) {
        return persistService.getPositions(page, size, search, active);
    }

    @Override
    public AdminPositionResponse getPosition(Long id) {
        return persistService.getPosition(id);
    }

    @Override
    public AdminPositionResponse createPosition(PositionRequest request) {
        List<String> skillNames = resolveSkillInput(request);
        if (skillNames == null || skillNames.isEmpty()) {
            throw new BadRequestException(AdminPositionPersistService.SKILLS_REQUIRED_MESSAGE);
        }
        return persistService.create(request, skillNames);
    }

    @Override
    public AdminPositionResponse updatePosition(Long id, PositionRequest request) {
        // null = admin không gửi skills lẫn JD ⇒ giữ nguyên kỹ năng hiện có (đọc trong transaction).
        return persistService.update(id, request, resolveSkillInput(request));
    }

    @Override
    public AdminPositionResponse changeStatus(Long id, boolean active) {
        return persistService.changeStatus(id, active);
    }

    @Override
    public AiExecutionResult<List<String>> extractSkills(String jdText) {
        if (jdText == null || jdText.isBlank()) {
            throw new BadRequestException("JD text không được để trống");
        }
        return runExtractJdSkills(jdText);
    }

    /**
     * Uu tien danh sach skills admin gui len; neu trong thi nho AI trich xuat tu JD.
     *
     * @return {@code null} khi không có skills lẫn JD (update giữ nguyên kỹ năng hiện có)
     */
    private List<String> resolveSkillInput(PositionRequest request) {
        List<String> provided = cleanSkills(request.getSkills());
        if (!provided.isEmpty()) {
            return provided;
        }
        String jdText = request.getJdText();
        if (jdText != null && !jdText.isBlank()) {
            return runExtractJdSkills(jdText).getValue();
        }
        return null;
    }

    /** Feature {@code EXTRACT_JD_SKILLS}: chargeable=false nên chỉ ghi usage log, không có bút toán. */
    private AiExecutionResult<List<String>> runExtractJdSkills(String jdText) {
        AiExecutionResult<List<String>> result = aiExecutionTemplate.execute(
                ExtractJdSkillsHandler.FEATURE_CODE,
                jdText.trim(),
                AiCreditHeaders.currentRequestId(),
                AiCreditHeaders.currentIdempotencyKey());
        result.setValue(cleanSkills(result.getValue()));
        return result;
    }

    private List<String> cleanSkills(List<String> rawSkills) {
        if (rawSkills == null || rawSkills.isEmpty()) {
            return List.of();
        }
        Map<String, String> byKey = new LinkedHashMap<>();
        for (String raw : rawSkills) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String name = raw.trim().replaceAll("\\s+", " ");
            if (name.length() > 100) {
                name = name.substring(0, 100);
            }
            String key = SkillMatcher.normalize(name);
            if (key.isBlank()) {
                continue;
            }
            byKey.putIfAbsent(key, name);
            if (byKey.size() >= MAX_SKILLS) {
                break;
            }
        }
        return List.copyOf(byKey.values());
    }
}

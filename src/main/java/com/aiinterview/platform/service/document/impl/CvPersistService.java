package com.aiinterview.platform.service.document.impl;

import com.aiinterview.platform.common.exception.AIServiceException;
import com.aiinterview.platform.model.dto.response.CvParseResponse;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.entity.UserCv;
import com.aiinterview.platform.model.entity.UserSkill;
import com.aiinterview.platform.model.enums.ProficiencyLevel;
import com.aiinterview.platform.model.repository.UserCvRepository;
import com.aiinterview.platform.model.repository.UserSkillRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Phần ghi DB của luồng đọc CV, tách thành bean riêng để transaction chỉ bao quanh
 * thao tác DB ngắn — không bao giờ bao quanh lời gọi AI/giữ chỗ credit
 * (AC-RESERVE-05 / INV-7).
 *
 * <p>Gọi từ {@link CvServiceImpl} (bean khác) nên {@code @Transactional} có hiệu lực;
 * nếu để chung lớp sẽ bị self-invocation và transaction không được mở.</p>
 */
@Service
@RequiredArgsConstructor
public class CvPersistService {

    private final UserCvRepository userCvRepository;
    private final UserSkillRepository userSkillRepository;
    private final ObjectMapper objectMapper;

    /**
     * Lưu kết quả AI xuống {@code user_cv}/{@code user_skill} và gắn {@code cvId}
     * vào response. Không gọi AI, không gọi recommendation.
     *
     * @param targetPositionId    vị trí đích user chọn trước khi upload; null = không chọn
     * @param targetPositionTitle title tương ứng, đã validate ở lớp gọi
     */
    @Transactional
    public CvParseResponse persistParsedCv(User user, String rawText, String fileName, String filePath,
                                           CvParseResponse parsed, Long targetPositionId,
                                           String targetPositionTitle) {
        UserCv cv = userCvRepository.findByUserId(user.getId())
                .orElseGet(() -> UserCv.builder().user(user).build());

        cv.setFileName(fileName != null ? fileName : cv.getFileName());
        cv.setFilePath(filePath != null ? filePath : cv.getFilePath());
        cv.setRawText(rawText);
        cv.setParsedSkills(toJson(parsed.getSkills()));
        cv.setParsedExperience(toJson(parsed.getExperience()));
        cv.setParsedEducation(toJson(parsed.getEducation()));
        cv.setSuggestedPositions(toJson(parsed.getSuggestedPositions()));
        cv.setKnowledgeGaps(toJson(parsed.getKnowledgeGaps()));
        if (targetPositionId != null) {
            cv.setTargetPositionId(targetPositionId);
            cv.setTargetPosition(targetPositionTitle);
        }

        UserCv saved = userCvRepository.save(cv);
        replaceSkills(saved, parsed.getSkills());
        parsed.setCvId(saved.getId());
        parsed.setTargetPositionId(cv.getTargetPositionId());
        parsed.setTargetPosition(cv.getTargetPosition());
        parsed.setTargetLevel(cv.getTargetLevel());
        return parsed;
    }

    private void replaceSkills(UserCv cv, List<CvParseResponse.SkillData> skills) {
        userSkillRepository.deleteByCvId(cv.getId());
        if (skills == null) {
            return;
        }
        for (CvParseResponse.SkillData skill : skills) {
            if (skill.getName() == null || skill.getName().isBlank()) {
                continue;
            }
            userSkillRepository.save(UserSkill.builder()
                    .cv(cv)
                    .skillName(skill.getName())
                    .proficiencyLevel(skill.getProficiency() == null
                            ? ProficiencyLevel.INTERMEDIATE : skill.getProficiency())
                    .yearsExperience(skill.getYears())
                    .build());
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new AIServiceException("Không serialize được dữ liệu CV", e);
        }
    }
}

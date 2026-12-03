package com.aiinterview.platform.service.document;

import com.aiinterview.platform.model.dto.response.CvParseResponse;
import com.aiinterview.platform.model.dto.response.SkillResponse;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.service.ai.credit.model.AiExecutionResult;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

public interface CvService {

    /**
     * Trả kèm số liệu credit để controller gắn header; {@code value} giữ nguyên
     * {@link CvParseResponse} như cũ nên body API không đổi (AC-SETTLE-03).
     */
    AiExecutionResult<CvParseResponse> uploadCv(MultipartFile file, User user);

    AiExecutionResult<CvParseResponse> parseCvText(String cvText, User user);

    CvParseResponse getCv(Long userId);

    CvParseResponse setPosition(Long userId, String position, String level);

    List<SkillResponse> getCvSkills(Long userId);
}

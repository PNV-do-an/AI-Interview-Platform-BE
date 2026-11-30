package com.aiinterview.platform.service.document.impl;

import com.aiinterview.platform.common.exception.AIServiceException;
import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.model.dto.response.CvParseResponse;
import com.aiinterview.platform.model.dto.response.PositionRecommendationResponse;
import com.aiinterview.platform.model.dto.response.SkillResponse;
import com.aiinterview.platform.model.entity.PositionCatalog;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.entity.UserCv;
import com.aiinterview.platform.model.entity.UserSkill;
import com.aiinterview.platform.model.enums.ProficiencyLevel;
import com.aiinterview.platform.model.repository.PositionCatalogRepository;
import com.aiinterview.platform.model.repository.UserCvRepository;
import com.aiinterview.platform.model.repository.UserSkillRepository;
import com.aiinterview.platform.service.document.CvService;
import com.aiinterview.platform.service.infra.OpenAiClient;
import com.aiinterview.platform.service.job.PositionRecommendationService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class CvServiceImpl implements CvService {

    private static final long MAX_FILE_SIZE = 10L * 1024 * 1024;
    private static final int RECOMMENDATION_LIMIT = 5;
    private static final String POSITION_MISMATCH = "POSITION_MISMATCH";
    private static final String LEVEL_UP = "LEVEL_UP";

    private final UserCvRepository userCvRepository;
    private final UserSkillRepository userSkillRepository;
    private final OpenAiClient openAiClient;
    private final PositionRecommendationService positionRecommendationService;
    private final PositionCatalogRepository positionCatalogRepository;
    private final ObjectMapper objectMapper;

    @Value("${storage.cv-upload-dir:./uploads/cv}")
    private String cvUploadDir;

    /**
     * Lệch tối thiểu (điểm phần trăm) giữa vị trí đích và gợi ý tốt nhất để cảnh báo
     * POSITION_MISMATCH. Có giá trị mặc định để test đơn vị (tạo bằng constructor) vẫn chạy đúng.
     */
    @Value("${app.cv.position-mismatch-min-gap:20}")
    private int positionMismatchMinGap = 20;

    @Override
    @Transactional
    public CvParseResponse uploadCv(MultipartFile file, User user, Long targetPositionId) {
        // Validate trước khi gọi AI: sai id thì fail ngay, không tốn token và không lưu CV
        String targetPositionTitle = resolveTargetPosition(targetPositionId);

        String contentType = resolveContentType(file);
        if (contentType == null) {
            throw new BadRequestException("Chỉ hỗ trợ file PDF hoặc text (.pdf/.txt)");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new BadRequestException("File CV vượt quá giới hạn 10MB");
        }

        String rawText = extractText(contentType, file);
        if (rawText == null || rawText.isBlank()) {
            throw new BadRequestException("Không trích xuất được văn bản từ file CV");
        }

        String fileName = persistCvFile(file);
        CvParseResponse parsed = openAiClient.parseCv(rawText);
        parsed.setFileName(fileName);
        return persistParsed(user, rawText, fileName, storageDir(), parsed, targetPositionId, targetPositionTitle);
    }

    @Override
    @Transactional
    public CvParseResponse parseCvText(String cvText, User user, Long targetPositionId) {
        if (cvText == null || cvText.isBlank()) {
            throw new BadRequestException("CV text không được để trống");
        }
        String targetPositionTitle = resolveTargetPosition(targetPositionId);
        CvParseResponse parsed = openAiClient.parseCv(cvText);
        return persistParsed(user, cvText, null, null, parsed, targetPositionId, targetPositionTitle);
    }

    @Override
    public CvParseResponse getCv(Long userId) {
        return userCvRepository.findByUserId(userId)
                .map(this::toResponse)
                .map(response -> attachRecommendations(response, userId))
                .orElseGet(() -> CvParseResponse.builder().build());
    }

    @Override
    @Transactional
    public CvParseResponse setPosition(Long userId, Long positionId, String position, String level) {
        UserCv cv = userCvRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Chưa có CV nào. Hãy upload hoặc parse CV trước khi chọn vị trí"));
        if (positionId != null) {
            PositionCatalog catalog = findActivePosition(positionId);
            cv.setTargetPositionId(catalog.getId());
            cv.setTargetPosition(catalog.getTitle());
        } else {
            cv.setTargetPosition(position);
        }
        cv.setTargetLevel(level);
        return attachRecommendations(toResponse(userCvRepository.save(cv)), userId);
    }

    @Override
    public List<SkillResponse> getCvSkills(Long userId) {
        return userCvRepository.findTopByUserIdOrderByUpdatedAtDesc(userId)
                .map(cv -> userSkillRepository.findByCvId(cv.getId()).stream()
                        .map(this::toSkillResponse)
                        .toList())
                .orElseGet(List::of);
    }

    private SkillResponse toSkillResponse(UserSkill userSkill) {
        return new SkillResponse(
                userSkill.getId(),
                userSkill.getSkillName(),
                userSkill.getProficiencyLevel(),
                userSkill.getYearsExperience()
        );
    }

    private CvParseResponse persistParsed(User user, String rawText, String fileName, String filePath,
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
        parsed.setTargetPositionId(cv.getTargetPositionId());
        parsed.setTargetPosition(cv.getTargetPosition());
        parsed.setTargetLevel(cv.getTargetLevel());

        UserCv saved = userCvRepository.save(cv);
        replaceSkills(saved, parsed.getSkills());
        parsed.setCvId(saved.getId());
        return attachRecommendations(parsed, user.getId());
    }

    private CvParseResponse attachRecommendations(CvParseResponse response, Long userId) {
        try {
            response.setRecommendedPositions(
                    positionRecommendationService.recommend(userId, RECOMMENDATION_LIMIT));
        } catch (RuntimeException e) {
            log.warn("Không tính được gợi ý vị trí cho user {}: {}", userId, e.getMessage());
        }
        attachTargetPosition(response, userId);
        return response;
    }

    /**
     * Vị trí đích là "luồng chính": luôn trả breakdown của nó (kể cả khi bị bộ lọc matched > 0
     * loại khỏi recommendedPositions) và gắn cảnh báo POSITION_MISMATCH khi nó kém hơn hẳn
     * gợi ý tốt nhất, LEVEL_UP khi cấp bậc của nó cao hơn cấp bậc mục tiêu của người dùng.
     * Không chặn người dùng, và không làm hỏng response nếu tính lỗi.
     */
    private void attachTargetPosition(CvParseResponse response, Long userId) {
        Long targetPositionId = response.getTargetPositionId();
        if (targetPositionId == null) {
            return;
        }
        PositionRecommendationResponse target;
        try {
            target = positionRecommendationService.matchPosition(userId, targetPositionId);
        } catch (RuntimeException e) {
            log.warn("Không tính được điểm vị trí đích {} của user {}: {}",
                    targetPositionId, userId, e.getMessage());
            return;
        }
        response.setTargetPositionMatch(target);

        // Cảnh báo độc lập với xếp hạng: vị trí đích đòi cấp bậc cao hơn cấp bậc người dùng chọn,
        // nên vẫn bắn kể cả khi danh sách gợi ý rỗng.
        Integer levelGap = target.getLevelGap();
        if (levelGap != null && levelGap > 0) {
            response.getWarnings().add(LEVEL_UP);
        }

        List<PositionRecommendationResponse> ranked = response.getRecommendedPositions();
        if (ranked == null || ranked.isEmpty()) {
            return;
        }
        PositionRecommendationResponse best = ranked.get(0);
        if (best.getPositionId().equals(target.getPositionId())) {
            return;
        }
        if (best.getMatchPercentage() - target.getMatchPercentage() >= positionMismatchMinGap) {
            response.getWarnings().add(POSITION_MISMATCH);
        }
    }

    /** Trả về title của vị trí đích, ném 404 nếu id không tồn tại hoặc vị trí đã bị ẩn. */
    private String resolveTargetPosition(Long targetPositionId) {
        return targetPositionId == null ? null : findActivePosition(targetPositionId).getTitle();
    }

    private PositionCatalog findActivePosition(Long positionId) {
        return positionCatalogRepository.findByIdAndActiveTrue(positionId)
                .orElseThrow(() -> new ResourceNotFoundException("Vị trí không tồn tại"));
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

    private CvParseResponse toResponse(UserCv cv) {
        return CvParseResponse.builder()
                .cvId(cv.getId())
                .fileName(cv.getFileName())
                .skills(readList(cv.getParsedSkills(), new TypeReference<>() {}))
                .experience(readList(cv.getParsedExperience(), new TypeReference<>() {}))
                .education(readList(cv.getParsedEducation(), new TypeReference<>() {}))
                .suggestedPositions(readList(cv.getSuggestedPositions(), new TypeReference<>() {}))
                .knowledgeGaps(readList(cv.getKnowledgeGaps(), new TypeReference<>() {}))
                .targetPosition(cv.getTargetPosition())
                .targetPositionId(cv.getTargetPositionId())
                .targetLevel(cv.getTargetLevel())
                .build();
    }

    private <T> List<T> readList(String json, TypeReference<List<T>> typeReference) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            return objectMapper.readValue(json, typeReference);
        } catch (JsonProcessingException e) {
            log.warn("Không parse được JSON cột của CV: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new AIServiceException("Không serialize được dữ liệu CV", e);
        }
    }

    private String resolveContentType(MultipartFile file) {
        String contentType = file.getContentType();
        if ("application/pdf".equals(contentType) || "text/plain".equals(contentType)) {
            return contentType;
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();
        if (name.endsWith(".pdf")) {
            return "application/pdf";
        }
        if (name.endsWith(".txt")) {
            return "text/plain";
        }
        return null;
    }

    private String extractText(String contentType, MultipartFile file) {
        try {
            if ("application/pdf".equals(contentType)) {
                try (PDDocument document = Loader.loadPDF(file.getBytes())) {
                    return new PDFTextStripper().getText(document);
                }
            }
            return new String(file.getBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new BadRequestException("Không đọc được nội dung file CV");
        }
    }

    private String persistCvFile(MultipartFile file) {
        String original = file.getOriginalFilename();
        String safeOriginal = original == null ? "file" : original.replaceAll("[^a-zA-Z0-9._-]", "_");
        String fileName = "cv_" + System.currentTimeMillis() + "_" + safeOriginal;
        try {
            Path target = Paths.get(storageDir(), fileName).toAbsolutePath().normalize();
            Files.createDirectories(target.getParent());
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return fileName;
        } catch (IOException e) {
            throw new BadRequestException("Không lưu được file CV");
        }
    }

    private String storageDir() {
        return Paths.get(cvUploadDir).toAbsolutePath().normalize().toString();
    }
}

package com.aiinterview.platform.service.document.impl;

import com.aiinterview.platform.common.AiCreditHeaders;
import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.model.dto.response.CvParseResponse;
import com.aiinterview.platform.model.dto.response.SkillResponse;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.entity.UserCv;
import com.aiinterview.platform.model.entity.UserSkill;
import com.aiinterview.platform.model.repository.UserCvRepository;
import com.aiinterview.platform.model.repository.UserSkillRepository;
import com.aiinterview.platform.service.ai.credit.AiExecutionTemplate;
import com.aiinterview.platform.service.ai.credit.handler.ScanCvTextHandler;
import com.aiinterview.platform.service.ai.credit.handler.ScanCvUploadHandler;
import com.aiinterview.platform.service.ai.credit.model.AiExecutionResult;
import com.aiinterview.platform.service.document.CvService;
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

    private final UserCvRepository userCvRepository;
    private final UserSkillRepository userSkillRepository;
    private final CvPersistService cvPersistService;
    private final AiExecutionTemplate aiExecutionTemplate;
    private final PositionRecommendationService positionRecommendationService;
    private final ObjectMapper objectMapper;

    @Value("${storage.cv-upload-dir:./uploads/cv}")
    private String cvUploadDir;

    /**
     * Không đặt {@code @Transactional}: validate đọc file → giữ chỗ → gọi AI → settle
     * phải chạy ngoài transaction (AC-RESERVE-05 / INV-7). Chỉ {@link CvPersistService}
     * mở transaction cho bước ghi DB.
     */
    @Override
    public AiExecutionResult<CvParseResponse> uploadCv(MultipartFile file, User user) {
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

        // Ghi file vật lý trước khi gọi AI đúng như hành vi cũ (không phải DB, không mở transaction).
        String fileName = persistCvFile(file);
        try {
            return aiExecutionTemplate.execute(
                    ScanCvUploadHandler.FEATURE_CODE, rawText,
                    AiCreditHeaders.currentRequestId(), AiCreditHeaders.currentIdempotencyKey(),
                    parsed -> {
                        parsed.setFileName(fileName);
                        return attachRecommendations(
                                cvPersistService.persistParsedCv(user, rawText, fileName, storageDir(), parsed),
                                user.getId());
                    });
        } catch (RuntimeException e) {
            deleteUploadedFile(fileName);
            throw e;
        }
    }

    @Override
    public AiExecutionResult<CvParseResponse> parseCvText(String cvText, User user) {
        if (cvText == null || cvText.isBlank()) {
            throw new BadRequestException("CV text không được để trống");
        }
        return aiExecutionTemplate.execute(
                ScanCvTextHandler.FEATURE_CODE, cvText,
                AiCreditHeaders.currentRequestId(), AiCreditHeaders.currentIdempotencyKey(),
                parsed -> attachRecommendations(
                        cvPersistService.persistParsedCv(user, cvText, null, null, parsed),
                        user.getId()));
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
    public CvParseResponse setPosition(Long userId, String position, String level) {
        UserCv cv = userCvRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Chưa có CV nào. Hãy upload hoặc parse CV trước khi chọn vị trí"));
        cv.setTargetPosition(position);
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

    private CvParseResponse attachRecommendations(CvParseResponse response, Long userId) {
        try {
            response.setRecommendedPositions(
                    positionRecommendationService.recommend(userId, RECOMMENDATION_LIMIT));
        } catch (RuntimeException e) {
            log.warn("Không tính được gợi ý vị trí cho user {}: {}", userId, e.getMessage());
        }
        return response;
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

    private void deleteUploadedFile(String fileName) {
        if (fileName == null || fileName.isBlank()) return;
        try {
            Path target = Paths.get(storageDir(), fileName).toAbsolutePath().normalize();
            Path root = Paths.get(storageDir()).toAbsolutePath().normalize();
            if (target.startsWith(root)) Files.deleteIfExists(target);
        } catch (IOException e) {
            log.error("Không dọn được file CV mồ côi: {}", fileName, e);
        }
    }
}

package com.aiinterview.platform.service.document.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.model.dto.response.CvParseResponse;
import com.aiinterview.platform.model.dto.response.PositionRecommendationResponse;
import com.aiinterview.platform.model.entity.PositionCatalog;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.entity.UserCv;
import com.aiinterview.platform.model.repository.PositionCatalogRepository;
import com.aiinterview.platform.model.repository.UserCvRepository;
import com.aiinterview.platform.model.repository.UserSkillRepository;
import com.aiinterview.platform.service.ai.credit.AiExecutionTemplate;
import com.aiinterview.platform.service.ai.credit.AiSuccessFinalizer;
import com.aiinterview.platform.service.ai.credit.handler.ScanCvTextHandler;
import com.aiinterview.platform.service.ai.credit.handler.ScanCvUploadHandler;
import com.aiinterview.platform.service.ai.credit.model.AiExecutionResult;
import com.aiinterview.platform.service.job.PositionRecommendationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentMatchers;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Luồng đọc CV đi qua khung credit: validate file phải chặn trước khi giữ chỗ
 * (AC-RESERVE-05), và phần ghi DB nằm sau bước AI (transaction tách rời).
 *
 * <p>{@link AiExecutionTemplate} được mock — test này không gọi mạng. Test cũng khẳng
 * định service không còn phụ thuộc trực tiếp {@code OpenAiClient} (constructor không
 * nhận client nữa).</p>
 *
 * <p>Vị trí đích user chọn ({@code targetPositionId}) được validate trước khi giữ chỗ
 * credit và được ghi cùng kết quả AI trong {@link CvPersistService}.</p>
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>.</p>
 */
class CvServiceImplTest {

    private static final Long USER_ID = 7L;
    private static final User USER = User.builder().id(USER_ID).email("user@example.com").build();
    private static final long MAX_FILE_SIZE = 10L * 1024 * 1024;

    private CvServiceImpl service;
    private UserCvRepository userCvRepository;
    private UserSkillRepository userSkillRepository;
    private AiExecutionTemplate aiExecutionTemplate;
    private PositionRecommendationService positionRecommendationService;
    private PositionCatalogRepository positionCatalogRepository;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        userCvRepository = mock(UserCvRepository.class);
        userSkillRepository = mock(UserSkillRepository.class);
        aiExecutionTemplate = mock(AiExecutionTemplate.class);
        positionRecommendationService = mock(PositionRecommendationService.class);
        positionCatalogRepository = mock(PositionCatalogRepository.class);
        objectMapper = new ObjectMapper();

        CvPersistService cvPersistService =
                new CvPersistService(userCvRepository, userSkillRepository, objectMapper);
        service = new CvServiceImpl(userCvRepository, userSkillRepository, cvPersistService,
                aiExecutionTemplate, positionRecommendationService, positionCatalogRepository,
                objectMapper);

        when(userCvRepository.save(any(UserCv.class))).thenAnswer(invocation -> {
            UserCv cv = invocation.getArgument(0);
            cv.setId(55L);
            return cv;
        });
        when(positionRecommendationService.recommend(anyLong(), eq(5))).thenReturn(List.of());
    }

    @Test
    void getCvEmbedsRecommendedPositions() {
        // Arrange: user có CV, bộ gợi ý trả 1 vị trí khớp 75%
        when(userCvRepository.findByUserId(USER_ID))
                .thenReturn(Optional.of(UserCv.builder().id(1L).targetPosition("Backend").build()));
        when(positionRecommendationService.recommend(USER_ID, 5))
                .thenReturn(List.of(PositionRecommendationResponse.builder()
                        .positionId(10L)
                        .title("Backend Java Engineer")
                        .matchedSkillCount(3)
                        .matchPercentage(75)
                        .build()));

        // Act
        CvParseResponse response = service.getCv(USER_ID);

        // Assert: dữ liệu CV gốc và danh sách gợi ý cùng có mặt trong một response
        assertThat(response.getTargetPosition()).isEqualTo("Backend");
        assertThat(response.getRecommendedPositions()).hasSize(1);
        assertThat(response.getRecommendedPositions().get(0).getMatchPercentage()).isEqualTo(75);
    }

    @Test
    void getCvStillReturnsCvWhenRecommendationFails() {
        // Arrange: bộ gợi ý ném lỗi (catalog chưa sẵn sàng)
        when(userCvRepository.findByUserId(USER_ID))
                .thenReturn(Optional.of(UserCv.builder().id(1L).build()));
        when(positionRecommendationService.recommend(USER_ID, 5))
                .thenThrow(new IllegalStateException("catalog unavailable"));

        // Act: lỗi ở bước gợi ý không được ném ra ngoài
        CvParseResponse response = service.getCv(USER_ID);

        // Assert: CV vẫn trả về, chỉ mất phần gợi ý
        assertThat(response.getCvId()).isEqualTo(1L);
        assertThat(response.getRecommendedPositions()).isEmpty();
    }

    @Test
    void getCvAttachesTargetPositionWithoutWarningWhenItIsTheBest() {
        // Arrange: user chọn vị trí 10 và nó cũng là gợi ý tốt nhất
        givenCvWithTargetPosition(10L);
        when(positionRecommendationService.recommend(USER_ID, 5))
                .thenReturn(List.of(position(10L, "Backend Java Engineer", 4, 57)));
        when(positionRecommendationService.matchPosition(USER_ID, 10L))
                .thenReturn(position(10L, "Backend Java Engineer", 4, 57));

        // Act
        CvParseResponse response = service.getCv(USER_ID);

        // Assert: vị trí đích có breakdown riêng và không bị cảnh báo vì đã là tốt nhất
        assertThat(response.getTargetPositionId()).isEqualTo(10L);
        assertThat(response.getTargetPositionMatch().getPositionId()).isEqualTo(10L);
        assertThat(response.getWarnings()).isEmpty();
    }

    @Test
    void getCvWarnsWhenTargetPositionIsMuchWorseThanBestMatch() {
        // Arrange: chọn QA 33% trong khi gợi ý tốt nhất là Fullstack 71%
        givenCvWithTargetPosition(8L);
        when(positionRecommendationService.recommend(USER_ID, 5))
                .thenReturn(List.of(position(3L, "Fullstack Engineer", 5, 71)));
        when(positionRecommendationService.matchPosition(USER_ID, 8L))
                .thenReturn(position(8L, "QA Automation Engineer", 2, 33));

        // Act
        CvParseResponse response = service.getCv(USER_ID);

        // Assert: cảnh báo để FE gợi ý đổi vị trí, nhưng vẫn trả điểm của vị trí đã chọn
        assertThat(response.getWarnings()).containsExactly("POSITION_MISMATCH");
        assertThat(response.getTargetPositionMatch().getTitle()).isEqualTo("QA Automation Engineer");
        assertThat(response.getTargetPositionMatch().getMatchPercentage()).isEqualTo(33);
    }

    @Test
    void getCvDoesNotWarnWhenGapIsBelowThreshold() {
        // Arrange: lệch 11 điểm, dưới ngưỡng mặc định 20 nên coi là chấp nhận được
        givenCvWithTargetPosition(2L);
        when(positionRecommendationService.recommend(USER_ID, 5))
                .thenReturn(List.of(position(3L, "Fullstack Engineer", 5, 71)));
        when(positionRecommendationService.matchPosition(USER_ID, 2L))
                .thenReturn(position(2L, "Frontend React Engineer", 4, 60));

        // Act
        CvParseResponse response = service.getCv(USER_ID);

        // Assert
        assertThat(response.getWarnings()).isEmpty();
    }

    @Test
    void getCvWarnsLevelUpWhenTargetPositionIsAboveTargetLevel() {
        // Arrange: mục tiêu MIDDLE nhưng chọn vị trí SENIOR (gap +1), danh sách gợi ý rỗng
        when(userCvRepository.findByUserId(USER_ID)).thenReturn(Optional.of(UserCv.builder()
                .id(1L).targetPositionId(5L).targetLevel("MIDDLE").build()));
        when(positionRecommendationService.recommend(USER_ID, 5)).thenReturn(List.of());
        when(positionRecommendationService.matchPosition(USER_ID, 5L))
                .thenReturn(positionWithLevel(5L, "DevOps Engineer", 2, 40, "SENIOR", 1));

        // Act
        CvParseResponse response = service.getCv(USER_ID);

        // Assert: cảnh báo độc lập với xếp hạng, chỉ nhắc chứ không chặn
        assertThat(response.getWarnings()).containsExactly("LEVEL_UP");
    }

    @Test
    void uploadCvRejectsUnsupportedFileTypeBeforeReservingCredit() {
        // Arrange: file .docx không nằm trong danh sách hỗ trợ
        MockMultipartFile file = new MockMultipartFile(
                "file", "cv.docx", "application/msword", "noi dung".getBytes());

        // Act & Assert: 400 như hành vi cũ
        assertThatThrownBy(() -> service.uploadCv(file, USER, null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("PDF hoặc text");

        // Assert: chưa hề giữ chỗ/gọi AI
        verifyNoInteractions(aiExecutionTemplate);
    }

    @Test
    void uploadCvRejectsFileLargerThan10MbBeforeReservingCredit() {
        // Arrange: file text hợp lệ định dạng nhưng vượt 10MB
        byte[] content = new byte[(int) MAX_FILE_SIZE + 1];
        MockMultipartFile file = new MockMultipartFile("file", "cv.txt", "text/plain", content);

        // Act & Assert
        assertThatThrownBy(() -> service.uploadCv(file, USER, null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("10MB");

        // Assert: validate chạy trước reserve nên khung không được gọi
        verifyNoInteractions(aiExecutionTemplate);
    }

    @Test
    void uploadCvParsesThroughCreditTemplateThenPersists(@TempDir Path uploadDir) {
        // Arrange: file text hợp lệ; AI (mock khung) trả CV đã parse
        ReflectionTestUtils.setField(service, "cvUploadDir", uploadDir.toString());
        MockMultipartFile file = new MockMultipartFile(
                "file", "cv.txt", "text/plain", "Nguyen Van A - Java 3 years".getBytes());
        when(userCvRepository.findByUserId(USER_ID)).thenReturn(Optional.empty());
        givenTemplateFinalizes(ScanCvUploadHandler.FEATURE_CODE, "Nguyen Van A - Java 3 years", parsedCv());

        // Act
        AiExecutionResult<CvParseResponse> result = service.uploadCv(file, USER, null);

        // Assert: body giữ nguyên DTO cũ, chỉ được bổ sung cvId/fileName như trước
        assertThat(result.getValue().getCvId()).isEqualTo(55L);
        assertThat(result.getValue().getFileName()).startsWith("cv_").endsWith("_cv.txt");
        assertThat(result.getBilledMicro()).isEqualTo(1_000_000L);

        // Assert: có ghi DB, và file vật lý đã được lưu vào thư mục cấu hình
        verify(userCvRepository).save(any(UserCv.class));
        assertThat(uploadDir.toFile().listFiles()).hasSize(1);
    }

    @Test
    void parseCvTextGoesThroughCreditTemplateAndPersistsParsedCv() {
        // Arrange: user chưa có CV, AI trả 1 skill
        when(userCvRepository.findByUserId(USER_ID)).thenReturn(Optional.empty());
        givenTemplateFinalizes(ScanCvTextHandler.FEATURE_CODE, "Java 3 years", parsedCv());

        // Act
        AiExecutionResult<CvParseResponse> result = service.parseCvText("Java 3 years", USER, null);

        // Assert: dùng đúng feature SCAN_CV_TEXT và ghi DB sau khi AI trả kết quả
        assertThat(result.getValue().getCvId()).isEqualTo(55L);
        assertThat(result.getValue().getSkills()).hasSize(1);
        verifyTemplateRan(ScanCvTextHandler.FEATURE_CODE, "Java 3 years");
        verify(userSkillRepository).deleteByCvId(55L);
        verify(userSkillRepository).save(any());
    }

    @Test
    void parseCvTextRejectsBlankInputBeforeReservingCredit() {
        // Act & Assert
        assertThatThrownBy(() -> service.parseCvText("   ", USER, null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("không được để trống");

        // Assert: không tốn credit cho input rỗng
        verifyNoInteractions(aiExecutionTemplate);
    }

    @Test
    void parseCvTextRejectsUnknownTargetPositionBeforeCallingAi() {
        // Arrange: id không có trong catalog active
        when(positionCatalogRepository.findByIdAndActiveTrue(99L)).thenReturn(Optional.empty());

        // Act & Assert: 404 ngay, không tốn token AI và không ghi CV
        assertThatThrownBy(() -> service.parseCvText("Java Spring Boot", user(), 99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Vị trí không tồn tại");

        // Assert: validate vị trí đích chạy trước bước giữ chỗ credit
        verifyNoInteractions(aiExecutionTemplate);
        verify(userCvRepository, never()).save(any(UserCv.class));
    }

    @Test
    void parseCvTextPersistsChosenTargetPosition() {
        // Arrange: user chọn vị trí 3 trước khi parse; AI (mock khung) trả 1 skill
        when(positionCatalogRepository.findByIdAndActiveTrue(3L))
                .thenReturn(Optional.of(PositionCatalog.builder().id(3L).title("Fullstack Engineer").build()));
        when(userCvRepository.findByUserId(USER_ID)).thenReturn(Optional.empty());
        givenTemplateFinalizes(ScanCvTextHandler.FEATURE_CODE, "Java Spring Boot",
                CvParseResponse.builder()
                        .skills(List.of(CvParseResponse.SkillData.builder().name("Java").build()))
                        .build());
        when(positionRecommendationService.matchPosition(USER_ID, 3L))
                .thenReturn(position(3L, "Fullstack Engineer", 1, 14));

        // Act
        AiExecutionResult<CvParseResponse> result = service.parseCvText("Java Spring Boot", user(), 3L);

        // Assert: cột cũ target_position giữ đồng bộ với target_position_id
        assertThat(result.getValue().getCvId()).isEqualTo(55L);
        assertThat(result.getValue().getTargetPositionId()).isEqualTo(3L);
        assertThat(result.getValue().getTargetPosition()).isEqualTo("Fullstack Engineer");
    }

    /**
     * Mock khung AI: chạy finalizer trên dữ liệu AI trả về rồi bọc lại kèm số liệu credit
     * — đúng đường đi thật của {@link AiExecutionTemplate} ở nhánh thành công.
     */
    @SuppressWarnings("unchecked")
    private void givenTemplateFinalizes(String featureCode, String input, CvParseResponse parsed) {
        when(aiExecutionTemplate.execute(eq(featureCode), eq(input), isNull(), isNull(),
                ArgumentMatchers.<AiSuccessFinalizer<CvParseResponse>>any()))
                .thenAnswer(invocation -> {
                    AiSuccessFinalizer<CvParseResponse> finalizer = invocation.getArgument(4);
                    return executionResult(finalizer.finalizeSuccess(parsed));
                });
    }

    @SuppressWarnings("unchecked")
    private void verifyTemplateRan(String featureCode, String input) {
        verify(aiExecutionTemplate).execute(eq(featureCode), eq(input), isNull(), isNull(),
                ArgumentMatchers.<AiSuccessFinalizer<CvParseResponse>>any());
    }

    private static CvParseResponse parsedCv() {
        return CvParseResponse.builder()
                .skills(List.of(CvParseResponse.SkillData.builder()
                        .name("Java")
                        .years(3)
                        .build()))
                .build();
    }

    private static AiExecutionResult<CvParseResponse> executionResult(CvParseResponse value) {
        return AiExecutionResult.<CvParseResponse>builder()
                .value(value)
                .billedMicro(1_000_000L)
                .wouldChargeMicro(1_000_000L)
                .reservedMicro(1_200_000L)
                .balanceAfterMicro(4_000_000L)
                .priceVersion("FIXED:1")
                .attempts(1)
                .mode("ENFORCE")
                .build();
    }

    private void givenCvWithTargetPosition(Long positionId) {
        when(userCvRepository.findByUserId(USER_ID)).thenReturn(Optional.of(
                UserCv.builder().id(1L).targetPositionId(positionId).build()));
    }

    private User user() {
        return User.builder().id(USER_ID).email("candidate@example.com").build();
    }

    private PositionRecommendationResponse position(Long id, String title, int matchedCount, int percentage) {
        return positionWithLevel(id, title, matchedCount, percentage, null, null);
    }

    /** Bản có cấp bậc + levelGap để kiểm tra cảnh báo LEVEL_UP của luồng vị trí đích. */
    private PositionRecommendationResponse positionWithLevel(Long id, String title, int matchedCount,
                                                             int percentage, String level, Integer levelGap) {
        return PositionRecommendationResponse.builder()
                .positionId(id)
                .title(title)
                .level(level)
                .levelGap(levelGap)
                .matchedSkillCount(matchedCount)
                .matchPercentage(percentage)
                .build();
    }
}

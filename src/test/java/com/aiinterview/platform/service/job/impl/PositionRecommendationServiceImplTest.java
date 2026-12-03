package com.aiinterview.platform.service.job.impl;

import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.common.util.SkillMatcher;
import com.aiinterview.platform.model.dto.response.MarketSnapshotResponse;
import com.aiinterview.platform.model.dto.response.PositionRecommendationResponse;
import com.aiinterview.platform.model.entity.PositionCatalog;
import com.aiinterview.platform.model.entity.UserCv;
import com.aiinterview.platform.model.entity.UserSkill;
import com.aiinterview.platform.model.repository.PositionCatalogRepository;
import com.aiinterview.platform.model.repository.UserCvRepository;
import com.aiinterview.platform.model.repository.UserSkillRepository;
import com.aiinterview.platform.service.job.impl.PositionRecommendationServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Gợi ý vị trí dựa trên kỹ năng trong CV: so khớp qua {@link SkillMatcher} (không phân biệt hoa
 * thường, dấu phân cách, alias), xếp hạng theo phần trăm khớp rồi tới số kỹ năng khớp, và bỏ hẳn
 * vị trí không khớp kỹ năng nào để danh sách gợi ý không bị "rác".
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>.</p>
 */
class PositionRecommendationServiceImplTest {

    private static final Long USER_ID = 7L;
    private static final Long CV_ID = 11L;

    private PositionRecommendationServiceImpl service;
    private PositionCatalogRepository positionCatalogRepository;
    private UserCvRepository userCvRepository;
    private UserSkillRepository userSkillRepository;

    @BeforeEach
    void setUp() {
        positionCatalogRepository = mock(PositionCatalogRepository.class);
        userCvRepository = mock(UserCvRepository.class);
        userSkillRepository = mock(UserSkillRepository.class);
        service = new PositionRecommendationServiceImpl(
                positionCatalogRepository, userCvRepository, userSkillRepository);
    }

    @Test
    void matchesSkillsIgnoringCaseSeparatorAndAlias() {
        // Arrange: CV ghi "SpringBoot", "spring-boot", "RESTful API"; vị trí yêu cầu Java, Spring Boot, REST API
        givenCvSkills("SpringBoot", "spring-boot", "RESTful API");
        givenPositions(position(1L, "Backend Java Engineer", "Java", "Spring Boot", "REST API"));

        // Act
        List<PositionRecommendationResponse> result = service.recommend(USER_ID, 10);

        // Assert: chỉ 1 vị trí được trả về
        assertThat(result).hasSize(1);
        PositionRecommendationResponse match = result.get(0);

        // Assert: 2/3 kỹ năng khớp nhờ chuẩn hoá (khác hoa thường, khác dấu phân cách, alias)
        assertThat(match.getMatchedSkillCount()).isEqualTo(2);
        assertThat(match.getRequiredSkillCount()).isEqualTo(3);

        // Assert: 2/3 làm tròn thành 67%, và chỉ ra đúng kỹ năng còn thiếu để FE gợi ý học thêm
        assertThat(match.getMatchPercentage()).isEqualTo(67);
        assertThat(match.getMatchedSkills()).containsExactly("REST API", "Spring Boot");
        assertThat(match.getMissingSkills()).containsExactly("Java");
    }

    @Test
    void matchesPluralAndCompoundSkillsFromRealCv() {
        // Arrange: CV do AI bóc ra ghi "RESTful APIs" và "HTML/CSS" (số nhiều + viết gộp)
        givenCvSkills("RESTful APIs", "HTML/CSS", "Spring Boot");
        givenPositions(position(1L, "Frontend React Engineer", "HTML", "CSS", "REST API", "React"));

        // Act
        List<PositionRecommendationResponse> result = service.recommend(USER_ID, 10);

        // Assert: 3/4 khớp — "RESTful APIs" không còn bị báo thiếu "REST API"
        assertThat(result).hasSize(1);
        assertThat(result.get(0).getMatchedSkillCount()).isEqualTo(3);
        assertThat(result.get(0).getMatchPercentage()).isEqualTo(75);
        assertThat(result.get(0).getMatchedSkills()).containsExactly("CSS", "HTML", "REST API");
        assertThat(result.get(0).getMissingSkills()).containsExactly("React");
    }

    @Test
    void ranksByPercentageThenMatchedCountThenTitle() {
        // Arrange: 4 vị trí — A và C cùng khớp 4 kỹ năng nhưng C ít yêu cầu hơn (100% so với 67%),
        // B khớp 1, D không khớp gì
        givenCvSkills("Java", "Docker", "MySQL", "React");
        givenPositions(
                position(1L, "A Backend", "Java", "Docker", "MySQL", "React", "Kafka", "Redis"),
                position(2L, "B Frontend", "JavaScript", "React", "TypeScript", "CSS"),
                position(3L, "C Fullstack", "Java", "Docker", "MySQL", "React"),
                position(4L, "D Cobol", "Cobol", "JCL"));

        // Act
        List<PositionRecommendationResponse> result = service.recommend(USER_ID, 10);

        // Assert: C trước A (cùng 4 kỹ năng nhưng % cao hơn), rồi B; D bị loại vì không khớp
        assertThat(result).extracting(PositionRecommendationResponse::getTitle)
                .containsExactly("C Fullstack", "A Backend", "B Frontend");
        assertThat(result).extracting(PositionRecommendationResponse::getMatchedSkillCount)
                .containsExactly(4, 4, 1);
    }

    @Test
    void ranksHigherPercentageBeforeMoreMatchedSkills() {
        // Arrange: CV khớp 6/10 kỹ năng của vị trí rộng (60%) và 2/2 của vị trí hẹp (100%)
        givenCvSkills("Java", "Docker", "MySQL", "React", "Redis", "Kafka");
        givenPositions(
                position(1L, "Broad Backend", "Java", "Docker", "MySQL", "React", "Redis", "Kafka",
                        "Kubernetes", "Terraform", "AWS", "GraphQL"),
                position(2L, "Narrow Backend", "Java", "Docker"));

        // Act
        List<PositionRecommendationResponse> result = service.recommend(USER_ID, 10);

        // Assert: độ phủ quyết định thứ tự — 100% đứng trước 60% dù khớp ít kỹ năng hơn
        assertThat(result).extracting(PositionRecommendationResponse::getTitle)
                .containsExactly("Narrow Backend", "Broad Backend");
        assertThat(result).extracting(PositionRecommendationResponse::getMatchPercentage)
                .containsExactly(100, 60);
    }

    @Test
    void countsDuplicateRequiredSkillsOnce() {
        // Arrange: vị trí khai báo "REST API" và "RESTful APIs" — sau chuẩn hoá là cùng một kỹ năng
        givenCvSkills("REST API", "Java");
        givenPositions(position(1L, "Backend Developer", "Java", "REST API", "RESTful APIs"));

        // Act
        List<PositionRecommendationResponse> result = service.recommend(USER_ID, 10);

        // Assert: chỉ tính 1 kỹ năng REST — khớp 2/2 = 100% thay vì 2/3 = 67%
        assertThat(result).hasSize(1);
        assertThat(result.get(0).getRequiredSkillCount()).isEqualTo(2);
        assertThat(result.get(0).getMatchedSkillCount()).isEqualTo(2);
        assertThat(result.get(0).getMatchPercentage()).isEqualTo(100);
    }

    @Test
    void matchesConcreteDatabaseAgainstSqlRequirement() {
        // Arrange: CV ghi "MySQL", vị trí chỉ yêu cầu kỹ năng chung "SQL"
        givenCvSkills("MySQL");
        givenPositions(position(1L, "Data Analyst", "SQL", "Excel"));

        // Act
        List<PositionRecommendationResponse> result = service.recommend(USER_ID, 10);

        // Assert: MySQL suy ra SQL nên vị trí vào danh sách với 1/2 = 50%
        assertThat(result).extracting(PositionRecommendationResponse::getTitle)
                .containsExactly("Data Analyst");
        assertThat(result.get(0).getMatchedSkills()).containsExactly("SQL");
        assertThat(result.get(0).getMatchPercentage()).isEqualTo(50);
    }

    @Test
    void doesNotInferFrameworkFromLanguageNorDownward() {
        // Arrange: CV ghi "Java" và "Spring"; vị trí yêu cầu "Java" + "Spring Boot"
        givenCvSkills("Java", "Spring");
        givenPositions(position(1L, "Backend Developer", "Java", "Spring Boot"));

        // Act
        List<PositionRecommendationResponse> result = service.recommend(USER_ID, 10);

        // Assert: chỉ Java khớp (1/2 = 50%) — không suy diễn Java -> Spring Boot, không đảo Spring -> Spring Boot
        assertThat(result.get(0).getMatchedSkills()).containsExactly("Java");
        assertThat(result.get(0).getMissingSkills()).containsExactly("Spring Boot");
        assertThat(result.get(0).getMatchPercentage()).isEqualTo(50);
    }

    @Test
    void excludesPositionsWithoutAnyMatchedSkill() {
        // Arrange: CV chỉ có Java; 1 vị trí khớp, 1 vị trí chỉ yêu cầu Python/SQL
        givenCvSkills("Java");
        givenPositions(
                position(1L, "Backend Java Engineer", "Java", "Spring Boot"),
                position(2L, "Data Engineer", "Python", "SQL"));

        // Act
        List<PositionRecommendationResponse> result = service.recommend(USER_ID, 10);

        // Assert: vị trí 0 kỹ năng khớp không được trả về (không gợi ý "rác")
        assertThat(result).extracting(PositionRecommendationResponse::getTitle)
                .containsExactly("Backend Java Engineer");
    }

    @Test
    void appliesLimitToRankedResults() {
        // Arrange: 3 vị trí cùng khớp 2 kỹ năng, limit = 2
        givenCvSkills("Java", "Docker");
        givenPositions(
                position(1L, "Position A", "Java", "Docker"),
                position(2L, "Position B", "Java", "Docker"),
                position(3L, "Position C", "Java", "Docker"));

        // Act
        List<PositionRecommendationResponse> result = service.recommend(USER_ID, 2);

        // Assert: cắt sau khi xếp hạng (top N), không cắt trước khi tính điểm
        assertThat(result).hasSize(2);
    }

    @Test
    void returnsEmptyListWhenUserHasNoCv() {
        // Arrange: user chưa upload CV
        when(userCvRepository.findTopByUserIdOrderByUpdatedAtDesc(USER_ID)).thenReturn(Optional.empty());

        // Act & Assert: trả danh sách rỗng thay vì lỗi (FE hiển thị "chưa có CV")
        assertThat(service.recommend(USER_ID, 10)).isEmpty();

        // Assert: không đọc catalog/kỹ năng khi không có CV — thoát sớm
        verifyNoInteractions(positionCatalogRepository, userSkillRepository);
    }

    @Test
    void matchPositionReturnsFullBreakdownWithoutCv() {
        // Arrange: xem chi tiết 1 vị trí nhưng user chưa có CV
        PositionCatalog position = position(5L, "DevOps Engineer", "Docker", "Kubernetes", "AWS");
        when(positionCatalogRepository.findActiveWithSkillsById(5L)).thenReturn(Optional.of(position));
        when(userCvRepository.findTopByUserIdOrderByUpdatedAtDesc(USER_ID)).thenReturn(Optional.empty());

        // Act
        PositionRecommendationResponse match = service.matchPosition(USER_ID, 5L);

        // Assert: vẫn trả breakdown đầy đủ — 0 khớp, 0%, và liệt kê toàn bộ kỹ năng còn thiếu
        assertThat(match.getTitle()).isEqualTo("DevOps Engineer");
        assertThat(match.getMatchedSkillCount()).isZero();
        assertThat(match.getMatchPercentage()).isZero();
        assertThat(match.getMissingSkills()).containsExactly("AWS", "Docker", "Kubernetes");
    }

    @Test
    void matchPositionRejectsUnknownId() {
        // Arrange: id không tồn tại hoặc vị trí đã bị ẩn (query chỉ lấy active)
        when(positionCatalogRepository.findActiveWithSkillsById(99L)).thenReturn(Optional.empty());

        // Act & Assert: 404 để FE điều hướng về danh sách thay vì hiện trang trắng
        assertThatThrownBy(() -> service.matchPosition(USER_ID, 99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Vị trí không tồn tại");
    }

    /** Stub CV hiện tại + danh sách kỹ năng của CV đó (service đọc kỹ năng qua userSkillRepository). */
    private void givenCvSkills(String... skillNames) {
        givenCv(null, skillNames);
    }

    /** Stub CV có cấp bậc mục tiêu + danh sách kỹ năng. */
    private void givenCv(String targetLevel, String... skillNames) {
        UserCv cv = UserCv.builder().id(CV_ID).targetLevel(targetLevel).build();
        when(userCvRepository.findTopByUserIdOrderByUpdatedAtDesc(USER_ID)).thenReturn(Optional.of(cv));
        when(userSkillRepository.findByCvId(CV_ID)).thenReturn(Arrays.stream(skillNames)
                .map(name -> UserSkill.builder().cv(cv).skillName(name).build())
                .toList());
    }

    /** Stub user chưa có CV — ảnh chụp thị trường vẫn phải trả về, chỉ là không đánh dấu kỹ năng nào. */
    private void givenNoCv() {
        when(userCvRepository.findTopByUserIdOrderByUpdatedAtDesc(USER_ID)).thenReturn(Optional.empty());
    }

    @Test
    void leavesLevelGapNullWhenUserHasNoTargetLevel() {
        // Arrange: CV chưa chọn cấp bậc mục tiêu
        givenCvSkills("Java");
        givenPositions(positionWithLevel(1L, "Senior Backend", "SENIOR", "Java"));

        // Act
        List<PositionRecommendationResponse> result = service.recommend(USER_ID, 10);

        // Assert: không so sánh được thì để null thay vì mặc định 0 (0 sẽ che mất lệch level)
        assertThat(result.get(0).getLevelGap()).isNull();
        assertThat(result.get(0).getTargetLevel()).isNull();
    }

    @Test
    void reportsLevelGapAgainstUserTargetLevel() {
        // Arrange: mục tiêu MIDDLE, ba vị trí cùng khớp Java nhưng khác cấp bậc
        givenCv("MIDDLE", "Java");
        givenPositions(
                positionWithLevel(1L, "Junior Backend", "JUNIOR", "Java"),
                positionWithLevel(2L, "Mid Backend", "MID", "Java"),
                positionWithLevel(3L, "Senior Backend", "SENIOR", "Java"));

        // Act
        List<PositionRecommendationResponse> result = service.recommend(USER_ID, 10);

        // Assert: cùng 100% nên xếp theo title; gap = hạng vị trí - hạng mục tiêu
        assertThat(result)
                .extracting(PositionRecommendationResponse::getTitle, PositionRecommendationResponse::getLevelGap)
                .containsExactly(tuple("Junior Backend", -1), tuple("Mid Backend", 0), tuple("Senior Backend", 1));
        assertThat(result).allSatisfy(item -> assertThat(item.getTargetLevel()).isEqualTo("MIDDLE"));
    }

    @Test
    void marketSnapshotCountsDemandPerActivePositionAndSortsByDemand() {
        // Arrange: 3 vị trí có kỹ năng + 1 vị trí khai rỗng; user chưa có CV
        givenPositions(
                position(1L, "Backend", "Java", "Docker"),
                position(2L, "Platform", "Java", "Kubernetes"),
                position(3L, "DevOps", "Docker"),
                position(4L, "Empty", new String[0]));
        givenNoCv();

        // Act
        MarketSnapshotResponse snapshot = service.marketSnapshot(USER_ID, 20);

        // Assert: vị trí không khai kỹ năng không vào mẫu số
        assertThat(snapshot.getPositionCount()).isEqualTo(3);
        assertThat(snapshot.getDemandedSkillCount()).isEqualTo(3);

        // Assert: cùng 67% nên xếp theo tên; Java/Docker đứng trước Kubernetes
        assertThat(snapshot.getSkills())
                .extracting(MarketSnapshotResponse.SkillDemand::getSkillName,
                        MarketSnapshotResponse.SkillDemand::getPositionCount,
                        MarketSnapshotResponse.SkillDemand::getDemandPercentage)
                .containsExactly(tuple("Docker", 2, 67), tuple("Java", 2, 67), tuple("Kubernetes", 1, 33));

        // Assert: chưa có CV thì không có kỹ năng nào được đánh dấu đã có
        assertThat(snapshot.getCvSkillCount()).isZero();
        assertThat(snapshot.getMissingSkillCount()).isEqualTo(3);
        assertThat(snapshot.getSkills()).allSatisfy(item -> assertThat(item.isCoveredByCv()).isFalse());
    }

    @Test
    void marketSnapshotMarksCvCoverageWithImpliedGeneralSkill() {
        // Arrange: CV chỉ ghi "MySQL", catalog yêu cầu "SQL" + "Docker"
        givenCvSkills("MySQL");
        givenPositions(
                position(1L, "Data Engineer", "SQL", "Docker"),
                position(2L, "Analyst", "SQL"));

        // Act
        MarketSnapshotResponse snapshot = service.marketSnapshot(USER_ID, 20);

        // Assert: MySQL phủ được yêu cầu SQL qua quan hệ suy diễn một chiều phía CV
        assertThat(snapshot.getSkills())
                .extracting(MarketSnapshotResponse.SkillDemand::getSkillName,
                        MarketSnapshotResponse.SkillDemand::isCoveredByCv)
                .containsExactly(tuple("SQL", true), tuple("Docker", false));

        // Assert: cvSkillCount đếm khóa đã mở rộng (mysql + sql), không phải số dòng user_skill
        assertThat(snapshot.getCvSkillCount()).isEqualTo(2);
        assertThat(snapshot.getCoveredSkillCount()).isEqualTo(1);
        assertThat(snapshot.getMissingSkillCount()).isEqualTo(1);
    }

    @Test
    void marketSnapshotCountsDuplicateSkillNamesOncePerPosition() {
        // Arrange: một vị trí khai cùng kỹ năng bằng hai tên khác nhau
        givenPositions(position(1L, "Backend", "REST API", "RESTful APIs"));
        givenNoCv();

        // Act
        MarketSnapshotResponse snapshot = service.marketSnapshot(USER_ID, 20);

        // Assert: gộp về một dòng, mỗi vị trí đếm một lần; tên hiển thị chọn theo thứ tự chữ cái
        assertThat(snapshot.getDemandedSkillCount()).isEqualTo(1);
        assertThat(snapshot.getSkills())
                .extracting(MarketSnapshotResponse.SkillDemand::getSkillName,
                        MarketSnapshotResponse.SkillDemand::getPositionCount)
                .containsExactly(tuple("REST API", 1));
    }

    @Test
    void marketSnapshotLimitsListButKeepsFullTotals() {
        // Arrange: 3 kỹ năng khác nhau, limit = 1
        givenPositions(position(1L, "Backend", "Java", "Docker", "Redis"));
        givenNoCv();

        // Act
        MarketSnapshotResponse snapshot = service.marketSnapshot(USER_ID, 1);

        // Assert: danh sách bị cắt nhưng tổng số vẫn tính trên toàn catalog
        assertThat(snapshot.getSkills()).hasSize(1);
        assertThat(snapshot.getDemandedSkillCount()).isEqualTo(3);
        assertThat(snapshot.getMissingSkillCount()).isEqualTo(3);
    }

    /** Stub danh sách vị trí active mà service sẽ xếp hạng. */
    @SafeVarargs
    private void givenPositions(PositionCatalog... positions) {
        when(positionCatalogRepository.findActiveWithSkills()).thenReturn(List.of(positions));
    }

    /** Dựng PositionCatalog kèm kỹ năng đã chuẩn hoá skill_key (giống dữ liệu seed trong DB). */
    private PositionCatalog position(Long id, String title, String... requiredSkills) {
        return positionWithLevel(id, title, "MID", requiredSkills);
    }

    /**
     * Dựng PositionCatalog với cấp bậc chỉ định (catalog seed dùng MID/SENIOR). Đặt tên riêng thay vì
     * overload {@code position(...)} để không nhập nhằng với biến thiên kỹ năng của helper kia.
     */
    private PositionCatalog positionWithLevel(Long id, String title, String level, String... requiredSkills) {
        PositionCatalog position = PositionCatalog.builder()
                .id(id)
                .title(title)
                .slug(title.toLowerCase().replace(' ', '-'))
                .level(level)
                .description(title + " description")
                .active(true)
                .build();
        for (String skill : requiredSkills) {
            position.addRequiredSkill(skill, SkillMatcher.normalize(skill));
        }
        return position;
    }
}

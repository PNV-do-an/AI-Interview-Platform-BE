package com.aiinterview.platform.service.job.impl;

import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.common.util.LevelRank;
import com.aiinterview.platform.common.util.SkillMatcher;
import com.aiinterview.platform.model.dto.response.MarketSnapshotResponse;
import com.aiinterview.platform.model.dto.response.PositionRecommendationResponse;
import com.aiinterview.platform.model.entity.PositionCatalog;
import com.aiinterview.platform.model.entity.PositionRequiredSkill;
import com.aiinterview.platform.model.repository.PositionCatalogRepository;
import com.aiinterview.platform.model.repository.UserCvRepository;
import com.aiinterview.platform.model.repository.UserSkillRepository;
import com.aiinterview.platform.service.job.PositionRecommendationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class PositionRecommendationServiceImpl implements PositionRecommendationService {

    private final PositionCatalogRepository positionCatalogRepository;
    private final UserCvRepository userCvRepository;
    private final UserSkillRepository userSkillRepository;

    @Override
    @Transactional(readOnly = true)
    public List<PositionRecommendationResponse> recommend(Long userId, int limit) {
        CvProfile profile = loadCvProfile(userId);
        Set<String> cvSkillKeys = profile.skillKeys();
        if (cvSkillKeys.isEmpty()) {
            log.info("position recommendation skipped: user={} has no CV skills", userId);
            return List.of();
        }

        List<PositionRecommendationResponse> ranked = positionCatalogRepository.findActiveWithSkills().stream()
                .map(position -> toResponse(position, profile))
                .filter(result -> result.getMatchedSkillCount() > 0)
                // Độ phủ quyết định thứ tự: 2/2 (100%) phù hợp hơn 6/10 (60%) dù khớp ít kỹ năng hơn.
                // Đếm tuyệt đối chỉ dùng khi phần trăm bằng nhau — nếu xếp theo số khớp trước, vị trí
                // khai báo càng nhiều kỹ năng càng dễ đứng đầu dù người dùng thiếu phần lớn yêu cầu.
                .sorted(Comparator
                        .comparingInt(PositionRecommendationResponse::getMatchPercentage).reversed()
                        .thenComparing(Comparator
                                .comparingInt(PositionRecommendationResponse::getMatchedSkillCount).reversed())
                        .thenComparing(PositionRecommendationResponse::getTitle))
                .limit(Math.max(1, limit))
                .toList();

        log.info("position recommendation user={} cvSkills={} matched={}",
                userId, cvSkillKeys.size(), ranked.size());
        return ranked;
    }

    @Override
    @Transactional(readOnly = true)
    public PositionRecommendationResponse matchPosition(Long userId, Long positionId) {
        PositionCatalog position = positionCatalogRepository.findActiveWithSkillsById(positionId)
                .orElseThrow(() -> new ResourceNotFoundException("Vị trí không tồn tại"));
        return toResponse(position, loadCvProfile(userId));
    }

    @Override
    @Transactional(readOnly = true)
    public MarketSnapshotResponse marketSnapshot(Long userId, int limit) {
        CvProfile profile = loadCvProfile(userId);

        // Gom nhu cầu theo khóa chuẩn hóa: cùng một kỹ năng khai bằng tên khác nhau ở nhiều vị trí
        // ("REST API"/"RESTful APIs") phải về cùng một dòng, và mỗi vị trí chỉ đếm một lần.
        Map<String, SkillDemandAggregate> demandByKey = new LinkedHashMap<>();
        int positionsWithSkills = 0;
        for (PositionCatalog position : positionCatalogRepository.findActiveWithSkills()) {
            Set<String> countedKeys = new LinkedHashSet<>();
            for (PositionRequiredSkill required : position.getRequiredSkills()) {
                String key = skillKeyOf(required);
                if (key.isEmpty() || !countedKeys.add(key)) {
                    continue;
                }
                demandByKey.computeIfAbsent(key, SkillDemandAggregate::new).add(required.getSkillName());
            }
            if (!countedKeys.isEmpty()) {
                positionsWithSkills++;
            }
        }

        List<MarketSnapshotResponse.SkillDemand> demand = new ArrayList<>(demandByKey.size());
        int covered = 0;
        for (SkillDemandAggregate aggregate : demandByKey.values()) {
            boolean coveredByCv = SkillMatcher.matches(
                    profile.skillKeys(), aggregate.key, aggregate.displayName());
            if (coveredByCv) {
                covered++;
            }
            demand.add(MarketSnapshotResponse.SkillDemand.builder()
                    .skillKey(aggregate.key)
                    .skillName(aggregate.displayName())
                    .positionCount(aggregate.positionCount)
                    .demandPercentage(percentage(aggregate.positionCount, positionsWithSkills))
                    .coveredByCv(coveredByCv)
                    .build());
        }

        int total = demand.size();
        demand.sort(Comparator
                .comparingInt(MarketSnapshotResponse.SkillDemand::getPositionCount).reversed()
                .thenComparing(MarketSnapshotResponse.SkillDemand::getSkillName, String.CASE_INSENSITIVE_ORDER));

        log.info("market snapshot user={} positions={} demandKeys={} covered={}",
                userId, positionsWithSkills, total, covered);
        return MarketSnapshotResponse.builder()
                .positionCount(positionsWithSkills)
                .demandedSkillCount(total)
                .cvSkillCount(profile.skillKeys().size())
                .coveredSkillCount(covered)
                .missingSkillCount(total - covered)
                .skills(demand.stream().limit(Math.max(1, limit)).toList())
                .build();
    }

    /**
     * Hồ sơ dùng để chấm điểm của CV mới nhất: tập khóa kỹ năng đã mở rộng ("RESTful APIs" -> rest api,
     * "HTML/CSS" -> html + css, "MySQL" -> sql qua {@link SkillMatcher#cvKeys(String)}) và cấp bậc mục
     * tiêu. Đọc một lần cho cả danh sách thay vì đọc lại cho từng vị trí.
     */
    private CvProfile loadCvProfile(Long userId) {
        return userCvRepository.findTopByUserIdOrderByUpdatedAtDesc(userId)
                .map(cv -> new CvProfile(
                        userSkillRepository.findByCvId(cv.getId()).stream()
                                .flatMap(skill -> SkillMatcher.cvKeys(skill.getSkillName()).stream())
                                .collect(Collectors.toCollection(LinkedHashSet::new)),
                        cv.getTargetLevel()))
                .orElseGet(() -> new CvProfile(Set.of(), null));
    }

    /** Dữ liệu CV cần cho việc chấm điểm một danh sách vị trí. */
    private record CvProfile(Set<String> skillKeys, String targetLevel) {
    }

    private PositionRecommendationResponse toResponse(PositionCatalog position, CvProfile profile) {
        Set<String> cvSkillKeys = profile.skillKeys();
        List<String> matched = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        // Cùng một kỹ năng có thể được khai báo hai lần bằng tên khác nhau ("REST API"/"RESTful APIs");
        // đếm theo key chuẩn hoá để không làm phồng requiredSkillCount và làm sai phần trăm.
        Set<String> countedKeys = new LinkedHashSet<>();
        for (PositionRequiredSkill required : position.getRequiredSkills()) {
            if (!countedKeys.add(skillKeyOf(required))) {
                continue;
            }
            // skill_key là khóa đã chuẩn hóa lúc ghi; skill_name là fallback cho dữ liệu cũ.
            if (SkillMatcher.matches(cvSkillKeys, required.getSkillKey(), required.getSkillName())) {
                matched.add(required.getSkillName());
            } else {
                missing.add(required.getSkillName());
            }
        }
        matched.sort(String.CASE_INSENSITIVE_ORDER);
        missing.sort(String.CASE_INSENSITIVE_ORDER);

        int requiredCount = matched.size() + missing.size();
        int percentage = requiredCount == 0 ? 0 : (int) Math.round(matched.size() * 100.0 / requiredCount);

        return PositionRecommendationResponse.builder()
                .positionId(position.getId())
                .title(position.getTitle())
                .slug(position.getSlug())
                .level(position.getLevel())
                .targetLevel(profile.targetLevel())
                .levelGap(LevelRank.gap(position.getLevel(), profile.targetLevel()))
                .description(position.getDescription())
                .requiredSkillCount(requiredCount)
                .matchedSkillCount(matched.size())
                .matchPercentage(percentage)
                .matchedSkills(matched)
                .missingSkills(missing)
                .build();
    }

    /** Khóa dùng để loại trùng: ưu tiên skill_key đã lưu, rơi về skill_name cho dữ liệu cũ. */
    private String skillKeyOf(PositionRequiredSkill required) {
        String raw = required.getSkillKey() == null || required.getSkillKey().isBlank()
                ? required.getSkillName()
                : required.getSkillKey();
        return SkillMatcher.normalize(raw);
    }

    /** Phần trăm làm tròn, trả 0 khi mẫu số rỗng thay vì chia cho 0. */
    private static int percentage(int count, int total) {
        return total == 0 ? 0 : (int) Math.round(count * 100.0 / total);
    }

    /**
     * Cộng dồn nhu cầu của một khóa kỹ năng. Tên hiển thị chọn theo thứ tự chữ cái thay vì "gặp
     * trước lấy trước" để kết quả không phụ thuộc thứ tự bản ghi trong DB (truy vấn không order by).
     */
    private static final class SkillDemandAggregate {

        private final String key;
        private String name;
        private int positionCount;

        private SkillDemandAggregate(String key) {
            this.key = key;
        }

        private void add(String candidateName) {
            positionCount++;
            if (candidateName == null || candidateName.isBlank()) {
                return;
            }
            if (name == null || candidateName.compareToIgnoreCase(name) < 0) {
                name = candidateName;
            }
        }

        private String displayName() {
            return name == null ? key : name;
        }
    }
}

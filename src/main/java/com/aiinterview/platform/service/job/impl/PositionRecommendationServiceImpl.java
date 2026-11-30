package com.aiinterview.platform.service.job.impl;

import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.common.util.LevelRank;
import com.aiinterview.platform.common.util.SkillMatcher;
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
import java.util.LinkedHashSet;
import java.util.List;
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
}

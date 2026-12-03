package com.aiinterview.platform.service.admin.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.common.util.SkillMatcher;
import com.aiinterview.platform.model.dto.request.PositionRequest;
import com.aiinterview.platform.model.dto.response.AdminPositionResponse;
import com.aiinterview.platform.model.entity.PositionCatalog;
import com.aiinterview.platform.model.entity.PositionRequiredSkill;
import com.aiinterview.platform.model.repository.PositionCatalogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Phần đọc/ghi DB của danh mục vị trí, tách thành bean riêng để transaction chỉ bao
 * quanh thao tác DB ngắn — không bao giờ bao quanh lời gọi AI trích xuất kỹ năng
 * (AC-RESERVE-05 / INV-7).
 *
 * <p>{@link AdminPositionServiceImpl} gọi các method ở đây sau khi đã resolve xong
 * danh sách kỹ năng (có thể phải gọi AI trước đó, ngoài transaction).</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AdminPositionPersistService {

    static final String SKILLS_REQUIRED_MESSAGE =
            "Cần danh sách kỹ năng hoặc JD để AI trích xuất kỹ năng yêu cầu của vị trí";

    private static final int MAX_SLUG_LENGTH = 110;

    private final PositionCatalogRepository positionCatalogRepository;

    @Transactional(readOnly = true)
    public Page<AdminPositionResponse> getPositions(int page, int size, String search, Boolean active) {
        Pageable pageable = PageRequest.of(
                Math.max(0, page),
                Math.max(1, Math.min(size, 100)),
                Sort.by(Sort.Direction.DESC, "createdAt"));
        String searchParam = search == null || search.isBlank() ? null : search.trim();
        return positionCatalogRepository.search(searchParam, active, pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public AdminPositionResponse getPosition(Long id) {
        return toResponse(findOrThrow(id));
    }

    @Transactional
    public AdminPositionResponse create(PositionRequest request, List<String> skillNames) {
        if (skillNames == null || skillNames.isEmpty()) {
            throw new BadRequestException(SKILLS_REQUIRED_MESSAGE);
        }
        PositionCatalog position = PositionCatalog.builder()
                .title(request.getTitle().trim())
                .slug(uniqueSlug(request.getTitle(), null))
                .level(trimToNull(request.getLevel()))
                .description(trimToNull(request.getDescription()))
                .jdText(trimToNull(request.getJdText()))
                .active(true)
                .build();
        applySkills(position, skillNames);
        AdminPositionResponse response = toResponse(positionCatalogRepository.save(position));
        log.info("admin created position id={} title='{}' skills={}",
                response.getId(), response.getTitle(), response.getRequiredSkills().size());
        return response;
    }

    /**
     * @param skillNames {@code null} nghĩa là admin không gửi skills lẫn JD ⇒ giữ nguyên
     *                   kỹ năng hiện có (đọc trong transaction để tránh lazy-load ngoài tx)
     */
    @Transactional
    public AdminPositionResponse update(Long id, PositionRequest request, List<String> skillNames) {
        PositionCatalog position = findOrThrow(id);
        List<String> effectiveSkills = skillNames != null
                ? skillNames
                : position.getRequiredSkills().stream().map(PositionRequiredSkill::getSkillName).toList();
        if (effectiveSkills.isEmpty()) {
            throw new BadRequestException(SKILLS_REQUIRED_MESSAGE);
        }

        position.setTitle(request.getTitle().trim());
        position.setSlug(uniqueSlug(request.getTitle(), position.getId()));
        position.setLevel(trimToNull(request.getLevel()));
        position.setDescription(trimToNull(request.getDescription()));
        position.setJdText(trimToNull(request.getJdText()));
        applySkills(position, effectiveSkills);

        AdminPositionResponse response = toResponse(positionCatalogRepository.save(position));
        log.info("admin updated position id={} title='{}' skills={}",
                response.getId(), response.getTitle(), response.getRequiredSkills().size());
        return response;
    }

    @Transactional
    public AdminPositionResponse changeStatus(Long id, boolean active) {
        PositionCatalog position = findOrThrow(id);
        position.setActive(active);
        AdminPositionResponse response = toResponse(positionCatalogRepository.save(position));
        log.info("admin changed position id={} active={}", id, active);
        return response;
    }

    /** Chi xoa ky nang khong con, giu nguyen row cu de tranh dung do unique (position_id, skill_key). */
    private void applySkills(PositionCatalog position, List<String> skillNames) {
        Map<String, String> desired = new LinkedHashMap<>();
        for (String name : skillNames) {
            desired.putIfAbsent(SkillMatcher.normalize(name), name);
        }

        position.getRequiredSkills().removeIf(skill -> !desired.containsKey(skill.getSkillKey()));
        Set<String> existingKeys = position.getRequiredSkills().stream()
                .map(PositionRequiredSkill::getSkillKey)
                .collect(Collectors.toSet());
        for (Map.Entry<String, String> entry : desired.entrySet()) {
            if (!existingKeys.contains(entry.getKey())) {
                position.addRequiredSkill(entry.getValue(), entry.getKey());
            }
        }
    }

    private String uniqueSlug(String title, Long excludeId) {
        String base = slugify(title);
        String candidate = base;
        int suffix = 2;
        while (existsSlug(candidate, excludeId)) {
            candidate = base + "-" + suffix++;
        }
        return candidate;
    }

    private boolean existsSlug(String slug, Long excludeId) {
        return excludeId == null
                ? positionCatalogRepository.existsBySlug(slug)
                : positionCatalogRepository.existsBySlugAndIdNot(slug, excludeId);
    }

    private String slugify(String title) {
        String slug = title.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-+|-+$)", "");
        if (slug.isBlank()) {
            slug = "position";
        }
        return slug.length() > MAX_SLUG_LENGTH ? slug.substring(0, MAX_SLUG_LENGTH) : slug;
    }

    private PositionCatalog findOrThrow(Long id) {
        return positionCatalogRepository.findWithSkillsById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Vị trí không tồn tại"));
    }

    private AdminPositionResponse toResponse(PositionCatalog position) {
        return AdminPositionResponse.builder()
                .id(position.getId())
                .title(position.getTitle())
                .slug(position.getSlug())
                .level(position.getLevel())
                .description(position.getDescription())
                .jdText(position.getJdText())
                .active(position.getActive())
                .requiredSkills(position.getRequiredSkills().stream()
                        .map(PositionRequiredSkill::getSkillName)
                        .toList())
                .createdAt(position.getCreatedAt())
                .updatedAt(position.getUpdatedAt())
                .build();
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}

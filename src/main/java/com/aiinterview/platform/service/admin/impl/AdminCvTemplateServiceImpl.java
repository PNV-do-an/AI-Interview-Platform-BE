package com.aiinterview.platform.service.admin.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.model.dto.request.CvTemplateRequest;
import com.aiinterview.platform.model.dto.response.CvTemplateResponse;
import com.aiinterview.platform.model.entity.CvTemplate;
import com.aiinterview.platform.model.repository.CvTemplateRepository;
import com.aiinterview.platform.model.repository.GeneratedCvRepository;
import com.aiinterview.platform.service.admin.AdminCvTemplateService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class AdminCvTemplateServiceImpl implements AdminCvTemplateService {

    private static final Set<String> LAYOUT_KEYS = Set.of("classic", "modern", "minimal", "editorial", "sidebar", "executive");
    private static final int MAX_ID_LENGTH = 50;

    private final CvTemplateRepository cvTemplateRepository;
    private final GeneratedCvRepository generatedCvRepository;

    @Override
    @Transactional(readOnly = true)
    public List<CvTemplateResponse> list(String search, Boolean active) {
        String keyword = search == null || search.isBlank() ? null : search.trim().toLowerCase(Locale.ROOT);
        return cvTemplateRepository.findAllByOrderBySortOrderAscNameAsc().stream()
                .filter(t -> active == null || active.equals(t.getActive()))
                .filter(t -> keyword == null
                        || contains(t.getId(), keyword)
                        || contains(t.getName(), keyword)
                        || contains(t.getDescription(), keyword))
                .map(this::toResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public CvTemplateResponse get(String id) {
        return toResponse(findOrThrow(id));
    }

    @Override
    @Transactional
    public CvTemplateResponse create(CvTemplateRequest request) {
        String id = normalizeId(request.getId(), request.getName());
        if (cvTemplateRepository.existsById(id)) {
            throw new BadRequestException("Mã template đã tồn tại");
        }
        validateLayout(request.getLayoutKey());

        CvTemplate template = CvTemplate.builder()
                .id(id)
                .name(request.getName().trim())
                .description(trimToNull(request.getDescription()))
                .layoutKey(request.getLayoutKey().trim().toLowerCase(Locale.ROOT))
                .active(request.getActive() == null || request.getActive())
                .sortOrder(request.getSortOrder() == null ? 0 : request.getSortOrder())
                .build();
        CvTemplateResponse response = toResponse(cvTemplateRepository.save(template));
        log.info("admin created cv template id={} layout={}", response.getId(), response.getLayoutKey());
        return response;
    }

    @Override
    @Transactional
    public CvTemplateResponse update(String id, CvTemplateRequest request) {
        CvTemplate template = findOrThrow(id);
        validateLayout(request.getLayoutKey());

        template.setName(request.getName().trim());
        template.setDescription(trimToNull(request.getDescription()));
        template.setLayoutKey(request.getLayoutKey().trim().toLowerCase(Locale.ROOT));
        if (request.getActive() != null) {
            template.setActive(request.getActive());
        }
        if (request.getSortOrder() != null) {
            template.setSortOrder(request.getSortOrder());
        }
        CvTemplateResponse response = toResponse(cvTemplateRepository.save(template));
        log.info("admin updated cv template id={} layout={}", response.getId(), response.getLayoutKey());
        return response;
    }

    @Override
    @Transactional
    public CvTemplateResponse changeStatus(String id, boolean active) {
        CvTemplate template = findOrThrow(id);
        template.setActive(active);
        CvTemplateResponse response = toResponse(cvTemplateRepository.save(template));
        log.info("admin changed cv template id={} active={}", id, active);
        return response;
    }

    @Override
    @Transactional
    public void delete(String id) {
        CvTemplate template = findOrThrow(id);
        long used = generatedCvRepository.countByTemplateId(template.getId());
        if (used > 0) {
            throw new BadRequestException(
                    "Template đang được dùng bởi " + used + " CV. Hãy tắt template thay vì xóa.");
        }
        cvTemplateRepository.delete(template);
        log.info("admin deleted cv template id={}", id);
    }

    private CvTemplate findOrThrow(String id) {
        String key = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
        return cvTemplateRepository.findById(key)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy template CV"));
    }

    private String normalizeId(String rawId, String name) {
        String source = rawId == null || rawId.isBlank() ? name : rawId;
        String id = source == null ? "" : source.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-+|-+$)", "");
        if (id.isBlank()) {
            throw new BadRequestException("Mã template không được để trống");
        }
        if (id.length() > MAX_ID_LENGTH) {
            id = id.substring(0, MAX_ID_LENGTH).replaceAll("-+$", "");
        }
        return id;
    }

    private void validateLayout(String layoutKey) {
        if (layoutKey == null || layoutKey.isBlank()) {
            throw new BadRequestException("Layout không được để trống");
        }
        if (!LAYOUT_KEYS.contains(layoutKey.trim().toLowerCase(Locale.ROOT))) {
            throw new BadRequestException("Layout không hợp lệ. Chỉ nhận classic, modern, minimal, editorial, sidebar hoặc executive");
        }
    }

    private boolean contains(String value, String keyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(keyword);
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private CvTemplateResponse toResponse(CvTemplate template) {
        return CvTemplateResponse.builder()
                .id(template.getId())
                .name(template.getName())
                .description(template.getDescription())
                .layoutKey(template.getLayoutKey())
                .active(template.getActive())
                .sortOrder(template.getSortOrder())
                .createdAt(template.getCreatedAt())
                .updatedAt(template.getUpdatedAt())
                .build();
    }
}

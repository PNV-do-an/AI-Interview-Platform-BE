package com.aiinterview.platform.service.job.impl;

import com.aiinterview.platform.common.util.LevelRank;
import com.aiinterview.platform.model.dto.response.PositionOptionsResponse;
import com.aiinterview.platform.model.entity.PositionCatalog;
import com.aiinterview.platform.model.repository.PositionCatalogRepository;
import com.aiinterview.platform.service.job.PositionOptionService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Đọc danh mục vị trí đang hoạt động cho dropdown của STAFF.
 * Chỉ đọc catalog — kỹ năng yêu cầu không còn được dùng ở đây, bucket do STAFF nhập trên JD.
 */
@Service
@RequiredArgsConstructor
public class PositionOptionServiceImpl implements PositionOptionService {

    private static final int MAX_LIMIT = 50;

    private final PositionCatalogRepository positionCatalogRepository;

    @Override
    @Transactional(readOnly = true)
    public PositionOptionsResponse options(String query, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, MAX_LIMIT));
        String search = query == null || query.isBlank() ? null : query.trim();

        List<PositionOptionsResponse.Option> positions = positionCatalogRepository
                .search(search, true, PageRequest.of(0, safeLimit, Sort.by(Sort.Direction.ASC, "title")))
                .getContent().stream()
                .map(this::toOption)
                .toList();

        return PositionOptionsResponse.builder()
                .availableLevels(LevelRank.LABELS)
                .positions(positions)
                .build();
    }

    private PositionOptionsResponse.Option toOption(PositionCatalog position) {
        return PositionOptionsResponse.Option.builder()
                .positionId(position.getId())
                .name(position.getTitle())
                .key(position.getSlug())
                .level(position.getLevel())
                .build();
    }
}

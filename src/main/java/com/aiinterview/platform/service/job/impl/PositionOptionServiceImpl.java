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

    /** Chặn chuỗi tìm kiếm dài vô hạn: LIKE với hàng trăm ký tự chỉ tốn công DB mà không ai gõ thật. */
    private static final int MAX_QUERY_LENGTH = 100;

    private final PositionCatalogRepository positionCatalogRepository;

    @Override
    @Transactional(readOnly = true)
    public PositionOptionsResponse options(String query, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, MAX_LIMIT));
        String search = toSearchTerm(query);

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

    /**
     * Chuẩn hóa từ khóa cho dropdown: trim, cắt còn tối đa 100 ký tự và escape ký tự đại diện của
     * LIKE. Không escape thì {@code q=%} biến câu truy vấn thành quét toàn bảng còn {@code q=_} khớp
     * mọi tên một ký tự — kết quả sai và tốn tài nguyên.
     *
     * <p>Ký tự escape là {@code !} thay vì dấu gạch chéo ngược: JPQL coi gạch chéo ngược là ký tự
     * escape của chính chuỗi literal nên rất dễ sai giữa các DB. Câu truy vấn tương ứng khai báo
     * {@code escape '!'} ({@code PositionCatalogRepository.search}).</p>
     */
    private String toSearchTerm(String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        String trimmed = query.trim();
        if (trimmed.length() > MAX_QUERY_LENGTH) {
            trimmed = trimmed.substring(0, MAX_QUERY_LENGTH);
        }
        // Thứ tự bắt buộc: escape chính ký tự escape trước, nếu không "!%" sẽ bị nhân đôi sai.
        return trimmed.replace("!", "!!").replace("%", "!%").replace("_", "!_");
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

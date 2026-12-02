package com.aiinterview.platform.service.job.impl;

import com.aiinterview.platform.common.util.LevelRank;
import com.aiinterview.platform.model.dto.response.PositionOptionsResponse;
import com.aiinterview.platform.model.entity.PositionCatalog;
import com.aiinterview.platform.model.repository.PositionCatalogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Dropdown vị trí cho STAFF: chỉ đọc catalog đang hoạt động, trả level của đúng dòng catalog và danh
 * sách level hợp lệ một lần ở cấp response.
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>.</p>
 */
class PositionOptionServiceImplTest {

    private PositionOptionServiceImpl service;
    private PositionCatalogRepository positionCatalogRepository;

    @BeforeEach
    void setUp() {
        positionCatalogRepository = mock(PositionCatalogRepository.class);
        service = new PositionOptionServiceImpl(positionCatalogRepository);
    }

    @Test
    void optionsReturnsActivePositionsWithCatalogLevelAndLevelLabels() {
        // Arrange
        when(positionCatalogRepository.search(isNull(), eq(true), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(
                        PositionCatalog.builder()
                                .id(3L).title("Backend Developer").slug("backend-developer").level("MID")
                                .build())));

        // Act
        PositionOptionsResponse response = service.options(null, 20);

        // Assert: level lấy từ catalog, danh sách level hợp lệ trả ở cấp response
        assertThat(response.getPositions()).hasSize(1);
        PositionOptionsResponse.Option option = response.getPositions().get(0);
        assertThat(option.getPositionId()).isEqualTo(3L);
        assertThat(option.getName()).isEqualTo("Backend Developer");
        assertThat(option.getKey()).isEqualTo("backend-developer");
        assertThat(option.getLevel()).isEqualTo("MID");
        assertThat(response.getAvailableLevels()).isEqualTo(LevelRank.LABELS);
    }

    @Test
    void optionsClampsLimitAndSortsByTitle() {
        // Arrange
        when(positionCatalogRepository.search(isNull(), eq(true), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        // Act
        service.options("  ", 999);

        // Assert: limit bị chặn ở 50, từ khóa rỗng thành null (lấy hết) và sắp theo tên
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(positionCatalogRepository).search(isNull(), eq(true), captor.capture());
        Pageable pageable = captor.getValue();
        assertThat(pageable.getPageSize()).isEqualTo(50);
        assertThat(pageable.getSort().getOrderFor("title")).isNotNull();
        assertThat(pageable.getSort().getOrderFor("title").getDirection()).isEqualTo(Sort.Direction.ASC);
    }

    @Test
    void optionsPassesSearchTermAndMinimumLimit() {
        // Arrange
        when(positionCatalogRepository.search(eq("back"), eq(true), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        // Act
        service.options("back", 0);

        // Assert: limit nhỏ nhất là 1, từ khóa được trim
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(positionCatalogRepository).search(eq("back"), eq(true), captor.capture());
        assertThat(captor.getValue().getPageSize()).isEqualTo(1);
    }

    @Test
    void optionsEscapesLikeWildcardsInSearchTerm() {
        // Arrange: người dùng gõ đúng ký tự đại diện của LIKE — nếu không escape thì thành quét cả bảng
        when(positionCatalogRepository.search(eq("100!%!_done\\"), eq(true), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        // Act
        service.options("  100%_done\\  ", 20);

        // Assert: chỉ % và _ được escape bằng '!'; dấu \\ là ký tự thường khi dùng escape '!'
        verify(positionCatalogRepository).search(eq("100!%!_done\\"), eq(true), any(Pageable.class));
    }

    @Test
    void optionsTruncatesSearchTermTo100Characters() {
        // Arrange: chuỗi tìm kiếm dài bất thường (dán nhầm) không được đẩy nguyên vào LIKE
        String longQuery = "a".repeat(150);
        when(positionCatalogRepository.search(eq("a".repeat(100)), eq(true), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        // Act
        service.options(longQuery, 20);

        // Assert: chỉ 100 ký tự đầu được dùng làm từ khóa
        verify(positionCatalogRepository).search(eq("a".repeat(100)), eq(true), any(Pageable.class));
    }
}

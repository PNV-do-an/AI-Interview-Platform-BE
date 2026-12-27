package com.aiinterview.platform.service.admin.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.model.dto.request.CvTemplateRequest;
import com.aiinterview.platform.model.dto.response.CvTemplateResponse;
import com.aiinterview.platform.model.entity.CvTemplate;
import com.aiinterview.platform.model.repository.CvTemplateRepository;
import com.aiinterview.platform.model.repository.GeneratedCvRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminCvTemplateServiceImplTest {

    private CvTemplateRepository cvTemplateRepository;
    private GeneratedCvRepository generatedCvRepository;
    private AdminCvTemplateServiceImpl service;

    @BeforeEach
    void setUp() {
        cvTemplateRepository = mock(CvTemplateRepository.class);
        generatedCvRepository = mock(GeneratedCvRepository.class);
        service = new AdminCvTemplateServiceImpl(cvTemplateRepository, generatedCvRepository);
        when(cvTemplateRepository.save(any(CvTemplate.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private CvTemplateRequest request(String id, String name, String layout) {
        CvTemplateRequest request = new CvTemplateRequest();
        request.setId(id);
        request.setName(name);
        request.setLayoutKey(layout);
        return request;
    }

    @Test
    void create_normalizesIdAndDefaults() {
        CvTemplateResponse res = service.create(request("My Template", "My Template", "modern"));

        assertThat(res.getId()).isEqualTo("my-template");
        assertThat(res.getActive()).isTrue();
        assertThat(res.getSortOrder()).isZero();
        verify(cvTemplateRepository).save(any(CvTemplate.class));
    }

    @Test
    void create_duplicate_badRequest() {
        when(cvTemplateRepository.existsById("modern")).thenReturn(true);

        assertThatThrownBy(() -> service.create(request("modern", "Modern", "modern")))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Mã template đã tồn tại");
        verify(cvTemplateRepository, never()).save(any());
    }

    @Test
    void create_invalidLayout_badRequest() {
        assertThatThrownBy(() -> service.create(request("fancy", "Fancy", "fancy")))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Layout không hợp lệ");
    }

    @Test
    void create_acceptsNewCvLayouts() {
        for (String layout : List.of("editorial", "sidebar", "executive")) {
            CvTemplateResponse response = service.create(request(layout, layout, layout));
            assertThat(response.getLayoutKey()).isEqualTo(layout);
        }
    }

    @Test
    void update_changesFieldsButNotId() {
        CvTemplate template = CvTemplate.builder()
                .id("modern").name("Modern").layoutKey("modern").active(true).sortOrder(20).build();
        when(cvTemplateRepository.findById("modern")).thenReturn(Optional.of(template));

        CvTemplateRequest request = request("ignored", "Modern Pro", "minimal");
        request.setActive(false);
        request.setSortOrder(5);
        CvTemplateResponse res = service.update("modern", request);

        assertThat(res.getId()).isEqualTo("modern");
        assertThat(res.getName()).isEqualTo("Modern Pro");
        assertThat(res.getLayoutKey()).isEqualTo("minimal");
        assertThat(res.getActive()).isFalse();
        assertThat(res.getSortOrder()).isEqualTo(5);
    }

    @Test
    void delete_usedTemplate_badRequest() {
        CvTemplate template = CvTemplate.builder().id("modern").name("Modern").layoutKey("modern").build();
        when(cvTemplateRepository.findById("modern")).thenReturn(Optional.of(template));
        when(generatedCvRepository.countByTemplateId("modern")).thenReturn(3L);

        assertThatThrownBy(() -> service.delete("modern"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("3 CV");
        verify(cvTemplateRepository, never()).delete(any());
    }

    @Test
    void delete_unusedTemplate_removes() {
        CvTemplate template = CvTemplate.builder().id("modern").name("Modern").layoutKey("modern").build();
        when(cvTemplateRepository.findById("modern")).thenReturn(Optional.of(template));
        when(generatedCvRepository.countByTemplateId("modern")).thenReturn(0L);

        service.delete("modern");

        verify(cvTemplateRepository).delete(template);
    }

    @Test
    void list_filtersByActiveAndSearch() {
        CvTemplate modern = CvTemplate.builder().id("modern").name("Modern").layoutKey("modern")
                .active(true).sortOrder(20).build();
        CvTemplate classic = CvTemplate.builder().id("classic").name("Classic").layoutKey("classic")
                .active(false).sortOrder(10).build();
        when(cvTemplateRepository.findAllByOrderBySortOrderAscNameAsc()).thenReturn(List.of(classic, modern));

        assertThat(service.list(null, true)).extracting(CvTemplateResponse::getId).containsExactly("modern");
        assertThat(service.list("class", null)).extracting(CvTemplateResponse::getId).containsExactly("classic");
    }
}

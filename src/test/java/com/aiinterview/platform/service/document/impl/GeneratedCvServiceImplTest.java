package com.aiinterview.platform.service.document.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.model.dto.request.GeneratedCvGenerateRequest;
import com.aiinterview.platform.model.dto.response.GeneratedCvResponse;
import com.aiinterview.platform.model.entity.GeneratedCv;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.entity.UserCv;
import com.aiinterview.platform.model.enums.Role;
import com.aiinterview.platform.model.repository.CandidateProfileRepository;
import com.aiinterview.platform.model.repository.GeneratedCvRepository;
import com.aiinterview.platform.model.repository.JobDescriptionRepository;
import com.aiinterview.platform.model.repository.UserCvRepository;
import com.aiinterview.platform.model.repository.UserSkillRepository;
import com.aiinterview.platform.service.ai.CvAiEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GeneratedCvServiceImplTest {

    private GeneratedCvServiceImpl service;
    private GeneratedCvRepository generatedCvRepository;
    private UserCvRepository userCvRepository;
    private UserSkillRepository userSkillRepository;
    private JobDescriptionRepository jobRepository;
    private CandidateProfileRepository candidateProfileRepository;
    private CvAiEngine cvAiEngine;

    private User candidate;
    private User other;

    @BeforeEach
    void setUp() {
        generatedCvRepository = mock(GeneratedCvRepository.class);
        userCvRepository = mock(UserCvRepository.class);
        userSkillRepository = mock(UserSkillRepository.class);
        jobRepository = mock(JobDescriptionRepository.class);
        candidateProfileRepository = mock(CandidateProfileRepository.class);
        cvAiEngine = mock(CvAiEngine.class);
        service = new GeneratedCvServiceImpl(generatedCvRepository, userCvRepository, userSkillRepository,
                jobRepository, candidateProfileRepository, cvAiEngine);

        candidate = User.builder().id(20L).email("c@example.com").fullName("Candidate").password("x").role(Role.ROLE_USER).build();
        other = User.builder().id(21L).email("o@example.com").fullName("Other").password("x").role(Role.ROLE_USER).build();

        when(generatedCvRepository.save(any(GeneratedCv.class))).thenAnswer(inv -> inv.getArgument(0));
        when(cvAiEngine.analyze(any())).thenReturn(new CvAiEngine.CvAnalysis(List.of("Java"), 70, List.of()));
        when(cvAiEngine.matchJob(any(), any())).thenReturn(List.of());
        when(cvAiEngine.generateCv(any(), any(), any(), any(), any(), any())).thenReturn("CV CONTENT");
    }

    @Test
    void getTemplates_nonEmpty() {
        assertThat(service.getTemplates()).isNotEmpty();
    }

    @Test
    void generate_invalidTemplate_badRequest() {
        GeneratedCvGenerateRequest req = new GeneratedCvGenerateRequest();
        req.setTemplateId("nope");
        assertThatThrownBy(() -> service.generate(candidate, req))
                .isInstanceOf(BadRequestException.class);
        verify(generatedCvRepository, never()).save(any());
    }

    @Test
    void generate_validTemplate_savesAndReturns() {
        GeneratedCvGenerateRequest req = new GeneratedCvGenerateRequest();
        req.setTemplateId("modern");
        req.setTitle("My CV");
        GeneratedCvResponse res = service.generate(candidate, req);
        assertThat(res.getContent()).isEqualTo("CV CONTENT");
        assertThat(res.getTemplateId()).isEqualTo("modern");
        verify(generatedCvRepository).save(any(GeneratedCv.class));
    }

    @Test
    void generate_cvOfAnotherUser_badRequest() {
        UserCv cv = UserCv.builder().id(11L).user(other).build();
        when(userCvRepository.findById(11L)).thenReturn(Optional.of(cv));
        GeneratedCvGenerateRequest req = new GeneratedCvGenerateRequest();
        req.setTemplateId("modern");
        req.setCvId(11L);
        assertThatThrownBy(() -> service.generate(candidate, req))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Bạn không có quyền sử dụng CV này");
    }

    @Test
    void getCv_foreign_returnsBadRequest() {
        GeneratedCv cv = GeneratedCv.builder().id(5L).candidate(other).templateId("modern").content("x").build();
        when(generatedCvRepository.findById(5L)).thenReturn(Optional.of(cv));
        assertThatThrownBy(() -> service.getCv(candidate, 5L))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void updateContent_blank_badRequest() {
        assertThatThrownBy(() -> service.updateContent(candidate, 1L, " "))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void delete_owned_removes() {
        GeneratedCv cv = GeneratedCv.builder().id(5L).candidate(candidate).templateId("modern").content("x").build();
        when(generatedCvRepository.findById(5L)).thenReturn(Optional.of(cv));
        service.delete(candidate, 5L);
        verify(generatedCvRepository).delete(cv);
    }
}
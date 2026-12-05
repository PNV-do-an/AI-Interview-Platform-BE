package com.aiinterview.platform.service.document.impl;

import com.aiinterview.platform.model.repository.CandidateProfileRepository;
import com.aiinterview.platform.model.repository.CvTemplateRepository;
import com.aiinterview.platform.model.repository.GeneratedCvRepository;
import com.aiinterview.platform.model.repository.JobDescriptionRepository;
import com.aiinterview.platform.model.repository.UserCvRepository;
import com.aiinterview.platform.model.repository.UserSkillRepository;
import com.aiinterview.platform.service.ai.CvAiEngine;
import com.aiinterview.platform.service.document.CvTemplateService;
import com.fasterxml.jackson.databind.ObjectMapper;
public class CvTemplateServiceImpl extends GeneratedCvServiceImpl implements CvTemplateService {
    public CvTemplateServiceImpl(GeneratedCvRepository generatedCvRepository,
                                UserCvRepository userCvRepository,
                                UserSkillRepository userSkillRepository,
                                JobDescriptionRepository jobRepository,
                                CandidateProfileRepository candidateProfileRepository,
                                CvTemplateRepository cvTemplateRepository,
                                CvAiEngine cvAiEngine,
                                ObjectMapper objectMapper) {
        super(generatedCvRepository, userCvRepository, userSkillRepository, jobRepository,
                candidateProfileRepository, cvTemplateRepository, cvAiEngine, objectMapper);
    }
}
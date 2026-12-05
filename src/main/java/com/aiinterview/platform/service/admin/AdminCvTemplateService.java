package com.aiinterview.platform.service.admin;

import com.aiinterview.platform.model.dto.request.CvTemplateRequest;
import com.aiinterview.platform.model.dto.response.CvTemplateResponse;

import java.util.List;

public interface AdminCvTemplateService {

    List<CvTemplateResponse> list(String search, Boolean active);

    CvTemplateResponse get(String id);

    CvTemplateResponse create(CvTemplateRequest request);

    CvTemplateResponse update(String id, CvTemplateRequest request);

    CvTemplateResponse changeStatus(String id, boolean active);

    void delete(String id);
}

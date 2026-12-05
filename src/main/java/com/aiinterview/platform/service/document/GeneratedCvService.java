package com.aiinterview.platform.service.document;

import com.aiinterview.platform.model.dto.request.GeneratedCvGenerateRequest;
import com.aiinterview.platform.model.dto.request.GeneratedCvSaveRequest;
import com.aiinterview.platform.model.dto.response.CvTemplateResponse;
import com.aiinterview.platform.model.dto.response.GeneratedCvResponse;
import com.aiinterview.platform.model.entity.User;

import java.util.List;

public interface GeneratedCvService {

    List<CvTemplateResponse> getTemplates();

    List<CvTemplateResponse> listTemplates();

    GeneratedCvResponse generate(User candidate, GeneratedCvGenerateRequest request);

    GeneratedCvResponse generateCv(User candidate, GeneratedCvGenerateRequest request);

    /** Lưu CV builder (dữ liệu form có cấu trúc). */
    GeneratedCvResponse saveDraft(User candidate, GeneratedCvSaveRequest request);

    /** Cập nhật CV builder đã lưu; kiểm tra quyền sở hữu. */
    GeneratedCvResponse updateDraft(User candidate, Long id, GeneratedCvSaveRequest request);

    GeneratedCvResponse create(User candidate, GeneratedCvGenerateRequest request);

    GeneratedCvResponse build(User candidate, GeneratedCvGenerateRequest request);

    List<GeneratedCvResponse> getMyCvs(User candidate);

    GeneratedCvResponse getCv(User candidate, Long id);

    GeneratedCvResponse updateContent(User candidate, Long id, String content);

    void delete(User candidate, Long id);
}
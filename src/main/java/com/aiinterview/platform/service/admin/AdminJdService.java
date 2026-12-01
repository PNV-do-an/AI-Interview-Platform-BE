package com.aiinterview.platform.service.admin;

import com.aiinterview.platform.model.dto.request.AdminJdRequest;
import com.aiinterview.platform.model.dto.response.AdminJdResponse;

/**
 * STAFF tự đăng JD kèm hai bộ kỹ năng, thay cho việc chỉ có dữ liệu seed/import.
 * JD tạo ra đăng được ngay (status mặc định OPEN), người tạo là employer.
 */
public interface AdminJdService {

    AdminJdResponse create(AdminJdRequest request);

    AdminJdResponse update(Long jobId, AdminJdRequest request);
}

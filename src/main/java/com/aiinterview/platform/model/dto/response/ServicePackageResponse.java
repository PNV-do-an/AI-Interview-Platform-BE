package com.aiinterview.platform.model.dto.response;

import com.aiinterview.platform.model.entity.ServicePackage;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@Builder
public class ServicePackageResponse {

    private Long id;
    private String name;
    private String description;
    private Long price;
    private Integer durationDays;
    private List<String> features;
    private Boolean active;
    private LocalDateTime createdAt;
    /** Thời điểm hết hạn của gói hiện tại của ứng viên; null nếu không áp dụng. */
    private LocalDateTime expiresAt;

    public static ServicePackageResponse from(ServicePackage pkg) {
        return from(pkg, null);
    }

    public static ServicePackageResponse from(ServicePackage pkg, LocalDateTime expiresAt) {
        return ServicePackageResponse.builder()
                .id(pkg.getId())
                .name(pkg.getName())
                .description(pkg.getDescription())
                .price(pkg.getPrice())
                .durationDays(pkg.getDurationDays())
                // Sao chép ngay trong transaction: gán thẳng pkg.getFeatures() thì DTO giữ lại
                // PersistentList của Hibernate, Jackson đọc lúc serialize (session đã đóng) sẽ ném
                // LazyInitializationException dù phương thức gọi đã @Transactional.
                .features(pkg.getFeatures() == null ? new ArrayList<>() : new ArrayList<>(pkg.getFeatures()))
                .active(pkg.getActive())
                .createdAt(pkg.getCreatedAt())
                .expiresAt(expiresAt)
                .build();
    }
}

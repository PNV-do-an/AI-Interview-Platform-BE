package com.aiinterview.platform.model.dto.request;

import com.aiinterview.platform.model.enums.PayosPurpose;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * Yeu cau tao link thanh toan payOS. So tien luon do backend tu tinh tu don hang/goi,
 * khong nhan tu client de tranh bi sua gia.
 */
@Data
public class PayosCreateRequest {

    @NotNull(message = "Mục đích thanh toán không được để trống")
    private PayosPurpose purpose;

    /** Bat buoc khi purpose = ORDER. */
    private Long orderId;

    /** NORMAL | ADVANCED — bat buoc khi purpose = PLAN. */
    private String plan;

    /** MONTHLY | YEARLY — bat buoc khi purpose = PLAN. */
    private String billingCycle;
}

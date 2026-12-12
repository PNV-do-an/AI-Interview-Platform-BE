package com.aiinterview.platform.service.commerce;

import com.aiinterview.platform.model.dto.request.OrderRequest;
import com.aiinterview.platform.model.dto.response.OrderResponse;
import com.aiinterview.platform.model.entity.User;

import java.util.List;
import org.springframework.data.domain.Page;

public interface OrderService {

    OrderResponse createOrder(User buyer, OrderRequest request);

    /**
     * Danh dau don hang da thanh toan sau khi cong thanh toan xac nhan (payOS webhook/return).
     * Idempotent: goi lai tren don da PAID khong gui mail/ghi de.
     */
    OrderResponse markPaidFromGateway(Long orderId);

    OrderResponse cancel(User buyer, Long orderId);

    List<OrderResponse> getMyOrders(User buyer);

    OrderResponse getOrder(User currentUser, Long orderId);

    Page<OrderResponse> getAllOrders(int page, int size);
}

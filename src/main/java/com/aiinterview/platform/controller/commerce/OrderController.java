package com.aiinterview.platform.controller.commerce;

import com.aiinterview.platform.common.response.ApiResponse;
import com.aiinterview.platform.model.dto.request.OrderRequest;
import com.aiinterview.platform.model.dto.response.OrderResponse;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.repository.UserRepository;
import com.aiinterview.platform.security.utils.SecurityUtils;
import com.aiinterview.platform.service.commerce.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.data.domain.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;
    private final UserRepository userRepository;

    /** POST /api/v1/orders — ứng viên tạo đơn hàng cho gói dịch vụ */
    @PostMapping
    @PreAuthorize("hasAnyRole('USER', 'ADMIN', 'STAFF')")
    public ResponseEntity<ApiResponse<OrderResponse>> create(@Valid @RequestBody OrderRequest request) {
        User buyer = SecurityUtils.getCurrentUser(userRepository);
        return ResponseEntity.ok(ApiResponse.success(orderService.createOrder(buyer, request)));
    }

    /** GET /api/v1/orders/my — lịch sử đơn hàng của tôi */
    @GetMapping("/my")
    @PreAuthorize("hasAnyRole('USER', 'INTERVIEWER', 'ADMIN', 'STAFF')")
    public ResponseEntity<ApiResponse<List<OrderResponse>>> getMyOrders() {
        User buyer = SecurityUtils.getCurrentUser(userRepository);
        return ResponseEntity.ok(ApiResponse.success(orderService.getMyOrders(buyer)));
    }

    /** GET /api/v1/orders/{id} — chi tiết đơn hàng (chủ đơn hoặc admin/staff) */
    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('USER', 'INTERVIEWER', 'ADMIN', 'STAFF')")
    public ResponseEntity<ApiResponse<OrderResponse>> getOrder(@PathVariable Long id) {
        User currentUser = SecurityUtils.getCurrentUser(userRepository);
        return ResponseEntity.ok(ApiResponse.success(orderService.getOrder(currentUser, id)));
    }

    /** POST /api/v1/orders/{id}/cancel — hủy đơn chờ thanh toán */
    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('USER', 'INTERVIEWER', 'ADMIN', 'STAFF')")
    public ResponseEntity<ApiResponse<OrderResponse>> cancel(@PathVariable Long id) {
        User buyer = SecurityUtils.getCurrentUser(userRepository);
        return ResponseEntity.ok(ApiResponse.success(orderService.cancel(buyer, id)));
    }

    /** GET /api/v1/orders/admin/all — toàn bộ đơn hàng (quản trị) */
    @GetMapping("/admin/all")
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public ResponseEntity<ApiResponse<Page<OrderResponse>>> getAllOrders(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(ApiResponse.success(orderService.getAllOrders(page, size)));
    }
}

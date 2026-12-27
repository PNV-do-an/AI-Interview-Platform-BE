package com.aiinterview.platform.service.commerce.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.model.dto.request.OrderRequest;
import com.aiinterview.platform.model.dto.response.OrderResponse;
import com.aiinterview.platform.model.entity.Order;
import com.aiinterview.platform.model.entity.ServicePackage;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.enums.OrderStatus;
import com.aiinterview.platform.model.enums.Role;
import com.aiinterview.platform.model.repository.OrderRepository;
import com.aiinterview.platform.model.repository.ServicePackageRepository;
import com.aiinterview.platform.service.infra.EmailService;
import com.aiinterview.platform.service.commerce.OrderService;
import com.aiinterview.platform.service.commerce.ServicePackageEntitlements;
import com.aiinterview.platform.model.repository.PayosTransactionRepository;
import com.aiinterview.platform.model.enums.PayosPurpose;
import com.aiinterview.platform.service.payment.impl.PayosCancellationClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

@Service
@RequiredArgsConstructor
@Slf4j
public class OrderServiceImpl implements OrderService {

    private final OrderRepository orderRepository;
    private final ServicePackageRepository servicePackageRepository;
    private final EmailService emailService;
    private final PayosTransactionRepository payosTransactionRepository;
    private final PayosCancellationClient payosCancellationClient;

    public static class AlreadyPaidCancellationException extends BadRequestException {
        public AlreadyPaidCancellationException() {
            super("Don hang da thanh toan, khong the huy");
        }
    }

    @Override
    @Transactional
    public OrderResponse createOrder(User buyer, OrderRequest request) {
        ServicePackage pkg = servicePackageRepository.findById(request.getPackageId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy gói dịch vụ"));
        if (!Boolean.TRUE.equals(pkg.getActive())) {
            throw new BadRequestException("Gói dịch vụ này hiện không còn mở bán");
        }

        Order order = Order.builder()
                .orderCode(generateOrderCode())
                .user(buyer)
                .servicePackage(pkg)
                .packageName(pkg.getName())
                .amount(pkg.getPrice())
                .status(OrderStatus.PENDING)
                .paymentMethod(request.getPaymentMethod())
                .build();
        order = orderRepository.save(order);
        return OrderResponse.from(order);
    }

    @Override
    @Transactional
    public OrderResponse markPaidFromGateway(Long orderId) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng"));
        if (order.getStatus() == OrderStatus.PAID) {
            return OrderResponse.from(order);
        }
        if (order.getStatus() != OrderStatus.PENDING) {
            throw new BadRequestException("Chỉ đơn hàng ở trạng thái chờ thanh toán mới có thể thanh toán");
        }
        LocalDateTime paidAt = LocalDateTime.now();
        order.setStatus(OrderStatus.PAID);
        order.setPaidAt(paidAt);
        order.setPaymentMethod("PAYOS");
        order = orderRepository.save(order);

        // Apply the admin-managed package to the candidate account.
        if (order.getUser().getRole() == Role.ROLE_USER) {
            ServicePackage pkg = order.getServicePackage();
            User buyer = order.getUser();
            buyer.setServicePackage(pkg);
            buyer.setServicePackageStartedAt(paidAt);
            buyer.setServicePackageExpiresAt(ServicePackageEntitlements.expiryFrom(pkg, paidAt));
            buyer.setInterviewPlan(ServicePackageEntitlements.planFor(pkg));
        }

        // Tien da duoc cong thanh toan thu: mail loi khong duoc rollback trang thai PAID.
        try {
            emailService.sendOrderConfirmationEmail(
                    order.getUser().getEmail(),
                    order.getUser().getFullName(),
                    order.getPackageName(),
                    order.getAmount(),
                    order.getOrderCode());
        } catch (Exception e) {
            log.error("Order {} paid but confirmation email failed: {}",
                    order.getOrderCode(), e.getMessage());
        }
        log.info("Order {} paid via payOS", order.getOrderCode());
        return OrderResponse.from(order);
    }

    @Override
    @Transactional(noRollbackFor = AlreadyPaidCancellationException.class)
    public OrderResponse cancel(User buyer, Long orderId) {
        Order order = ownOrder(buyer, orderId);
        if (order.getStatus() != OrderStatus.PENDING) {
            throw new BadRequestException("Chỉ đơn hàng ở trạng thái chờ thanh toán mới có thể hủy");
        }
        // The order lock also serializes creation of new links and gateway confirmation.
        var payments = payosTransactionRepository
                .findByPurposeAndReferenceIdOrderByIdAsc(PayosPurpose.ORDER, orderId);
        for (var payment : payments) {
            if (payosCancellationClient.cancel(payment) == PayosCancellationClient.Outcome.PAID) {
                markPaidFromGateway(orderId);
                // Commit the observed payment even though the cancellation request is rejected.
                throw new AlreadyPaidCancellationException();
            }
        }
        order.setStatus(OrderStatus.CANCELLED);
        return OrderResponse.from(orderRepository.save(order));
    }

    @Override
    public List<OrderResponse> getMyOrders(User buyer) {
        return orderRepository.findByUserOrderByCreatedAtDesc(buyer).stream()
                .map(OrderResponse::from)
                .toList();
    }

    @Override
    public OrderResponse getOrder(User currentUser, Long orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng"));
        boolean isOwner = order.getUser().getId().equals(currentUser.getId());
        boolean isStaff = currentUser.getRole() == Role.ROLE_ADMIN || currentUser.getRole() == Role.ROLE_STAFF;
        if (!isOwner && !isStaff) {
            throw new BadRequestException("Bạn không có quyền xem đơn hàng này");
        }
        return OrderResponse.from(order);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<OrderResponse> getAllOrders(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new BadRequestException("page must be nonnegative and size must be between 1 and 100");
        }
        return orderRepository.findAll(PageRequest.of(page, size,
                Sort.by(Sort.Direction.DESC, "createdAt", "id"))).map(OrderResponse::from);
    }

    private Order ownOrder(User buyer, Long orderId) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng"));
        if (!order.getUser().getId().equals(buyer.getId())) {
            throw new BadRequestException("Bạn không phải chủ sở hữu đơn hàng này");
        }
        return order;
    }

    private String generateOrderCode() {
        String date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        int suffix = ThreadLocalRandom.current().nextInt(1000, 10000);
        return "ORD-" + date + "-" + suffix;
    }
}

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
import com.aiinterview.platform.model.entity.PayosTransaction;
import com.aiinterview.platform.model.enums.PayosPurpose;
import com.aiinterview.platform.model.repository.PayosTransactionRepository;
import com.aiinterview.platform.service.payment.impl.PayosCancellationClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Order rules (Postman folder 13): a package that is no longer on sale cannot be bought, and cancel
 * is allowed only while the order is still PENDING. Payment is confirmed by the gateway, so
 * markPaidFromGateway must be idempotent.
 */
class OrderServiceImplTest {

    private static final Long PACKAGE_ID = 5L;
    private static final Long ORDER_ID = 88L;

    private OrderServiceImpl service;
    private OrderRepository orderRepository;
    private ServicePackageRepository servicePackageRepository;
    private EmailService emailService;
    private PayosTransactionRepository payosRepository;
    private PayosCancellationClient cancellationClient;

    private User buyer;
    private User otherBuyer;
    private User staff;

    @BeforeEach
    void setUp() {
        orderRepository = mock(OrderRepository.class);
        servicePackageRepository = mock(ServicePackageRepository.class);
        emailService = mock(EmailService.class);
        payosRepository = mock(PayosTransactionRepository.class);
        cancellationClient = mock(PayosCancellationClient.class);
        service = new OrderServiceImpl(orderRepository, servicePackageRepository, emailService,
                payosRepository, cancellationClient);
        when(orderRepository.findByIdForUpdate(ORDER_ID))
                .thenAnswer(invocation -> orderRepository.findById(ORDER_ID));

        // 3 vai: chu don, nguoi mua khac (test quyen), staff (duoc xem moi don)
        buyer = user(20L, "candidate@example.com", "Candidate User", Role.ROLE_USER);
        otherBuyer = user(21L, "other@example.com", "Other Buyer", Role.ROLE_USER);
        staff = user(2L, "staff@example.com", "Staff User", Role.ROLE_STAFF);

        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void cancel_allPaymentLinksCancelled_cancelsOrder() {
        Order order = order(buyer, OrderStatus.PENDING);
        when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order));
        PayosTransaction first = PayosTransaction.builder().orderCode(100L).build();
        PayosTransaction second = PayosTransaction.builder().orderCode(101L).build();
        when(payosRepository.findByPurposeAndReferenceIdOrderByIdAsc(PayosPurpose.ORDER, ORDER_ID))
                .thenReturn(List.of(first, second));
        when(cancellationClient.cancel(any())).thenReturn(PayosCancellationClient.Outcome.CANCELLED);

        service.cancel(buyer, ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        verify(cancellationClient).cancel(first);
        verify(cancellationClient).cancel(second);
    }

    @Test
    void cancel_providerPaid_recordsPaymentAndRejectsCancellation() {
        Order order = order(buyer, OrderStatus.PENDING);
        when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order));
        PayosTransaction payment = PayosTransaction.builder().orderCode(100L).build();
        when(payosRepository.findByPurposeAndReferenceIdOrderByIdAsc(PayosPurpose.ORDER, ORDER_ID))
                .thenReturn(List.of(payment));
        when(cancellationClient.cancel(payment)).thenReturn(PayosCancellationClient.Outcome.PAID);

        assertThatThrownBy(() -> service.cancel(buyer, ORDER_ID))
                .isInstanceOf(OrderServiceImpl.AlreadyPaidCancellationException.class);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
    }

    @Test
    void cancel_unverifiedProvider_keepsOrderPending() {
        Order order = order(buyer, OrderStatus.PENDING);
        when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order));
        PayosTransaction payment = PayosTransaction.builder().orderCode(100L).build();
        when(payosRepository.findByPurposeAndReferenceIdOrderByIdAsc(PayosPurpose.ORDER, ORDER_ID))
                .thenReturn(List.of(payment));
        when(cancellationClient.cancel(payment)).thenThrow(new BadRequestException("unverified"));

        assertThatThrownBy(() -> service.cancel(buyer, ORDER_ID)).isInstanceOf(BadRequestException.class);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
        verify(orderRepository, never()).save(any());
    }

    @Test
    @DisplayName("Dat mua goi khong ton tai tra 404")
    void createOrder_unknownPackage_returnsNotFound() {
        // Arrange: packageId khong co trong DB
        when(servicePackageRepository.findById(PACKAGE_ID)).thenReturn(Optional.empty());

        // Act & Assert: 404 truoc khi tao don
        assertThatThrownBy(() -> service.createOrder(buyer, request()))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Không tìm thấy gói dịch vụ");

        // Assert: khong tao don
        verify(orderRepository, never()).save(any(Order.class));
    }

    @Test
    @DisplayName("Dat mua goi da vo hieu hoa bi chan 400")
    void createOrder_inactivePackage_returnsBadRequest() {
        // Arrange: goi ton tai nhung active = false (ngung ban)
        when(servicePackageRepository.findById(PACKAGE_ID)).thenReturn(Optional.of(pkg(false)));

        // Act & Assert: khong ban tiep goi da tat
        assertThatThrownBy(() -> service.createOrder(buyer, request()))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Gói dịch vụ này hiện không còn mở bán");

        // Assert: khong tao don
        verify(orderRepository, never()).save(any(Order.class));
    }

    @Test
    @DisplayName("Dat mua thanh cong: trang thai PENDING, sinh orderCode, chep gia va ten goi")
    void createOrder_activePackage_createsPendingOrder() {
        // Arrange: goi dang mo ban
        when(servicePackageRepository.findById(PACKAGE_ID)).thenReturn(Optional.of(pkg(true)));

        // Act
        OrderResponse response = service.createOrder(buyer, request());

        // Assert: don moi luon PENDING (chua thanh toan)
        assertThat(response.getStatus()).isEqualTo(OrderStatus.PENDING);

        // Assert: gia va ten goi duoc chep tai thoi diem mua (goi doi gia sau khong anh huong don cu)
        assertThat(response.getAmount()).isEqualTo(299_000L);
        assertThat(response.getPackageName()).isEqualTo("Goi Pro");
        assertThat(response.getPaymentMethod()).isEqualTo("PAYOS");

        // Assert: orderCode duoc sinh theo tien to ORD- va chua thanh toan nen paidAt null
        assertThat(response.getOrderCode()).startsWith("ORD-");
        assertThat(response.getPaidAt()).isNull();
    }

    @Test
    @DisplayName("Xac nhan thanh toan don khong ton tai tra 404")
    void markPaid_unknownOrder_returnsNotFound() {
        // Arrange: orderId khong co trong DB
        when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.empty());

        // Act & Assert: 404
        assertThatThrownBy(() -> service.markPaidFromGateway(ORDER_ID))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Không tìm thấy đơn hàng");
    }

    @Test
    @DisplayName("Xac nhan lai don da PAID la idempotent, khong gui mail lan hai")
    void markPaid_paidOrder_isIdempotent() {
        // Arrange: don da PAID (webhook/return co the goi lai)
        when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order(buyer, OrderStatus.PAID)));

        // Act
        OrderResponse response = service.markPaidFromGateway(ORDER_ID);

        // Assert: van PAID va khong gui mail trung
        assertThat(response.getStatus()).isEqualTo(OrderStatus.PAID);
        verifyNoInteractions(emailService);
        verify(orderRepository, never()).save(any(Order.class));
    }

    @Test
    @DisplayName("Xac nhan thanh toan don PENDING: ghi PAID, moc paidAt va gui mail")
    void markPaid_pendingOrder_marksPaidAndSendsEmail() {
        // Arrange: don PENDING cua buyer
        Order order = order(buyer, OrderStatus.PENDING);
        when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order));

        // Act
        OrderResponse response = service.markPaidFromGateway(ORDER_ID);

        // Assert: chuyen PAID va ghi moc thanh toan
        assertThat(response.getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(response.getPaidAt()).isNotNull();
        assertThat(response.getPaymentMethod()).isEqualTo("PAYOS");

        // Assert: mail xac nhan gui dung nguoi, dung goi, dung so tien va dung ma don
        verify(emailService).sendOrderConfirmationEmail(
                buyer.getEmail(), buyer.getFullName(), "Goi Pro", 299_000L, order.getOrderCode());
    }

    @Test
    @DisplayName("Chi don PENDING moi huy duoc")
    void cancel_cancelledOrder_returnsBadRequest() {
        // Arrange: don da CANCELLED
        when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order(buyer, OrderStatus.CANCELLED)));

        // Act & Assert: khong huy lan hai
        assertThatThrownBy(() -> service.cancel(buyer, ORDER_ID))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Chỉ đơn hàng ở trạng thái chờ thanh toán mới có thể hủy");

        // Assert: khong ghi gi
        verify(orderRepository, never()).save(any(Order.class));
    }

    @Test
    @DisplayName("Huy don PENDING chuyen sang CANCELLED")
    void cancel_pendingOrder_marksCancelled() {
        // Arrange: don PENDING cua buyer
        Order order = order(buyer, OrderStatus.PENDING);
        when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order));

        // Act
        OrderResponse response = service.cancel(buyer, ORDER_ID);

        // Assert: chuyen CANCELLED va luu lai
        assertThat(response.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        verify(orderRepository).save(order);
    }

    @Test
    @DisplayName("GET /orders/my chi tra don cua nguoi dang dang nhap")
    void getMyOrders_queriesCurrentBuyer() {
        // Arrange: buyer co 1 don da thanh toan
        when(orderRepository.findByUserOrderByCreatedAtDesc(buyer))
                .thenReturn(List.of(order(buyer, OrderStatus.PAID)));

        // Act
        List<OrderResponse> orders = service.getMyOrders(buyer);

        // Assert: query loc theo nguoi dang dang nhap
        assertThat(orders).hasSize(1);
        assertThat(orders.get(0).getId()).isEqualTo(ORDER_ID);
        verify(orderRepository).findByUserOrderByCreatedAtDesc(buyer);
    }

    @Test
    @DisplayName("GET /orders/{id} cho phep ADMIN/STAFF xem don cua nguoi khac")
    void getOrder_staff_canReadAnyOrder() {
        // Arrange: don thuoc buyer, nguoi doc la staff
        when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order(buyer, OrderStatus.PAID)));

        // Act
        OrderResponse response = service.getOrder(staff, ORDER_ID);

        // Assert: staff duoc doc (phuc vu ho tro khach hang)
        assertThat(response.getId()).isEqualTo(ORDER_ID);
    }

    @Test
    @DisplayName("GET /orders/{id} voi nguoi khong lien quan bi chan 400")
    void getOrder_otherBuyer_returnsBadRequest() {
        // Arrange: don thuoc buyer, nguoi doc la otherBuyer (khong phai staff)
        when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order(buyer, OrderStatus.PAID)));

        // Act & Assert: chan doc cheo don hang
        assertThatThrownBy(() -> service.getOrder(otherBuyer, ORDER_ID))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Bạn không có quyền xem đơn hàng này");
    }

    @Test
    @DisplayName("GET /orders (admin) sap xep moi nhat truoc")
    void getAllOrders_usesBoundedDatabasePage() {
        // Arrange: repository tra ve thu tu cu -> moi
        Order older = order(buyer, OrderStatus.PAID);
        older.setCreatedAt(LocalDateTime.now().minusHours(3));
        older.setPackageName("Cu");
        Order newer = order(buyer, OrderStatus.PENDING);
        newer.setCreatedAt(LocalDateTime.now());
        newer.setPackageName("Moi");
        PageRequest window = PageRequest.of(1, 2, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        when(orderRepository.findAll(window)).thenReturn(new PageImpl<>(List.of(newer, older), window, 5));

        // Act
        Page<OrderResponse> orders = service.getAllOrders(1, 2);

        // Assert: service tu sap xep lai — don moi dung dau
        assertThat(orders.getContent()).extracting(OrderResponse::getPackageName).containsExactly("Moi", "Cu");
        assertThat(orders.getTotalElements()).isEqualTo(5);
        assertThat(orders.getNumber()).isEqualTo(1);
        verify(orderRepository).findAll(window);
        verify(orderRepository, never()).findAll();
    }

    @Test
    void getAllOrders_rejectsInvalidPageSizesBeforeQuerying() {
        assertThatThrownBy(() -> service.getAllOrders(-1, 20)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getAllOrders(0, 0)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getAllOrders(0, 101)).isInstanceOf(BadRequestException.class);
        verify(orderRepository, never()).findAll(any(Pageable.class));
    }

    @Test
    @DisplayName("Mail hong van giu trang thai PAID vi tien da duoc cong thanh toan thu")
    void markPaid_emailFailure_keepsPaidStatus() {
        // Arrange: SMTP chet trong luc gui mail xac nhan
        Order order = order(buyer, OrderStatus.PENDING);
        when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order));
        doThrow(new IllegalStateException("smtp down"))
                .when(emailService).sendOrderConfirmationEmail(any(), any(), any(), any(), any());

        // Act: khong nem loi ra ngoai
        OrderResponse response = service.markPaidFromGateway(ORDER_ID);

        // Assert: van PAID va da luu
        assertThat(response.getStatus()).isEqualTo(OrderStatus.PAID);
        ArgumentCaptor<Order> saved = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(OrderStatus.PAID);
    }

    private OrderRequest request() {
        OrderRequest request = new OrderRequest();
        request.setPackageId(PACKAGE_ID);
        request.setPaymentMethod("PAYOS");
        return request;
    }

    private ServicePackage pkg(boolean active) {
        return ServicePackage.builder()
                .id(PACKAGE_ID)
                .name("Goi Pro")
                .price(299_000L)
                .durationDays(30)
                .jobPostLimit(10)
                .active(active)
                .build();
    }

    private Order order(User owner, OrderStatus status) {
        return Order.builder()
                .id(ORDER_ID)
                .orderCode("ORD-20240101-1234")
                .user(owner)
                .servicePackage(pkg(true))
                .packageName("Goi Pro")
                .amount(299_000L)
                .status(status)
                .paymentMethod("PAYOS")
                .createdAt(LocalDateTime.now())
                .build();
    }

    private User user(Long id, String email, String fullName, Role role) {
        return User.builder()
                .id(id)
                .email(email)
                .fullName(fullName)
                .password("secret")
                .role(role)
                .build();
    }
}

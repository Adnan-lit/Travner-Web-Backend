package org.adnan.travner.service;

import org.adnan.travner.dto.CartDTO;
import org.adnan.travner.dto.CreateOrderRequest;
import org.adnan.travner.dto.OrderDTO;
import org.adnan.travner.entry.OrderEntry;
import org.adnan.travner.entry.UserEntry;
import org.adnan.travner.exception.ForbiddenException;
import org.adnan.travner.exception.InvalidOrderStateException;
import org.adnan.travner.repository.OrderRepository;
import org.adnan.travner.repository.UserRepository;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.annotation.Version;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Object-level authorization regression tests for order operations. */
@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    private final ObjectId sellerId = new ObjectId();
    private final ObjectId otherUserId = new ObjectId();
    private final ObjectId orderId = new ObjectId();

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private CartService cartService;

    @Mock
    private InventoryService inventoryService;

    /** bKash is configured; Rocket and Nagad are not, so they are unavailable. */
    @Spy
    private PaymentOptions paymentOptions =
            new PaymentOptions(true, "01712-345678", "PERSONAL", "", "PERSONAL", "", "PERSONAL");

    @InjectMocks
    private OrderService orderService;

    private OrderEntry paidOrder;

    @BeforeEach
    void setUp() {
        paidOrder = OrderEntry.builder()
                .id(orderId)
                .orderNumber("ORD-TEST")
                .status(OrderEntry.OrderStatus.PAID)
                .items(List.of(OrderEntry.OrderItem.builder()
                        .productId("p1")
                        .sellerId(sellerId.toHexString())
                        .build()))
                .build();
    }

    @Test
    void sellerCanFulfillOwnOrder() {
        when(userRepository.findByuserName("seller")).thenReturn(user("seller", sellerId, List.of("USER")));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(paidOrder));

        OrderDTO result = orderService.fulfillOrder("seller", orderId.toHexString());

        assertEquals(OrderEntry.OrderStatus.FULFILLED, result.getStatus());
        verify(orderRepository).save(paidOrder);
    }

    @Test
    void adminCanFulfillAnyOrder() {
        when(userRepository.findByuserName("admin")).thenReturn(user("admin", otherUserId, List.of("ADMIN")));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(paidOrder));

        OrderDTO result = orderService.fulfillOrder("admin", orderId.toHexString());

        assertEquals(OrderEntry.OrderStatus.FULFILLED, result.getStatus());
    }

    @Test
    void unrelatedUserCannotFulfillOrder() {
        when(userRepository.findByuserName("intruder")).thenReturn(user("intruder", otherUserId, List.of("USER")));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(paidOrder));

        assertThrows(ForbiddenException.class,
                () -> orderService.fulfillOrder("intruder", orderId.toHexString()));
        verify(orderRepository, never()).save(any(OrderEntry.class));
    }

    @Test
    void nonAdminCannotCancelOrderThroughService() {
        when(userRepository.findByuserName("intruder")).thenReturn(user("intruder", otherUserId, List.of("USER")));

        assertThrows(ForbiddenException.class,
                () -> orderService.adminCancelOrder("intruder", orderId.toHexString()));
        verify(orderRepository, never()).save(any(OrderEntry.class));
    }

    @Test
    void orderCarriesOptimisticVersion() throws Exception {
        Field version = OrderEntry.class.getDeclaredField("version");
        assertNotNull(version.getAnnotation(Version.class));
    }

    @Test
    void sellerCanConfirmCashFromPending_onlySellerOrAdminCanReachPaid() {
        paidOrder.setStatus(OrderEntry.OrderStatus.PENDING);
        paidOrder.setVersion(3L);
        paidOrder.setPaymentInfo(OrderEntry.PaymentInfo.builder()
                .paymentMethod("CASH_ON_DELIVERY")
                .paymentStatus(OrderEntry.PaymentStatus.PENDING)
                .build());
        when(userRepository.findByuserName("seller")).thenReturn(user("seller", sellerId, List.of("USER")));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(paidOrder));
        when(orderRepository.save(any(OrderEntry.class))).thenAnswer(invocation -> invocation.getArgument(0));

        OrderDTO result = orderService.confirmPayment("seller", orderId.toHexString());

        assertEquals(OrderEntry.OrderStatus.PAID, result.getStatus());
        assertNotNull(result.getPaidAt());
        assertEquals(OrderEntry.PaymentStatus.COMPLETED, result.getPaymentInfo().getPaymentStatus());
        assertNotNull(result.getPaymentInfo().getPaidAt());
        assertEquals(3L, result.getVersion());
        verify(orderRepository).save(paidOrder);
    }

    @Test
    void buyerCannotConfirmTheirOwnOrderAsPaid() {
        paidOrder.setStatus(OrderEntry.OrderStatus.PENDING);
        when(userRepository.findByuserName("buyer")).thenReturn(user("buyer", otherUserId, List.of("USER")));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(paidOrder));

        assertThrows(ForbiddenException.class,
                () -> orderService.confirmPayment("buyer", orderId.toHexString()));
        assertEquals(OrderEntry.OrderStatus.PENDING, paidOrder.getStatus());
        verify(orderRepository, never()).save(any(OrderEntry.class));
    }

    @Test
    void adminCanConfirmCash() {
        paidOrder.setStatus(OrderEntry.OrderStatus.PENDING);
        when(userRepository.findByuserName("admin")).thenReturn(user("admin", otherUserId, List.of("ADMIN")));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(paidOrder));
        when(orderRepository.save(any(OrderEntry.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertEquals(OrderEntry.OrderStatus.PAID,
                orderService.confirmPayment("admin", orderId.toHexString()).getStatus());
    }

    @Test
    void cashConfirmationRejectsTerminalAndAlreadyPaidOrders() {
        when(userRepository.findByuserName("seller")).thenReturn(user("seller", sellerId, List.of("USER")));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(paidOrder));

        assertThrows(InvalidOrderStateException.class,
                () -> orderService.confirmPayment("seller", orderId.toHexString()));
        verify(orderRepository, never()).save(any(OrderEntry.class));
    }

    @Test
    void fulfillRejectsOrderThatWasNeverPaid() {
        paidOrder.setStatus(OrderEntry.OrderStatus.PENDING);
        when(userRepository.findByuserName("seller")).thenReturn(user("seller", sellerId, List.of("USER")));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(paidOrder));

        assertThrows(InvalidOrderStateException.class,
                () -> orderService.fulfillOrder("seller", orderId.toHexString()));
        verify(orderRepository, never()).save(any(OrderEntry.class));
    }

    @Test
    void buyerCancelSetsAuditFieldsAndRejectsPaidOrders() {
        paidOrder.setStatus(OrderEntry.OrderStatus.PENDING);
        paidOrder.setUserId("buyer");
        when(userRepository.findByuserName("buyer")).thenReturn(user("buyer", otherUserId, List.of("USER")));
        when(orderRepository.findByIdAndUserId(orderId, "buyer")).thenReturn(Optional.of(paidOrder));
        when(orderRepository.save(any(OrderEntry.class))).thenAnswer(invocation -> invocation.getArgument(0));

        OrderDTO cancelled = orderService.cancelOrder("buyer", orderId.toHexString());

        assertEquals(OrderEntry.OrderStatus.CANCELLED, cancelled.getStatus());
        assertNotNull(cancelled.getCancelledAt());
        assertEquals("buyer", cancelled.getCancelledBy());
        verify(inventoryService).release(anyList());

        paidOrder.setStatus(OrderEntry.OrderStatus.PAID);
        assertThrows(InvalidOrderStateException.class,
                () -> orderService.cancelOrder("buyer", orderId.toHexString()));
    }

    @Test
    void adminCannotCancelRefundedOrder() {
        paidOrder.setStatus(OrderEntry.OrderStatus.REFUNDED);
        when(userRepository.findByuserName("admin")).thenReturn(user("admin", otherUserId, List.of("ADMIN")));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(paidOrder));

        assertThrows(InvalidOrderStateException.class,
                () -> orderService.adminCancelOrder("admin", orderId.toHexString()));
        verify(orderRepository, never()).save(any(OrderEntry.class));
    }

    @Test
    void createOrderRejectsNonCashPaymentMethods() {
        CreateOrderRequest request = CreateOrderRequest.builder()
                .paymentInfo(CreateOrderRequest.PaymentInfoRequest.builder()
                        .paymentMethod("CREDIT_CARD")
                        .build())
                .build();
        when(userRepository.findByuserName("buyer")).thenReturn(user("buyer", otherUserId, List.of("USER")));

        assertThrows(IllegalArgumentException.class, () -> orderService.createOrder("buyer", request));
        verifyNoInteractions(cartService);
    }

    @Test
    void createOrderRejectsWalletsWithoutAConfiguredNumber() {
        when(userRepository.findByuserName("buyer")).thenReturn(user("buyer", otherUserId, List.of("USER")));

        assertThrows(IllegalArgumentException.class,
                () -> orderService.createOrder("buyer", walletRequest("NAGAD", "01812345678", "8N7A6D5Q4W")));
        verifyNoInteractions(cartService);
    }

    @Test
    void bkashOrderRequiresAValidSenderNumberAndTransactionId() {
        when(userRepository.findByuserName("buyer")).thenReturn(user("buyer", otherUserId, List.of("USER")));

        assertThrows(IllegalArgumentException.class,
                () -> orderService.createOrder("buyer", walletRequest("BKASH", "12345", "8N7A6D5Q4W")));
        assertThrows(IllegalArgumentException.class,
                () -> orderService.createOrder("buyer", walletRequest("BKASH", "01812345678", "no!")));
        verifyNoInteractions(cartService);
    }

    @Test
    void bkashTransactionIdCannotPayForTwoOrders() {
        when(userRepository.findByuserName("buyer")).thenReturn(user("buyer", otherUserId, List.of("USER")));
        when(orderRepository.existsByPaymentInfoPaymentMethodAndPaymentInfoTransactionId("BKASH", "8N7A6D5Q4W"))
                .thenReturn(true);

        assertThrows(IllegalArgumentException.class,
                () -> orderService.createOrder("buyer", walletRequest("BKASH", "01812345678", "8n7a6d5q4w")));
        verifyNoInteractions(cartService);
    }

    @Test
    void bkashOrderStoresNormalizedTransferDetailsAndAwaitsVerification() {
        when(userRepository.findByuserName("buyer")).thenReturn(user("buyer", otherUserId, List.of("USER")));
        when(cartService.getUserCart("buyer")).thenReturn(CartDTO.builder()
                .items(List.of(CartDTO.CartItemDTO.builder().productId("p1").productName("Jamdani scarf")
                        .unitPrice(new BigDecimal("1200")).quantity(1).subtotal(new BigDecimal("1200"))
                        .sellerId(sellerId.toHexString()).build()))
                .totalAmount(new BigDecimal("1200")).totalItems(1).build());
        when(orderRepository.save(any(OrderEntry.class))).thenAnswer(invocation -> {
            OrderEntry saved = invocation.getArgument(0);
            saved.setId(orderId);
            return saved;
        });

        OrderDTO result = orderService.createOrder("buyer", walletRequest("BKASH", "+880 1812-345678", " 8n7a6d5q4w "));

        OrderDTO.PaymentInfoDTO payment = result.getPaymentInfo();
        assertEquals("BKASH", payment.getPaymentMethod());
        assertEquals(OrderEntry.PaymentStatus.PENDING, payment.getPaymentStatus());
        assertEquals("01812345678", payment.getSenderNumber());
        assertEquals("8N7A6D5Q4W", payment.getTransactionId());
        assertEquals("01712345678", payment.getAccountNumber());
        assertEquals(OrderEntry.OrderStatus.PENDING, result.getStatus());
        verify(cartService).clearCart("buyer");
    }

    @Test
    void onlyAnAdminCanConfirmAWalletPayment() {
        pendingWalletOrder();
        when(userRepository.findByuserName("seller")).thenReturn(user("seller", sellerId, List.of("USER")));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(paidOrder));

        assertThrows(ForbiddenException.class, () -> orderService.confirmPayment("seller", orderId.toHexString()));
        verify(orderRepository, never()).save(any(OrderEntry.class));
    }

    @Test
    void adminConfirmsAWalletPayment() {
        pendingWalletOrder();
        when(userRepository.findByuserName("admin")).thenReturn(user("admin", otherUserId, List.of("ADMIN")));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(paidOrder));
        when(orderRepository.save(any(OrderEntry.class))).thenAnswer(invocation -> invocation.getArgument(0));

        OrderDTO result = orderService.confirmPayment("admin", orderId.toHexString());

        assertEquals(OrderEntry.OrderStatus.PAID, result.getStatus());
        assertEquals(OrderEntry.PaymentStatus.COMPLETED, result.getPaymentInfo().getPaymentStatus());
        assertEquals("admin", paidOrder.getPaymentInfo().getReviewedBy());
    }

    @Test
    void rejectedWalletPaymentKeepsTheOrderOpenAndCanBeResubmitted() {
        pendingWalletOrder();
        when(userRepository.findByuserName("admin")).thenReturn(user("admin", otherUserId, List.of("ADMIN")));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(paidOrder));
        when(orderRepository.save(any(OrderEntry.class))).thenAnswer(invocation -> invocation.getArgument(0));

        OrderDTO rejected = orderService.rejectPayment("admin", orderId.toHexString(), "Amount was 1,000, not 1,200");

        assertEquals(OrderEntry.PaymentStatus.FAILED, rejected.getPaymentInfo().getPaymentStatus());
        assertEquals("Amount was 1,000, not 1,200", rejected.getPaymentInfo().getReviewNote());
        assertEquals(OrderEntry.OrderStatus.PENDING, rejected.getStatus());

        when(orderRepository.findByIdAndUserId(eq(orderId), eq("buyer"))).thenReturn(Optional.of(paidOrder));
        OrderDTO resubmitted = orderService.resubmitPayment("buyer", orderId.toHexString(), "01812345678", "9X8Y7Z6W5V");

        assertEquals(OrderEntry.PaymentStatus.PENDING, resubmitted.getPaymentInfo().getPaymentStatus());
        assertEquals("9X8Y7Z6W5V", resubmitted.getPaymentInfo().getTransactionId());
        assertNull(resubmitted.getPaymentInfo().getReviewNote());
    }

    @Test
    void cashOnDeliveryPaymentCannotBeRejectedAsAWalletTransfer() {
        paidOrder.setStatus(OrderEntry.OrderStatus.PENDING);
        paidOrder.setPaymentInfo(OrderEntry.PaymentInfo.builder()
                .paymentMethod("CASH_ON_DELIVERY").paymentStatus(OrderEntry.PaymentStatus.PENDING).build());
        when(userRepository.findByuserName("admin")).thenReturn(user("admin", otherUserId, List.of("ADMIN")));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(paidOrder));

        assertThrows(InvalidOrderStateException.class,
                () -> orderService.rejectPayment("admin", orderId.toHexString(), null));
    }

    private void pendingWalletOrder() {
        paidOrder.setStatus(OrderEntry.OrderStatus.PENDING);
        paidOrder.setUserId("buyer");
        paidOrder.setPaymentInfo(OrderEntry.PaymentInfo.builder()
                .paymentMethod("BKASH")
                .paymentStatus(OrderEntry.PaymentStatus.PENDING)
                .accountNumber("01712345678")
                .senderNumber("01812345678")
                .transactionId("8N7A6D5Q4W")
                .build());
    }

    private CreateOrderRequest walletRequest(String method, String sender, String transactionId) {
        return CreateOrderRequest.builder()
                .shippingAddress(CreateOrderRequest.ShippingAddressRequest.builder()
                        .fullName("Rafi Ahmed").addressLine1("House 12, Road 5").city("Sylhet")
                        .state("Sylhet").zipCode("3100").country("Bangladesh").phoneNumber("01812345678").build())
                .paymentInfo(CreateOrderRequest.PaymentInfoRequest.builder()
                        .paymentMethod(method).senderNumber(sender).transactionId(transactionId).build())
                .build();
    }

    private UserEntry user(String username, ObjectId id, List<String> roles) {
        UserEntry user = new UserEntry();
        user.setUserName(username);
        user.setId(id);
        user.setRoles(roles);
        return user;
    }
}

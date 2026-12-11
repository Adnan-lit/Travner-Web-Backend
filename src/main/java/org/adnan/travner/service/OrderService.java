package org.adnan.travner.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.adnan.travner.dto.CartDTO;
import org.adnan.travner.dto.CreateOrderRequest;
import org.adnan.travner.dto.OrderDTO;
import org.adnan.travner.entry.OrderEntry;
import org.adnan.travner.exception.ForbiddenException;
import org.adnan.travner.exception.InvalidOrderStateException;
import org.adnan.travner.exception.ResourceNotFoundException;
import org.adnan.travner.entry.UserEntry;
import org.adnan.travner.repository.OrderRepository;
import org.adnan.travner.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Service for handling order operations
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class OrderService {

    private static final String CASH_ON_DELIVERY = "CASH_ON_DELIVERY";

    /**
     * Single source of truth for order state transitions (P2-05). Anything not
     * listed here is rejected with a 409 instead of silently changing status.
     * Payment confirmation is seller/admin-only; buyers can never set PAID.
     */
    private static final Map<OrderEntry.OrderStatus, Set<OrderEntry.OrderStatus>> ALLOWED_TRANSITIONS =
            new EnumMap<>(OrderEntry.OrderStatus.class);

    static {
        ALLOWED_TRANSITIONS.put(OrderEntry.OrderStatus.PENDING, EnumSet.of(
                OrderEntry.OrderStatus.CONFIRMED, OrderEntry.OrderStatus.PAID, OrderEntry.OrderStatus.CANCELLED));
        ALLOWED_TRANSITIONS.put(OrderEntry.OrderStatus.CONFIRMED, EnumSet.of(
                OrderEntry.OrderStatus.PAID, OrderEntry.OrderStatus.CANCELLED));
        ALLOWED_TRANSITIONS.put(OrderEntry.OrderStatus.PAID, EnumSet.of(
                OrderEntry.OrderStatus.FULFILLED, OrderEntry.OrderStatus.CANCELLED));
        ALLOWED_TRANSITIONS.put(OrderEntry.OrderStatus.PROCESSING, EnumSet.of(
                OrderEntry.OrderStatus.SHIPPED, OrderEntry.OrderStatus.CANCELLED));
        ALLOWED_TRANSITIONS.put(OrderEntry.OrderStatus.FULFILLED, EnumSet.of(
                OrderEntry.OrderStatus.SHIPPED));
        ALLOWED_TRANSITIONS.put(OrderEntry.OrderStatus.SHIPPED, EnumSet.of(
                OrderEntry.OrderStatus.DELIVERED, OrderEntry.OrderStatus.CANCELLED));
        ALLOWED_TRANSITIONS.put(OrderEntry.OrderStatus.DELIVERED, EnumSet.noneOf(OrderEntry.OrderStatus.class));
        ALLOWED_TRANSITIONS.put(OrderEntry.OrderStatus.CANCELLED, EnumSet.noneOf(OrderEntry.OrderStatus.class));
        ALLOWED_TRANSITIONS.put(OrderEntry.OrderStatus.REFUNDED, EnumSet.noneOf(OrderEntry.OrderStatus.class));
    }

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final CartService cartService;
    private final PaymentOptions paymentOptions;
    private final InventoryService inventoryService;

    /**
     * Create order from cart
     */
    @Transactional
    public OrderDTO createOrder(String username, CreateOrderRequest request) {
        log.debug("Creating order for user: {}", username);

        // Get user
        UserEntry user = userRepository.findByuserName(username);
        if (user == null) {
            throw new ResourceNotFoundException("User not found: " + username);
        }

        // No gateway (D4): cash on delivery, or a manual wallet transfer that an admin verifies.
        PaymentOptions.Method method = request.getPaymentInfo() == null ? null
                : paymentOptions.enabled(request.getPaymentInfo().getPaymentMethod()).orElse(null);
        if (method == null) {
            throw new IllegalArgumentException("That payment method is not available");
        }
        WalletTransfer transfer = method.isWallet()
                ? validateTransfer(method, request.getPaymentInfo().getSenderNumber(),
                        request.getPaymentInfo().getTransactionId())
                : null;

        // Get cart
        CartDTO cart = cartService.getUserCart(username);
        if (cart.getTotalItems() == 0) {
            throw new IllegalArgumentException("Your cart is empty");
        }

        // Re-check each product and take its stock now, in one all-or-nothing step.
        inventoryService.reserve(cart.getItems().stream()
                .map(item -> new InventoryService.Line(item.getProductId(), item.getProductName(),
                        item.getUnitPrice(), item.getQuantity() == null ? 0 : item.getQuantity()))
                .toList());

        // Generate order number
        String orderNumber = generateOrderNumber();

        // Create order items from cart items
        List<OrderEntry.OrderItem> orderItems = cart.getItems().stream()
                .map(cartItem -> OrderEntry.OrderItem.builder()
                        .productId(cartItem.getProductId())
                        .productName(cartItem.getProductName())
                        .unitPrice(cartItem.getUnitPrice())
                        .quantity(cartItem.getQuantity())
                        .subtotal(cartItem.getSubtotal())
                        .sellerId(cartItem.getSellerId())
                        .sellerName(cartItem.getSellerName())
                        .productImage(cartItem.getProductImage())
                        .build())
                .collect(Collectors.toList());

        // Create shipping address
        OrderEntry.ShippingAddress shippingAddress = OrderEntry.ShippingAddress.builder()
                .fullName(request.getShippingAddress().getFullName())
                .addressLine1(request.getShippingAddress().getAddressLine1())
                .addressLine2(request.getShippingAddress().getAddressLine2())
                .city(request.getShippingAddress().getCity())
                .state(request.getShippingAddress().getState())
                .zipCode(request.getShippingAddress().getZipCode())
                .country(request.getShippingAddress().getCountry())
                .phoneNumber(request.getShippingAddress().getPhoneNumber())
                .build();

        // Create payment info
        OrderEntry.PaymentInfo paymentInfo = OrderEntry.PaymentInfo.builder()
                .paymentMethod(method.name())
                .paymentStatus(OrderEntry.PaymentStatus.PENDING)
                .accountNumber(paymentOptions.accountNumber(method))
                .senderNumber(transfer == null ? null : transfer.senderNumber())
                .transactionId(transfer == null ? null : transfer.transactionId())
                .build();

        // Create order
        OrderEntry order = OrderEntry.builder()
                .orderNumber(orderNumber)
                .userId(username)
                .userEmail(user.getEmail())
                .items(orderItems)
                .totalAmount(cart.getTotalAmount())
                .totalItems(cart.getTotalItems())
                .status(OrderEntry.OrderStatus.PENDING)
                .shippingAddress(shippingAddress)
                .paymentInfo(paymentInfo)
                .orderedAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .notes(request.getNotes())
                .build();

        // Save order
        order = orderRepository.save(order);

        // Clear cart
        cartService.clearCart(username);

        log.info("Order created successfully: {} for user: {}", orderNumber, username);

        return convertToDTO(order);
    }

    /**
     * Get all orders for a user
     */
    public List<OrderDTO> getUserOrders(String username) {
        log.debug("Getting orders for user: {}", username);

        UserEntry user = userRepository.findByuserName(username);
        if (user == null) {
            throw new ResourceNotFoundException("User not found: " + username);
        }

        List<OrderEntry> orders = orderRepository.findByUserIdOrderByOrderedAtDesc(username);
        return orders.stream()
                .map(this::convertToDTO)
                .collect(Collectors.toList());
    }

    /**
     * Get order by ID
     */
    public OrderDTO getOrderById(String username, String orderId) {
        log.debug("Getting order {} for user: {}", orderId, username);

        UserEntry user = userRepository.findByuserName(username);
        if (user == null) {
            throw new ResourceNotFoundException("User not found: " + username);
        }

        OrderEntry order = orderRepository.findByIdAndUserId(new org.bson.types.ObjectId(orderId), username)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));

        return convertToDTO(order);
    }

    /**
     * Get order by order number
     */
    public OrderDTO getOrderByOrderNumber(String username, String orderNumber) {
        log.debug("Getting order {} for user: {}", orderNumber, username);

        UserEntry user = userRepository.findByuserName(username);
        if (user == null) {
            throw new ResourceNotFoundException("User not found: " + username);
        }

        OrderEntry order = orderRepository.findByOrderNumber(orderNumber)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderNumber));

        // Verify order belongs to user
        if (!order.getUserId().equals(username)) {
            throw new ResourceNotFoundException("Order not found: " + orderNumber);
        }

        return convertToDTO(order);
    }

    /**
     * Cancel order
     */
    @Transactional
    public OrderDTO cancelOrder(String username, String orderId) {
        log.debug("Cancelling order {} for user: {}", orderId, username);

        UserEntry user = userRepository.findByuserName(username);
        if (user == null) {
            throw new ResourceNotFoundException("User not found: " + username);
        }

        OrderEntry order = orderRepository.findByIdAndUserId(new org.bson.types.ObjectId(orderId), username)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));

        // A buyer may cancel only before payment is confirmed.
        if (order.getStatus() != OrderEntry.OrderStatus.PENDING
                && order.getStatus() != OrderEntry.OrderStatus.CONFIRMED) {
            throw new InvalidOrderStateException("Order cannot be cancelled from its current status");
        }
        assertTransition(order.getStatus(), OrderEntry.OrderStatus.CANCELLED, "cancel");

        order.setStatus(OrderEntry.OrderStatus.CANCELLED);
        order.setCancelledAt(LocalDateTime.now());
        order.setCancelledBy(username);
        order.setUpdatedAt(LocalDateTime.now());

        order = orderRepository.save(order);
        inventoryService.release(stockLines(order));

        log.info("Order cancelled: {} for user: {}", orderId, username);

        return convertToDTO(order);
    }

    private static List<InventoryService.Line> stockLines(OrderEntry order) {
        if (order.getItems() == null) {
            return List.of();
        }
        return order.getItems().stream()
                .filter(item -> item.getProductId() != null && item.getQuantity() != null)
                .map(item -> new InventoryService.Line(item.getProductId(), item.getProductName(),
                        item.getUnitPrice(), item.getQuantity()))
                .toList();
    }

    /**
     * Generate unique order number
     */
    private String generateOrderNumber() {
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        String random = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        return "ORD-" + timestamp + "-" + random;
    }

    /**
     * Convert OrderEntry to OrderDTO
     */
    private OrderDTO convertToDTO(OrderEntry order) {
        return OrderDTO.builder()
                .id(order.getId().toString())
                .version(order.getVersion())
                .orderNumber(order.getOrderNumber())
                .userId(order.getUserId())
                .userEmail(order.getUserEmail())
                .items(order.getItems().stream()
                        .map(this::convertItemToDTO)
                        .collect(Collectors.toList()))
                .totalAmount(order.getTotalAmount())
                .totalItems(order.getTotalItems())
                .status(order.getStatus())
                .shippingAddress(convertShippingAddressToDTO(order.getShippingAddress()))
                .paymentInfo(convertPaymentInfoToDTO(order.getPaymentInfo()))
                .orderedAt(order.getOrderedAt())
                .updatedAt(order.getUpdatedAt())
                .deliveredAt(order.getDeliveredAt())
                .paidAt(order.getPaidAt())
                .fulfilledAt(order.getFulfilledAt())
                .cancelledAt(order.getCancelledAt())
                .cancelledBy(order.getCancelledBy())
                .notes(order.getNotes())
                .build();
    }

    private OrderDTO.OrderItemDTO convertItemToDTO(OrderEntry.OrderItem item) {
        return OrderDTO.OrderItemDTO.builder()
                .productId(item.getProductId())
                .productName(item.getProductName())
                .unitPrice(item.getUnitPrice())
                .quantity(item.getQuantity())
                .subtotal(item.getSubtotal())
                .sellerId(item.getSellerId())
                .sellerName(item.getSellerName())
                .productImage(item.getProductImage())
                .build();
    }

    private OrderDTO.ShippingAddressDTO convertShippingAddressToDTO(OrderEntry.ShippingAddress address) {
        if (address == null) return null;
        return OrderDTO.ShippingAddressDTO.builder()
                .fullName(address.getFullName())
                .addressLine1(address.getAddressLine1())
                .addressLine2(address.getAddressLine2())
                .city(address.getCity())
                .state(address.getState())
                .zipCode(address.getZipCode())
                .country(address.getCountry())
                .phoneNumber(address.getPhoneNumber())
                .build();
    }

    /**
     * Confirm that an order's payment was received. Cash on delivery may be confirmed by the seller of
     * an item or an admin; a wallet transfer goes to the shop's number, so only an admin, who can see
     * it in the wallet app, may confirm it. A buyer can never mark their own order as PAID (D4).
     */
    @Transactional
    public OrderDTO confirmPayment(String username, String orderId) {
        log.debug("Confirming payment for order {} by user: {}", orderId, username);

        UserEntry user = userRepository.findByuserName(username);
        if (user == null) {
            throw new ResourceNotFoundException("User not found: " + username);
        }

        OrderEntry order = orderRepository.findById(new org.bson.types.ObjectId(orderId))
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));
        if (isWalletPayment(order)) {
            assertAdmin(user, "confirm a mobile wallet payment for");
        } else {
            assertSellerOrAdmin(user, order, "confirm cash payment");
        }
        assertTransition(order.getStatus(), OrderEntry.OrderStatus.PAID, "confirm payment");

        LocalDateTime now = LocalDateTime.now();
        order.setStatus(OrderEntry.OrderStatus.PAID);
        order.setPaidAt(now);
        order.setUpdatedAt(now);
        if (order.getPaymentInfo() == null) {
            order.setPaymentInfo(OrderEntry.PaymentInfo.builder().paymentMethod(CASH_ON_DELIVERY).build());
        }
        order.getPaymentInfo().setPaymentStatus(OrderEntry.PaymentStatus.COMPLETED);
        order.getPaymentInfo().setPaidAt(now);
        order.getPaymentInfo().setReviewedBy(username);
        order.getPaymentInfo().setReviewedAt(now);
        order.getPaymentInfo().setReviewNote(null);

        orderRepository.save(order);
        log.info("Payment confirmed for order {} by user: {}", orderId, username);
        return convertToDTO(order);
    }

    /**
     * Admin: the wallet transfer could not be found or did not match. The order stays open so the
     * buyer can correct the transaction ID; the note tells them what was wrong.
     */
    @Transactional
    public OrderDTO rejectPayment(String username, String orderId, String note) {
        UserEntry user = userRepository.findByuserName(username);
        if (user == null) {
            throw new ResourceNotFoundException("User not found: " + username);
        }
        assertAdmin(user, "reject a payment for");
        OrderEntry order = orderRepository.findById(new org.bson.types.ObjectId(orderId))
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        if (!isWalletPayment(order)
                || order.getPaymentInfo().getPaymentStatus() != OrderEntry.PaymentStatus.PENDING
                || order.getStatus() != OrderEntry.OrderStatus.PENDING) {
            throw new InvalidOrderStateException("Only a pending wallet payment can be rejected");
        }
        LocalDateTime now = LocalDateTime.now();
        String reason = note == null || note.isBlank() ? "We could not find this transaction" : note.trim();
        order.getPaymentInfo().setPaymentStatus(OrderEntry.PaymentStatus.FAILED);
        order.getPaymentInfo().setReviewedBy(username);
        order.getPaymentInfo().setReviewedAt(now);
        order.getPaymentInfo().setReviewNote(reason.length() > 200 ? reason.substring(0, 200) : reason);
        order.setUpdatedAt(now);
        orderRepository.save(order);
        log.info("Wallet payment rejected for order {} by admin {}", orderId, username);
        return convertToDTO(order);
    }

    /**
     * Buyer: correct the wallet number or transaction ID of an unpaid order, for example after a
     * rejection. The payment goes back to PENDING for an admin to check again.
     */
    @Transactional
    public OrderDTO resubmitPayment(String username, String orderId, String senderNumber, String transactionId) {
        OrderEntry order = orderRepository.findByIdAndUserId(new org.bson.types.ObjectId(orderId), username)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        if (!isWalletPayment(order)
                || order.getStatus() != OrderEntry.OrderStatus.PENDING
                || order.getPaymentInfo().getPaymentStatus() == OrderEntry.PaymentStatus.COMPLETED) {
            throw new InvalidOrderStateException("Payment details can only be changed on an unpaid wallet order");
        }
        PaymentOptions.Method method = PaymentOptions.Method.valueOf(order.getPaymentInfo().getPaymentMethod());
        boolean sameId = transactionId != null
                && transactionId.trim().equalsIgnoreCase(order.getPaymentInfo().getTransactionId());
        WalletTransfer transfer = sameId
                ? new WalletTransfer(requireMobile(senderNumber), order.getPaymentInfo().getTransactionId())
                : validateTransfer(method, senderNumber, transactionId);

        order.getPaymentInfo().setSenderNumber(transfer.senderNumber());
        order.getPaymentInfo().setTransactionId(transfer.transactionId());
        order.getPaymentInfo().setPaymentStatus(OrderEntry.PaymentStatus.PENDING);
        order.getPaymentInfo().setReviewNote(null);
        order.setUpdatedAt(LocalDateTime.now());
        orderRepository.save(order);
        log.info("Buyer resubmitted wallet payment details for order {}", orderId);
        return convertToDTO(order);
    }

    private record WalletTransfer(String senderNumber, String transactionId) {
    }

    private WalletTransfer validateTransfer(PaymentOptions.Method method, String senderNumber, String transactionId) {
        String sender = requireMobile(senderNumber);
        String trxId = PaymentOptions.normalizeTransactionId(transactionId);
        if (trxId == null) {
            throw new IllegalArgumentException("Enter the transaction ID from your " + method.label() + " app");
        }
        // One transfer pays for one order: stops a single TrxID being reused across orders.
        if (orderRepository.existsByPaymentInfoPaymentMethodAndPaymentInfoTransactionId(method.name(), trxId)) {
            throw new IllegalArgumentException("This transaction ID has already been used for another order");
        }
        return new WalletTransfer(sender, trxId);
    }

    private static String requireMobile(String raw) {
        String number = PaymentOptions.normalizeMobile(raw);
        if (number == null) {
            throw new IllegalArgumentException("Enter the 11-digit mobile number you paid from, like 01712345678");
        }
        return number;
    }

    private static boolean isWalletPayment(OrderEntry order) {
        if (order.getPaymentInfo() == null || order.getPaymentInfo().getPaymentMethod() == null) {
            return false;
        }
        try {
            return PaymentOptions.Method.valueOf(order.getPaymentInfo().getPaymentMethod()).isWallet();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static void assertAdmin(UserEntry user, String action) {
        if (user.getRoles() == null || !user.getRoles().contains("ADMIN")) {
            throw new ForbiddenException("Only an administrator can " + action + " this order");
        }
    }

    /** Reuse the seller/admin rule for every post-payment seller action. */
    private void assertSellerOrAdmin(UserEntry user, OrderEntry order, String action) {
        boolean isAdmin = user.getRoles() != null && user.getRoles().contains("ADMIN");
        boolean isSeller = order.getItems() != null && order.getItems().stream()
                .anyMatch(item -> user.getId() != null
                        && user.getId().toHexString().equals(item.getSellerId()));
        if (!isAdmin && !isSeller) {
            throw new ForbiddenException("Only the seller or an administrator can " + action + " this order");
        }
    }

    /** Enforces P2-05's status graph regardless of which endpoint was called. */
    private void assertTransition(OrderEntry.OrderStatus from,
                                  OrderEntry.OrderStatus to,
                                  String action) {
        Set<OrderEntry.OrderStatus> targets = ALLOWED_TRANSITIONS.get(from);
        if (targets == null || !targets.contains(to)) {
            throw new InvalidOrderStateException(
                    "Cannot " + action + " an order in status " + from);
        }
    }

    /**
     * Fulfill an order (seller action)
     */
    @Transactional
    public OrderDTO fulfillOrder(String username, String orderId) {
        log.debug("Fulfilling order {} for user: {}", orderId, username);

        UserEntry user = userRepository.findByuserName(username);
        if (user == null) {
            throw new ResourceNotFoundException("User not found: " + username);
        }

        OrderEntry order = orderRepository.findById(new org.bson.types.ObjectId(orderId))
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));

        // Only a seller of one of the order's items (or an admin) may fulfill it.
        assertSellerOrAdmin(user, order, "fulfill");
        assertTransition(order.getStatus(), OrderEntry.OrderStatus.FULFILLED, "fulfill");

        order.setStatus(OrderEntry.OrderStatus.FULFILLED);
        order.setFulfilledAt(LocalDateTime.now());
        order.setUpdatedAt(LocalDateTime.now());
        orderRepository.save(order);
        
        log.info("Order {} fulfilled successfully by user: {}", orderId, username);
        return convertToDTO(order);
    }

    /**
     * Get all orders (admin only)
     */
    public List<OrderDTO> getAllOrders() {
        log.debug("Getting all orders");

        List<OrderEntry> orders = orderRepository.findAll();
        return orders.stream()
                .map(this::convertToDTO)
                .toList();
    }

    /**
     * Admin cancel order
     */
    @Transactional
    public OrderDTO adminCancelOrder(String adminUsername, String orderId) {
        log.debug("Admin cancelling order {} by user: {}", orderId, adminUsername);

        UserEntry admin = userRepository.findByuserName(adminUsername);
        if (admin == null) {
            throw new ResourceNotFoundException("Admin user not found: " + adminUsername);
        }

        // Check if user is admin
        if (admin.getRoles() == null || !admin.getRoles().contains("ADMIN")) {
            throw new ForbiddenException("Only administrators can cancel orders");
        }

        OrderEntry order = orderRepository.findById(new org.bson.types.ObjectId(orderId))
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));

        // Terminal states (including REFUNDED) cannot be cancelled.
        assertTransition(order.getStatus(), OrderEntry.OrderStatus.CANCELLED, "cancel");

        order.setStatus(OrderEntry.OrderStatus.CANCELLED);
        order.setCancelledAt(LocalDateTime.now());
        order.setCancelledBy(adminUsername);
        order.setUpdatedAt(LocalDateTime.now());
        orderRepository.save(order);
        inventoryService.release(stockLines(order));
        
        log.info("Order {} cancelled by admin: {}", orderId, adminUsername);
        return convertToDTO(order);
    }

    private OrderDTO.PaymentInfoDTO convertPaymentInfoToDTO(OrderEntry.PaymentInfo paymentInfo) {
        if (paymentInfo == null) return null;
        return OrderDTO.PaymentInfoDTO.builder()
                .paymentMethod(paymentInfo.getPaymentMethod())
                .paymentStatus(paymentInfo.getPaymentStatus())
                .paidAt(paymentInfo.getPaidAt())
                .accountNumber(paymentInfo.getAccountNumber())
                .senderNumber(paymentInfo.getSenderNumber())
                .transactionId(paymentInfo.getTransactionId())
                .reviewedAt(paymentInfo.getReviewedAt())
                .reviewNote(paymentInfo.getReviewNote())
                .build();
    }
}

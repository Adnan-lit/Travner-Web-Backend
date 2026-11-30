package org.adnan.travner.entry;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.bson.types.ObjectId;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.mapping.Document;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Entity representing a customer order
 */
@Document(collection = "orders")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderEntry {

    @Id
    private ObjectId id;

    /** Optimistic lock for status transitions; Spring Data increments it on save. */
    @Version
    private Long version;

    private String orderNumber;
    private String userId;
    private String userEmail;

    @Builder.Default
    private List<OrderItem> items = new ArrayList<>();

    private BigDecimal totalAmount;
    private Integer totalItems;

    private OrderStatus status;

    private ShippingAddress shippingAddress;
    private PaymentInfo paymentInfo;

    private LocalDateTime orderedAt;
    private LocalDateTime updatedAt;
    private LocalDateTime deliveredAt;
    private LocalDateTime paidAt;
    private LocalDateTime fulfilledAt;
    private LocalDateTime cancelledAt;
    private String cancelledBy;

    private String notes;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class OrderItem {
        private String productId;
        private String productName;
        private BigDecimal unitPrice;
        private Integer quantity;
        private BigDecimal subtotal;
        private String sellerId;
        private String sellerName;
        private String productImage;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ShippingAddress {
        private String fullName;
        private String addressLine1;
        private String addressLine2;
        private String city;
        private String state;
        private String zipCode;
        private String country;
        private String phoneNumber;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PaymentInfo {
        private String paymentMethod;
        private PaymentStatus paymentStatus;
        private LocalDateTime paidAt;
        /** Wallet payments: the shop number the buyer was asked to pay, captured at checkout. */
        private String accountNumber;
        /** Wallet payments: the buyer's wallet number and the transaction ID they entered. */
        private String senderNumber;
        private String transactionId;
        /** Who confirmed or rejected the payment, when, and why it was rejected. */
        private String reviewedBy;
        private LocalDateTime reviewedAt;
        private String reviewNote;
    }

    public enum OrderStatus {
        PENDING,
        PAID,
        CONFIRMED,
        PROCESSING,
        FULFILLED,
        SHIPPED,
        DELIVERED,
        CANCELLED,
        REFUNDED
    }

    public enum PaymentStatus {
        PENDING,
        COMPLETED,
        FAILED,
        REFUNDED
    }
}


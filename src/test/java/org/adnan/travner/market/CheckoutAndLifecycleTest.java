package org.adnan.travner.market;

import org.adnan.travner.TravnerApplication;
import org.adnan.travner.config.BaseIntegrationTest;
import org.adnan.travner.dto.AddToCartRequest;
import org.adnan.travner.dto.CreateOrderRequest;
import org.adnan.travner.dto.OrderDTO;
import org.adnan.travner.entry.OrderEntry;
import org.adnan.travner.entry.ProductEntry;
import org.adnan.travner.entry.UserEntry;
import org.adnan.travner.repository.CartRepository;
import org.adnan.travner.repository.OrderRepository;
import org.adnan.travner.repository.ProductRepository;
import org.adnan.travner.repository.UserRepository;
import org.adnan.travner.service.CartService;
import org.adnan.travner.service.OrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Checkout with a manual bKash transfer, end to end on a real MongoDB replica set (transactions on):
 * cart to order, duplicate transaction IDs refused, admin rejects, buyer corrects, admin confirms.
 */
@SpringBootTest(classes = TravnerApplication.class, properties = "app.payment.bkash.number=01712345678")
@ActiveProfiles("test")
class CheckoutAndLifecycleTest extends BaseIntegrationTest {

    @Autowired private OrderService orderService;
    @Autowired private CartService cartService;
    @Autowired private UserRepository userRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private CartRepository cartRepository;
    @Autowired private OrderRepository orderRepository;

    private String productId;

    @BeforeEach
    void setUp() {
        orderRepository.deleteAll();
        cartRepository.deleteAll();
        productRepository.deleteAll();
        userRepository.deleteAll();

        UserEntry seller = userRepository.save(UserEntry.builder()
                .userName("seller").email("seller@example.com").roles(List.of("USER")).active(true).build());
        userRepository.save(UserEntry.builder()
                .userName("buyer").email("buyer@example.com").roles(List.of("USER")).active(true).build());
        userRepository.save(UserEntry.builder()
                .userName("admin").email("admin@example.com").roles(List.of("USER", "ADMIN")).active(true).build());

        ProductEntry scarf = new ProductEntry();
        scarf.setName("Jamdani scarf");
        scarf.setPrice(new BigDecimal("1200"));
        scarf.setCategory("Crafts");
        scarf.setStockQuantity(5);
        scarf.setIsAvailable(true);
        scarf.setSellerId(seller.getId().toHexString());
        scarf.setSellerUsername("seller");
        productId = productRepository.save(scarf).getId().toHexString();
    }

    @Test
    void bkashOrderIsVerifiedByAnAdminBeforeItCountsAsPaid() {
        OrderDTO order = checkout("buyer", "01812345678", "8N7A6D5Q4W");
        assertThat(order.getStatus()).isEqualTo(OrderEntry.OrderStatus.PENDING);
        assertThat(order.getPaymentInfo().getPaymentStatus()).isEqualTo(OrderEntry.PaymentStatus.PENDING);
        assertThat(order.getPaymentInfo().getAccountNumber()).isEqualTo("01712345678");
        assertThat(cartService.getUserCart("buyer").getTotalItems()).isZero();

        // The same transfer cannot pay for a second order
        assertThatThrownBy(() -> checkout("buyer", "01812345678", "8n7a6d5q4w"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("already been used");

        OrderDTO rejected = orderService.rejectPayment("admin", order.getId(), "No transfer with this ID");
        assertThat(rejected.getPaymentInfo().getPaymentStatus()).isEqualTo(OrderEntry.PaymentStatus.FAILED);

        OrderDTO resubmitted = orderService.resubmitPayment("buyer", order.getId(), "01812345678", "9X8Y7Z6W5V");
        assertThat(resubmitted.getPaymentInfo().getPaymentStatus()).isEqualTo(OrderEntry.PaymentStatus.PENDING);

        OrderDTO paid = orderService.confirmPayment("admin", order.getId());
        assertThat(paid.getStatus()).isEqualTo(OrderEntry.OrderStatus.PAID);
        assertThat(paid.getPaymentInfo().getPaymentStatus()).isEqualTo(OrderEntry.PaymentStatus.COMPLETED);
        assertThat(orderRepository.findByPaymentInfoPaymentStatus(OrderEntry.PaymentStatus.COMPLETED)).hasSize(1);
    }

    @Test
    void walletWithoutAConfiguredNumberIsRefused() {
        cartService.addToCart("buyer", AddToCartRequest.builder().productId(productId).quantity(1).build());

        assertThatThrownBy(() -> orderService.createOrder("buyer", request("NAGAD", "01812345678", "8N7A6D5Q4W")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(orderRepository.count()).isZero();
    }

    private OrderDTO checkout(String username, String sender, String transactionId) {
        cartService.addToCart(username, AddToCartRequest.builder().productId(productId).quantity(1).build());
        return orderService.createOrder(username, request("BKASH", sender, transactionId));
    }

    private static CreateOrderRequest request(String method, String sender, String transactionId) {
        return CreateOrderRequest.builder()
                .shippingAddress(CreateOrderRequest.ShippingAddressRequest.builder()
                        .fullName("Rafi Ahmed").addressLine1("House 12, Road 5, Zindabazar").city("Sylhet")
                        .state("Sylhet").zipCode("3100").country("Bangladesh").phoneNumber("01812345678").build())
                .paymentInfo(CreateOrderRequest.PaymentInfoRequest.builder()
                        .paymentMethod(method).senderNumber(sender).transactionId(transactionId).build())
                .build();
    }
}

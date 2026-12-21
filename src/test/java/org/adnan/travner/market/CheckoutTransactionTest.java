package org.adnan.travner.market;

import org.adnan.travner.TravnerApplication;
import org.adnan.travner.config.BaseIntegrationTest;
import org.adnan.travner.config.DatabaseIndexInitializer;
import org.adnan.travner.dto.AddToCartRequest;
import org.adnan.travner.dto.CartDTO;
import org.adnan.travner.dto.CreateOrderRequest;
import org.adnan.travner.dto.OrderDTO;
import org.adnan.travner.entry.ProductEntry;
import org.adnan.travner.entry.UserEntry;
import org.adnan.travner.exception.ExceptionResponses;
import org.adnan.travner.repository.CartRepository;
import org.adnan.travner.repository.OrderRepository;
import org.adnan.travner.repository.ProductRepository;
import org.adnan.travner.repository.UserRepository;
import org.adnan.travner.service.CartService;
import org.adnan.travner.service.OrderService;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.CollectionOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.data.mongodb.core.schema.MongoJsonSchema;
import org.springframework.http.HttpStatusCode;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checkout is all-or-nothing: the stock reservation, the order and the emptied cart
 * commit together or not at all (C1).
 */
@SpringBootTest(classes = TravnerApplication.class, properties = "app.payment.bkash.number=01712345678")
@ActiveProfiles("test")
class CheckoutTransactionTest extends BaseIntegrationTest {

    @Autowired private OrderService orderService;
    @Autowired private CartService cartService;
    @Autowired private UserRepository userRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private CartRepository cartRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private MongoTemplate mongoTemplate;
    @Autowired private DatabaseIndexInitializer databaseIndexInitializer;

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
                .userName("buyera").email("buyera@example.com").roles(List.of("USER")).active(true).build());
        userRepository.save(UserEntry.builder()
                .userName("buyerb").email("buyerb@example.com").roles(List.of("USER")).active(true).build());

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

    @AfterEach
    void dropOrders() throws Exception {
        mongoTemplate.dropCollection("orders"); // removes the validator installed below
        // Later test classes share this database and the cached context: put the orders indexes back.
        databaseIndexInitializer.run(null);
    }

    @Test
    void failedOrderSaveRollsBackStockReservation() {
        // stock 5
        addToCart("buyera", 2);
        mongoTemplate.dropCollection("orders");
        mongoTemplate.createCollection("orders", CollectionOptions.empty()
                .schema(MongoJsonSchema.builder().required("__never_present__").build()));

        RuntimeException thrown = assertThrows(RuntimeException.class,
                () -> checkout("buyera", "01811111111", "RB1A2B3C4D"));
        assertFalse(thrown instanceof IllegalArgumentException,
                "checkout must fail when saving the order, not in validation: " + thrown);

        assertEquals(5, stockOf(productId));
        assertEquals(2, cartQuantity("buyera", productId));
        assertEquals(0, orderRepository.count());
    }

    @RepeatedTest(5)
    void concurrentCheckoutOfLastUnit_oneOrderNoServerError() throws Exception {
        setStock(1);
        addToCart("buyera", 1);
        addToCart("buyerb", 1);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Object> a = pool.submit(() -> race(start, "buyera", "01811111111", "CA1B2C3D4E"));
            Future<Object> b = pool.submit(() -> race(start, "buyerb", "01822222222", "CB1B2C3D4E"));
            start.countDown();

            Map<String, Object> outcomes = new HashMap<>();
            outcomes.put("buyera", a.get(30, TimeUnit.SECONDS));
            outcomes.put("buyerb", b.get(30, TimeUnit.SECONDS));

            long successes = outcomes.values().stream().filter(OrderDTO.class::isInstance).count();
            assertEquals(1, successes, "exactly one buyer gets the last unit: " + outcomes);

            String loser = outcomes.get("buyera") instanceof Throwable ? "buyera" : "buyerb";
            Throwable failure = (Throwable) outcomes.get(loser);
            HttpStatusCode status = ExceptionResponses.from(failure).getStatusCode();
            assertTrue(status.is4xxClientError(), "losing buyer must get a 4xx, got " + status + " for " + failure);

            assertEquals(0, stockOf(productId));
            assertEquals(1, orderRepository.count());
            assertEquals(1, cartQuantity(loser, productId), "the losing buyer keeps their cart");
        } finally {
            pool.shutdownNow();
        }
    }

    private Object race(CountDownLatch start, String username, String sender, String transactionId)
            throws InterruptedException {
        start.await();
        try {
            return checkout(username, sender, transactionId);
        } catch (Throwable t) {
            return t;
        }
    }

    private void addToCart(String username, int quantity) {
        cartService.addToCart(username, AddToCartRequest.builder().productId(productId).quantity(quantity).build());
    }

    private OrderDTO checkout(String username, String sender, String transactionId) {
        return orderService.createOrder(username, request("BKASH", sender, transactionId));
    }

    private void setStock(int stock) {
        mongoTemplate.updateFirst(Query.query(Criteria.where("_id").is(new ObjectId(productId))),
                Update.update("stock_quantity", stock), ProductEntry.class);
    }

    private int stockOf(String id) {
        return mongoTemplate.findById(new ObjectId(id), ProductEntry.class).getStockQuantity();
    }

    private int cartQuantity(String username, String id) {
        CartDTO cart = cartService.getUserCart(username);
        return cart.getItems() == null ? 0 : cart.getItems().stream()
                .filter(item -> id.equals(item.getProductId()))
                .mapToInt(item -> item.getQuantity() == null ? 0 : item.getQuantity())
                .sum();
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

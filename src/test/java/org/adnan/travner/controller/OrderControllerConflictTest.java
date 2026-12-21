package org.adnan.travner.controller;

import org.adnan.travner.exception.ErrorCode;
import org.adnan.travner.exception.GlobalExceptionHandler;
import org.adnan.travner.service.OrderService;
import org.adnan.travner.web.ValidObjectIdArgumentResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.TransientClientSessionException;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * With MongoDB transactions on, two requests changing the same order or product make one
 * transaction abort with a write conflict. Every order write must answer that with 409 and
 * a retry message (C1), not with its own catch-all 400 or 500.
 */
@ExtendWith(MockitoExtension.class)
class OrderControllerConflictTest {

    private static final String ORDER_ID = "507f1f77bcf86cd799439011";

    @Mock
    private OrderService orderService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new OrderController(orderService))
                .setCustomArgumentResolvers(new ValidObjectIdArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"create", "cancel", "confirm-payment", "fulfill", "admin-cancel"})
    void writeConflictIs409(String action) throws Exception {
        TransientClientSessionException conflict =
                new TransientClientSessionException("Command failed with error 112 (WriteConflict)", null);
        MockHttpServletRequestBuilder request = switch (action) {
            case "create" -> {
                when(orderService.createOrder(anyString(), any())).thenThrow(conflict);
                yield post("/api/market/orders").contentType(MediaType.APPLICATION_JSON).content("""
                        {"shippingAddress":{"fullName":"Rafi Ahmed","addressLine1":"House 12, Road 5",
                          "city":"Sylhet","state":"Sylhet","zipCode":"3100","country":"Bangladesh",
                          "phoneNumber":"01812345678"},
                         "paymentInfo":{"paymentMethod":"COD"}}
                        """);
            }
            case "cancel" -> {
                when(orderService.cancelOrder(anyString(), anyString())).thenThrow(conflict);
                yield post("/api/market/orders/" + ORDER_ID + "/cancel");
            }
            case "confirm-payment" -> {
                when(orderService.confirmPayment(anyString(), anyString())).thenThrow(conflict);
                yield post("/api/market/orders/" + ORDER_ID + "/confirm-payment");
            }
            case "fulfill" -> {
                when(orderService.fulfillOrder(anyString(), anyString())).thenThrow(conflict);
                yield post("/api/market/orders/" + ORDER_ID + "/fulfill");
            }
            case "admin-cancel" -> {
                when(orderService.adminCancelOrder(anyString(), anyString())).thenThrow(conflict);
                yield post("/api/market/orders/" + ORDER_ID + "/admin-cancel");
            }
            default -> throw new IllegalArgumentException(action);
        };

        mockMvc.perform(request.principal(new UsernamePasswordAuthenticationToken("buyera", null, List.of())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(ErrorCode.CONFLICT.value()));
    }
}

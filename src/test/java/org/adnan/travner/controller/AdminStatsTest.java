package org.adnan.travner.controller;

import org.adnan.travner.config.ClientAddressResolver;
import org.adnan.travner.config.RateLimitDecision;
import org.adnan.travner.config.RateLimiter;
import org.adnan.travner.entry.UserEntry;
import org.adnan.travner.repository.PostRepository;
import org.adnan.travner.repository.UserRepository;
import org.adnan.travner.service.PostService;
import org.adnan.travner.service.ProductService;
import org.adnan.travner.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AdminController.class)
@Import(org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration.class)
class AdminStatsTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean private PostRepository postRepository;
    @MockBean private UserRepository userRepository;
    @MockBean private MongoTemplate mongoTemplate;
    @MockBean private UserService userService;
    @MockBean private PostService postService;
    @MockBean private ProductService productService;
    @MockBean private PasswordEncoder passwordEncoder;
    @MockBean private RateLimiter rateLimiter;
    @MockBean private ClientAddressResolver clientAddressResolver;

    @BeforeEach
    void allowRequests() {
        when(rateLimiter.isApiAllowed(anyString())).thenReturn(true);
        when(rateLimiter.allowApi(anyString())).thenReturn(RateLimitDecision.permit());
        when(clientAddressResolver.resolveClientIp(any())).thenReturn("127.0.0.1");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void statsIncludeNewUsersTodayAndOverTheLastSevenDays() throws Exception {
        LocalDateTime startOfToday = LocalDate.now().atStartOfDay();
        when(userRepository.count()).thenReturn(40L);
        when(mongoTemplate.count(any(Query.class), eq(UserEntry.class))).thenAnswer(invocation -> {
            Object createdAt = invocation.<Query>getArgument(0).getQueryObject().get("createdAt");
            if (createdAt == null) {
                return 10L; // admin/active counts
            }
            Object from = ((org.bson.Document) createdAt).get("$gte");
            if (startOfToday.equals(from)) {
                return 2L;
            }
            if (startOfToday.minusDays(6).equals(from)) {
                return 9L;
            }
            return -1L;
        });

        mockMvc.perform(get("/api/admin/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalUsers").value(40))
                .andExpect(jsonPath("$.data.newUsersToday").value(2))
                .andExpect(jsonPath("$.data.newUsersThisWeek").value(9));
    }
}

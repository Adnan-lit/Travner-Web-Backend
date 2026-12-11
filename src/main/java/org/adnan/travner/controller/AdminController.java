package org.adnan.travner.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.adnan.travner.dto.ApiResponse;
import org.adnan.travner.dto.PostDTO;
import org.adnan.travner.entry.UserEntry;
import org.adnan.travner.exception.ExceptionResponses;
import org.adnan.travner.repository.PostRepository;
import org.adnan.travner.repository.UserRepository;
import org.adnan.travner.service.PostService;
import org.adnan.travner.service.ProductService;
import org.adnan.travner.util.RequestValidation;
import org.adnan.travner.web.ValidObjectId;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Admin controller for maintenance operations and user management
 */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
@Slf4j
public class AdminController {

    private static final Set<String> POST_SORT_FIELDS = Set.of(
            "createdAt", "updatedAt", "title", "location", "category",
            "published", "upvotes", "downvotes", "commentCount");

    private final PostRepository postRepository;
    private final UserRepository userRepository;
    private final MongoTemplate mongoTemplate;
    private final PostService postService;
    private final ProductService productService;
    private final org.springframework.beans.factory.ObjectProvider<org.springframework.cache.CacheManager> cacheManagers;

    /**
     * Check if user has admin role
     */
    private boolean isAdmin(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(auth -> auth.getAuthority().equals("ROLE_ADMIN"));
    }

    // ===========================================
    // CONTENT MANAGEMENT
    // ===========================================

    /**
     * Get all posts with admin details
     */
    @GetMapping("/posts")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getAllPosts(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "desc") String direction,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            Authentication authentication) {

        if (!isAdmin(authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error("Admin access required"));
        }

        Pageable pageable = RequestValidation.pageable(page, size, sortBy, direction, POST_SORT_FIELDS, "createdAt");

        try {
            // Use PostService to get posts with pagination
            Page<PostDTO> posts = postService.getAllPosts(pageable);
            
            Map<String, Object> response = new HashMap<>();
            response.put("content", posts.getContent());
            response.put("totalElements", posts.getTotalElements());
            response.put("totalPages", posts.getTotalPages());
            response.put("currentPage", posts.getNumber());
            response.put("size", posts.getSize());
            response.put("first", posts.isFirst());
            response.put("last", posts.isLast());

            return ResponseEntity.ok(ApiResponse.success("Posts retrieved successfully", response));

        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Delete any post (admin override)
     */
    @DeleteMapping("/posts/{postId}")
    public ResponseEntity<ApiResponse<String>> deletePost(
            @ValidObjectId("postId") String postId,
            Authentication authentication) {
        
        if (!isAdmin(authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error("Admin access required"));
        }

        try {
            postService.deletePost(postId, authentication.getName());

            log.info("Admin {} deleted post {}", authentication.getName(), postId);

            return ResponseEntity.ok(ApiResponse.success("Post deleted successfully", null));

        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    // ===========================================
    // SYSTEM STATISTICS
    // ===========================================

    /**
     * Get statistics about posts and media
     */
    @GetMapping("/stats/posts")
    public ResponseEntity<ApiResponse<Object>> getPostStats(Authentication authentication) {
        if (!isAdmin(authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error("Admin access required"));
        }

        try {
            long totalPosts = postRepository.count();
            long postsWithMedia = mongoTemplate.count(
                new Query(Criteria.where("mediaUrls").exists(true).ne(Arrays.asList())), 
                "posts"
            );
            long postsWithInvalidMedia = mongoTemplate.count(
                new Query(Criteria.where("mediaUrls").in(Arrays.asList("/api/media/null", "null"))), 
                "posts"
            );

            Map<String, Object> stats = new HashMap<>();
            stats.put("totalPosts", totalPosts);
            stats.put("postsWithMedia", postsWithMedia);
            stats.put("postsWithInvalidMedia", postsWithInvalidMedia);
            
            return ResponseEntity.ok(ApiResponse.success("Post statistics retrieved", stats));

        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Get system statistics
     */
    @GetMapping("/stats")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getSystemStats(Authentication authentication) {
        if (!isAdmin(authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error("Admin access required"));
        }

        try {
            long totalUsers = userRepository.count();
            long adminUsers = mongoTemplate.count(
                new Query(Criteria.where("roles").in("ADMIN")), 
                UserEntry.class
            );
            long activeUsers = mongoTemplate.count(
                new Query(Criteria.where("active").is(true)), 
                UserEntry.class
            );
            // createdAt is written with LocalDateTime.now() (server zone), so
            // compare in the same zone. "This week" is a rolling 7 days.
            java.time.LocalDateTime startOfToday = java.time.LocalDate.now().atStartOfDay();
            long newUsersToday = mongoTemplate.count(
                new Query(Criteria.where("createdAt").gte(startOfToday)),
                UserEntry.class
            );
            long newUsersThisWeek = mongoTemplate.count(
                new Query(Criteria.where("createdAt").gte(startOfToday.minusDays(6))),
                UserEntry.class
            );
            long totalPosts = postRepository.count();
            
            // Get product count if ProductService is available
            long totalProducts = 0;
            try {
                totalProducts = productService.getProductCount();
            } catch (Exception e) {
                log.warn("Could not get product count: {}", e.getMessage());
            }

            Map<String, Object> stats = new HashMap<>();
            stats.put("totalUsers", totalUsers);
            stats.put("adminUsers", adminUsers);
            stats.put("activeUsers", activeUsers);
            stats.put("newUsersToday", newUsersToday);
            stats.put("newUsersThisWeek", newUsersThisWeek);
            stats.put("totalPosts", totalPosts);
            stats.put("totalProducts", totalProducts);
            
            return ResponseEntity.ok(ApiResponse.success("System statistics retrieved", stats));

        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    // ===========================================
    // MAINTENANCE OPERATIONS
    // ===========================================

    /**
     * Clean up invalid media URLs from posts
     */
    @PostMapping("/cleanup/media-urls")
    public ResponseEntity<ApiResponse<String>> cleanupInvalidMediaUrls(Authentication authentication) {
        if (!isAdmin(authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error("Admin access required"));
        }

        try {
            // Find posts with invalid media URLs
            Query query = new Query(Criteria.where("mediaUrls").in(Arrays.asList("/api/media/null", "null")));
            long countBefore = mongoTemplate.count(query, "posts");
            
            log.info("Found {} posts with invalid media URLs", countBefore);

            // Remove invalid media URLs
            Update update = new Update().pull("mediaUrls", new org.springframework.data.mongodb.core.query.Criteria().in(Arrays.asList("/api/media/null", "null")));
            mongoTemplate.updateMulti(query, update, "posts");

            // Set empty mediaUrls for posts that only had invalid URLs
            Query emptyQuery = new Query(Criteria.where("mediaUrls").size(0));
            mongoTemplate.updateMulti(emptyQuery, new Update().set("mediaUrls", Arrays.asList()), "posts");

            // Verify cleanup
            long countAfter = mongoTemplate.count(query, "posts");
            
            log.info("Cleanup completed. {} posts still have invalid media URLs", countAfter);

            return ResponseEntity.ok(ApiResponse.success(
                String.format("Cleanup completed. Removed invalid media URLs from %d posts", countBefore - countAfter), 
                null
            ));

        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    // ===========================================
    // ENHANCED ADMIN FEATURES
    // ===========================================

    /**
     * Get comprehensive dashboard data
     */
    @GetMapping("/dashboard")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDashboardData(
            @RequestParam(defaultValue = "week") String timeframe,
            Authentication authentication) {
        
        if (!isAdmin(authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error("Admin access required"));
        }

        try {
            Map<String, Object> dashboard = new HashMap<>();
            
            // User statistics
            long totalUsers = userRepository.count();
            long activeUsers = mongoTemplate.count(
                new Query(Criteria.where("active").is(true)), 
                UserEntry.class
            );
            long newUsersThisWeek = mongoTemplate.count(
                new Query(Criteria.where("createdAt").gte(java.time.LocalDateTime.now().minusWeeks(1))), 
                UserEntry.class
            );
            
            // Content statistics
            long totalPosts = postRepository.count();
            long totalComments = mongoTemplate.count(new Query(), "comments");
            long totalItineraries = mongoTemplate.count(new Query(), "itineraries");
            long totalTravelBuddies = mongoTemplate.count(new Query(), "travelBuddies");
            
            // Engagement metrics
            long totalVotes = mongoTemplate.count(new Query(), "postVotes");
            long totalChatMessages = mongoTemplate.count(new Query(), "chatMessages");
            
            // Marketplace statistics
            long totalProducts = 0;
            long totalOrders = 0;
            double totalRevenue = 0.0;
            
            try {
                totalProducts = productService.getProductCount();
                totalOrders = mongoTemplate.count(new Query(), "orders");
                // Calculate total revenue from orders
                // Same rule as AnalyticsService: only received payments count
                List<org.adnan.travner.entry.OrderEntry> orders = mongoTemplate.find(
                        new Query(org.springframework.data.mongodb.core.query.Criteria.where("paymentInfo.paymentStatus")
                                .is(org.adnan.travner.entry.OrderEntry.PaymentStatus.COMPLETED.name())),
                        org.adnan.travner.entry.OrderEntry.class);
                totalRevenue = orders.stream()
                    .mapToDouble(order -> order.getTotalAmount().doubleValue())
                    .sum();
            } catch (Exception e) {
                log.warn("Could not get marketplace statistics: {}", e.getMessage());
            }
            
            dashboard.put("users", Map.of(
                "total", totalUsers,
                "active", activeUsers,
                "newThisWeek", newUsersThisWeek
            ));
            
            dashboard.put("content", Map.of(
                "posts", totalPosts,
                "comments", totalComments,
                "itineraries", totalItineraries,
                "travelBuddies", totalTravelBuddies
            ));
            
            dashboard.put("engagement", Map.of(
                "votes", totalVotes,
                "chatMessages", totalChatMessages
            ));
            
            dashboard.put("marketplace", Map.of(
                "products", totalProducts,
                "orders", totalOrders,
                "revenue", totalRevenue
            ));
            
            return ResponseEntity.ok(ApiResponse.success("Dashboard data retrieved successfully", dashboard));
            
        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Clear the in-memory caches (AI answers, analytics). Safe at any time:
     * entries are rebuilt on the next request.
     */
    @PostMapping("/system/cache/clear")
    public ResponseEntity<ApiResponse<Map<String, Object>>> clearCaches(Authentication authentication) {
        if (!isAdmin(authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error("Admin access required"));
        }
        org.springframework.cache.CacheManager cacheManager = cacheManagers.getIfAvailable();
        int cleared = 0;
        if (cacheManager != null) {
            for (String name : cacheManager.getCacheNames()) {
                org.springframework.cache.Cache cache = cacheManager.getCache(name);
                if (cache != null) {
                    cache.clear();
                    cleared++;
                }
            }
        }
        log.info("Admin {} cleared {} cache(s)", authentication.getName(), cleared);
        return ResponseEntity.ok(ApiResponse.success("Cache cleared", Map.of("cachesCleared", cleared)));
    }

    /**
     * Get system health status
     */
    @GetMapping("/health")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getSystemHealth(Authentication authentication) {
        if (!isAdmin(authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error("Admin access required"));
        }

        try {
            Map<String, Object> health = new HashMap<>();
            
            // Database connectivity
            boolean dbConnected = true;
            try {
                userRepository.count();
            } catch (Exception e) {
                dbConnected = false;
                log.error("Database connection failed: {}", e.getMessage());
            }
            
            // Memory usage
            Runtime runtime = Runtime.getRuntime();
            long totalMemory = runtime.totalMemory();
            long freeMemory = runtime.freeMemory();
            long usedMemory = totalMemory - freeMemory;
            double memoryUsagePercent = (double) usedMemory / totalMemory * 100;
            
            // System info
            health.put("database", Map.of(
                "connected", dbConnected,
                "status", dbConnected ? "healthy" : "unhealthy"
            ));
            
            health.put("memory", Map.of(
                "total", totalMemory,
                "used", usedMemory,
                "free", freeMemory,
                "usagePercent", Math.round(memoryUsagePercent * 100.0) / 100.0
            ));
            
            health.put("system", Map.of(
                "uptime", System.currentTimeMillis() - java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime(),
                "javaVersion", System.getProperty("java.version"),
                "osName", System.getProperty("os.name"),
                "osVersion", System.getProperty("os.version")
            ));
            
            return ResponseEntity.ok(ApiResponse.success("System health retrieved successfully", health));
            
        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Get content moderation queue
     */
    @GetMapping("/moderation/queue")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getModerationQueue(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Authentication authentication) {
        
        if (!isAdmin(authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error("Admin access required"));
        }

        Pageable pageable = PageRequest.of(RequestValidation.page(page), RequestValidation.size(size),
                Sort.by("createdAt").descending());

        try {
            // Get posts that might need moderation (reported, flagged, etc.)
            Query query = new Query(Criteria.where("reported").is(true)
                .orOperator(
                    Criteria.where("flagged").is(true),
                    Criteria.where("moderationStatus").exists(false)
                ));
            
            long totalElements = mongoTemplate.count(query, "posts");

            query.with(pageable);
            
            // Map entities to DTOs: raw PostEntry documents embed the author
            // entity and internal moderation fields that are not part of the API.
            List<org.adnan.travner.dto.PostDTO> posts = mongoTemplate
                    .find(query, org.adnan.travner.entry.PostEntry.class).stream()
                    .map(postService::toDTO)
                    .toList();

            Map<String, Object> response = new HashMap<>();
            response.put("content", posts);
            response.put("totalElements", totalElements);
            response.put("totalPages", (int) Math.ceil((double) totalElements / pageable.getPageSize()));
            response.put("currentPage", pageable.getPageNumber());
            response.put("size", pageable.getPageSize());

            return ResponseEntity.ok(ApiResponse.success("Moderation queue retrieved successfully", response));
            
        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }
}
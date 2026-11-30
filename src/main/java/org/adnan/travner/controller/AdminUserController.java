package org.adnan.travner.controller;

import org.adnan.travner.util.SearchText;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.adnan.travner.dto.ApiResponse;
import org.adnan.travner.dto.UserDetailDTO;
import org.adnan.travner.entry.UserEntry;
import org.adnan.travner.exception.ExceptionResponses;
import org.adnan.travner.repository.UserRepository;
import org.adnan.travner.service.UserService;
import org.adnan.travner.util.RequestValidation;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Admin controller for maintenance operations and user management
 */
/** Admin user management: listing, roles, activation, deletion, activity and bulk operations. */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
@Slf4j
public class AdminUserController {

    private static final Set<String> USER_SORT_FIELDS = Set.of(
            "userName", "email", "firstName", "lastName", "createdAt", "lastLoginAt", "roles");

    private final UserRepository userRepository;
    private final MongoTemplate mongoTemplate;
    private final UserService userService;

    private boolean isAdmin(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(auth -> auth.getAuthority().equals("ROLE_ADMIN"));
    }

    /**
     * Get all users with pagination
     */
    @GetMapping("/users")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getAllUsers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "desc") String direction,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String role,
            Authentication authentication) {

        if (!isAdmin(authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error("Admin access required"));
        }

        Pageable pageable = RequestValidation.pageable(page, size, sortBy, direction, USER_SORT_FIELDS, "createdAt");

        try {
            // Build query
            Query query = new Query();
            
            // Add search filter
            if (search != null && !search.trim().isEmpty()) {
                String literal = SearchText.literal(search);
                query.addCriteria(new Criteria().orOperator(
                    Criteria.where("userName").regex(literal, "i"),
                    Criteria.where("firstName").regex(literal, "i"),
                    Criteria.where("lastName").regex(literal, "i"),
                    Criteria.where("email").regex(literal, "i")
                ));
            }

            // Add role filter
            if (role != null && !role.trim().isEmpty()) {
                query.addCriteria(Criteria.where("roles").in(role));
            }

            // Get total count
            long totalElements = mongoTemplate.count(query, UserEntry.class);

            // Get paginated results and map to an explicit safe DTO. Never serialize
            // UserEntry directly — mutating it to blank the password risks writing
            // the blank hash back to MongoDB when the entity is still managed.
            query.with(pageable);
            List<UserDetailDTO> users = mongoTemplate.find(query, UserEntry.class).stream()
                    .map(UserDetailDTO::from)
                    .toList();

            // Create response with pagination info
            Map<String, Object> response = new HashMap<>();
            response.put("content", users);
            response.put("totalElements", totalElements);
            response.put("totalPages", (int) Math.ceil((double) totalElements / pageable.getPageSize()));
            response.put("currentPage", pageable.getPageNumber());
            response.put("size", pageable.getPageSize());
            response.put("first", pageable.getPageNumber() == 0);
            response.put("last", pageable.getPageNumber() >= (int) Math.ceil((double) totalElements / pageable.getPageSize()) - 1);

            return ResponseEntity.ok(ApiResponse.success("Users retrieved successfully", response));

        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Get user by username
     */
    @GetMapping("/users/{username}")
    public ResponseEntity<ApiResponse<UserDetailDTO>> getUserByUsername(
            @PathVariable String username,
            Authentication authentication) {
        
        if (!isAdmin(authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error("Admin access required"));
        }

        try {
            UserEntry user = userService.getByUsername(username);
            if (user != null) {
                return ResponseEntity.ok(ApiResponse.success(
                        "User retrieved successfully", UserDetailDTO.from(user)));
            } else {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiResponse.error("User not found"));
            }
        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Update user roles
     */
    @PutMapping("/users/{username}/roles")
    public ResponseEntity<ApiResponse<UserDetailDTO>> updateUserRoles(
            @PathVariable String username,
            @RequestBody Map<String, List<String>> roleRequest,
            Authentication authentication) {
        
        if (!isAdmin(authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error("Admin access required"));
        }

        try {
            List<String> roles = roleRequest.get("roles");
            if (roles == null || roles.isEmpty()) {
                return ResponseEntity.badRequest()
                        .body(ApiResponse.error("Roles are required"));
            }

            UserEntry user = userService.getByUsername(username);
            if (user == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiResponse.error("User not found"));
            }

            user.setRoles(roles);
            UserEntry updatedUser = userRepository.save(user);

            log.info("Admin {} updated roles for user {} to {}", 
                authentication.getName(), username, roles);

            return ResponseEntity.ok(ApiResponse.success(
                    "User roles updated successfully", UserDetailDTO.from(updatedUser)));

        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Activate user
     */
    @PutMapping("/users/{username}/activate")
    public ResponseEntity<ApiResponse<UserDetailDTO>> activateUser(
            @PathVariable String username,
            Authentication authentication) {
        
        if (!isAdmin(authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error("Admin access required"));
        }

        try {
            UserEntry user = userService.getByUsername(username);
            if (user == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiResponse.error("User not found"));
            }

            user.setActive(true);
            UserEntry updatedUser = userRepository.save(user);

            log.info("Admin {} activated user {}", authentication.getName(), username);

            return ResponseEntity.ok(ApiResponse.success(
                    "User activated successfully", UserDetailDTO.from(updatedUser)));

        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Deactivate user
     */
    @PutMapping("/users/{username}/deactivate")
    public ResponseEntity<ApiResponse<UserDetailDTO>> deactivateUser(
            @PathVariable String username,
            Authentication authentication) {
        
        if (!isAdmin(authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error("Admin access required"));
        }

        try {
            UserEntry user = userService.getByUsername(username);
            if (user == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiResponse.error("User not found"));
            }

            user.setActive(false);
            UserEntry updatedUser = userRepository.save(user);

            log.info("Admin {} deactivated user {}", authentication.getName(), username);

            return ResponseEntity.ok(ApiResponse.success(
                    "User deactivated successfully", UserDetailDTO.from(updatedUser)));

        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Delete user
     */
    @DeleteMapping("/users/{username}")
    public ResponseEntity<ApiResponse<String>> deleteUser(
            @PathVariable String username,
            Authentication authentication) {
        
        if (!isAdmin(authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error("Admin access required"));
        }

        try {
            UserEntry user = userService.getByUsername(username);
            if (user == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiResponse.error("User not found"));
            }

            // Don't allow deleting admin users
            if (user.getRoles() != null && user.getRoles().contains("ADMIN")) {
                return ResponseEntity.badRequest()
                        .body(ApiResponse.error("Cannot delete admin users"));
            }

            userRepository.delete(user);

            log.info("Admin {} deleted user {}", authentication.getName(), username);

            return ResponseEntity.ok(ApiResponse.success("User deleted successfully", null));

        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Get user activity logs
     */
    @GetMapping("/users/{username}/activity")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getUserActivity(
            @PathVariable String username,
            @RequestParam(defaultValue = "30") int days,
            Authentication authentication) {
        
        if (!isAdmin(authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error("Admin access required"));
        }

        try {
            java.time.LocalDateTime since = java.time.LocalDateTime.now().minusDays(days);
            
            // Get user posts
            long userPosts = mongoTemplate.count(
                new Query(Criteria.where("userId").is(username).and("createdAt").gte(since)), 
                "posts"
            );
            
            // Get user comments
            long userComments = mongoTemplate.count(
                new Query(Criteria.where("userId").is(username).and("createdAt").gte(since)), 
                "comments"
            );
            
            // Get user itineraries
            long userItineraries = mongoTemplate.count(
                new Query(Criteria.where("userId").is(username).and("createdAt").gte(since)), 
                "itineraries"
            );
            
            // Get user travel buddies
            long userTravelBuddies = mongoTemplate.count(
                new Query(Criteria.where("userId").is(username).and("createdAt").gte(since)), 
                "travelBuddies"
            );
            
            // Get user chat messages
            long userChatMessages = mongoTemplate.count(
                new Query(Criteria.where("userId").is(username).and("createdAt").gte(since)), 
                "chatMessages"
            );
            
            Map<String, Object> activity = new HashMap<>();
            activity.put("posts", userPosts);
            activity.put("comments", userComments);
            activity.put("itineraries", userItineraries);
            activity.put("travelBuddies", userTravelBuddies);
            activity.put("chatMessages", userChatMessages);
            activity.put("period", days + " days");
            
            return ResponseEntity.ok(ApiResponse.success("User activity retrieved successfully", activity));
            
        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Bulk user operations
     */
    @PostMapping("/users/bulk")
    public ResponseEntity<ApiResponse<Map<String, Object>>> bulkUserOperations(
            @RequestBody Map<String, Object> request,
            Authentication authentication) {
        
        if (!isAdmin(authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error("Admin access required"));
        }

        try {
            String operation = (String) request.get("operation");
            @SuppressWarnings("unchecked")
            List<String> usernames = (List<String>) request.get("usernames");
            
            if (usernames == null || usernames.isEmpty()) {
                return ResponseEntity.badRequest()
                        .body(ApiResponse.error("Usernames are required"));
            }
            
            int successCount = 0;
            int failureCount = 0;
            List<String> errors = new java.util.ArrayList<>();
            
            for (String username : usernames) {
                try {
                    UserEntry user = userService.getByUsername(username);
                    if (user == null) {
                        errors.add("User " + username + " not found");
                        failureCount++;
                        continue;
                    }
                    
                    switch (operation) {
                        case "activate":
                            user.setActive(true);
                            break;
                        case "deactivate":
                            user.setActive(false);
                            break;
                        case "delete":
                            if (user.getRoles() != null && user.getRoles().contains("ADMIN")) {
                                errors.add("Cannot delete admin user " + username);
                                failureCount++;
                                continue;
                            }
                            userRepository.delete(user);
                            break;
                        default:
                            errors.add("Invalid operation: " + operation);
                            failureCount++;
                            continue;
                    }
                    
                    if (!"delete".equals(operation)) {
                        userRepository.save(user);
                    }
                    
                    successCount++;
                    
                } catch (Exception e) {
                    log.error("Bulk user operation failed for {} [trace={}]", username,
                            org.slf4j.MDC.get(org.adnan.travner.config.CorrelationIdFilter.MDC_KEY), e);
                    errors.add("Error processing " + username);
                    failureCount++;
                }
            }
            
            Map<String, Object> result = new HashMap<>();
            result.put("operation", operation);
            result.put("totalProcessed", usernames.size());
            result.put("successCount", successCount);
            result.put("failureCount", failureCount);
            result.put("errors", errors);
            
            log.info("Admin {} performed bulk operation {} on {} users: {} success, {} failures", 
                authentication.getName(), operation, usernames.size(), successCount, failureCount);
            
            return ResponseEntity.ok(ApiResponse.success("Bulk operation completed", result));
            
        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }
}

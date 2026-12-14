package org.adnan.travner.service;

import org.adnan.travner.util.SearchText;
import lombok.extern.slf4j.Slf4j;
import org.adnan.travner.dto.user.ProfileUpdateRequest;
import org.adnan.travner.dto.user.UserStatsDTO;
import org.adnan.travner.entry.FollowEntry;
import org.adnan.travner.entry.UserEntry;
import org.adnan.travner.exception.DuplicateUserException;
import org.adnan.travner.exception.ResourceNotFoundException;
import org.adnan.travner.repository.CommentRepository;
import org.adnan.travner.repository.FollowRepository;
import org.adnan.travner.repository.PostRepository;
import org.adnan.travner.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.TransientMongoDbException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.bson.types.ObjectId;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.adnan.travner.dto.UserDetailDTO;
import org.adnan.travner.dto.UserSummaryDTO;
import org.adnan.travner.util.IdentityNormalizer;

@Service
@Slf4j
public class UserService {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;
    
    @Autowired
    private FollowRepository followRepository;
    
    @Autowired
    private PostRepository postRepository;
    
    @Autowired
    private CommentRepository commentRepository;

    /** Injected by field to avoid a constructor cycle (AuthService no longer depends on UserService). */
    @Autowired
    private AuthService authService;

    public List<UserEntry> getAll() {
        return userRepository.findAll();
    }

    // Not @Transactional: one insert, and the unique index settles concurrent signups with a
    // duplicate-key error. Inside a transaction that race surfaces as a write conflict instead.
    public void saveNewUser(UserEntry user) {
        try {
            // Validate user data after canonicalizing identity fields.
            if (user == null || user.getUserName() == null || user.getPassword() == null) {
                throw new IllegalArgumentException("User data is incomplete");
            }
            user.setUserName(IdentityNormalizer.normalizeUsername(user.getUserName()));
            user.setEmail(IdentityNormalizer.normalizeEmail(user.getEmail()));

            if (!isUsernameAvailable(user.getUserName())) {
                throw new DuplicateUserException();
            }
            if (user.getEmail() != null && getUserByEmail(user.getEmail()) != null) {
                throw new DuplicateUserException();
            }

            user.setPassword(passwordEncoder.encode(user.getPassword()));
            // Every server-owned field is reset: a signup body must never choose
            // its own id (save() would replace that user) or account state.
            user.setId(null);
            user.setRoles(List.of("USER"));
            user.setCreatedAt(java.time.LocalDateTime.now());
            user.setLastLoginAt(null);
            user.setActive(true);
            user.setEmailVerified(false);
            // insert(), not save(): a new account can never overwrite a stored one.
            userRepository.insert(user);
        } catch (DuplicateUserException e) {
            throw e;
        } catch (DuplicateKeyException e) {
            // The unique index is the final authority under concurrent signups.
            throw new DuplicateUserException();
        } catch (Exception e) {
            throw new RuntimeException("Failed to save user", e);
        }
    }

    public void saveUser(UserEntry user) {
        user.setUserName(IdentityNormalizer.normalizeUsername(user.getUserName()));
        user.setEmail(IdentityNormalizer.normalizeEmail(user.getEmail()));
        // Check if password needs encoding (not already encoded)
        if (user.getPassword() != null && !user.getPassword().startsWith("$2a$")) {
            user.setPassword(passwordEncoder.encode(user.getPassword()));
        }
        userRepository.save(user);
    }

    public UserEntry getByUsername(String username) {
        return userRepository.findByuserName(IdentityNormalizer.normalizeUsername(username));
    }

    // Not @Transactional: one delete, and the catch below carries on after a failed write,
    // which a MongoDB transaction can't.
    public boolean deleteUser(UserEntry user) {
        if (user == null) {
            return false;
        }
        try {
            userRepository.delete(user);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // Admin-specific methods
    public boolean deleteUserById(String userId) {
        try {
            if (userId == null || userId.trim().isEmpty()) {
                return false;
            }
            ObjectId objectId = new ObjectId(userId);
            userRepository.deleteById(objectId);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    public boolean deleteUserByUsername(String username) {
        try {
            UserEntry user = getByUsername(username);
            if (user == null) {
                return false;
            }
            return deleteUser(user);
        } catch (RuntimeException e) {
            return false;
        }
    }

    public boolean isUsernameAvailable(String username) {
        return getByUsername(username) == null;
    }

    public UserEntry getUserByEmail(String email) {
        return userRepository.findByEmail(IdentityNormalizer.normalizeEmail(email));
    }

    public void updateLastLogin(String username) {
        UserEntry user = getByUsername(username);
        if (user != null) {
            user.setLastLoginAt(java.time.LocalDateTime.now());
            userRepository.save(user);
        }
    }

    public Page<UserEntry> getAllUsers(Pageable pageable) {
        return userRepository.findAll(pageable);
    }

    public List<UserEntry> searchUsers(String query) {
        return userRepository.searchUsers(SearchText.literal(query), Pageable.unpaged()).getContent();
    }

    public boolean updateUserRoles(String username, List<String> roles) {
        try {
            UserEntry user = getByUsername(username);
            if (user == null) {
                return false;
            }
            user.setRoles(roles);
            userRepository.save(user);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    public boolean resetUserPassword(String username, String newPassword) {
        try {
            UserEntry user = getByUsername(username);
            if (user == null) {
                return false;
            }
            user.setPassword(passwordEncoder.encode(newPassword));
            userRepository.save(user);
            revokeSessions(user);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    public long getUserCount() {
        return userRepository.count();
    }

    public List<UserEntry> getUsersByRole(String role) {
        return userRepository.findAll().stream()
                .filter(user -> user.getRoles() != null && user.getRoles().contains(role))
                .toList();
    }

    public boolean promoteUserToAdmin(String username) {
        try {
            UserEntry user = getByUsername(username);
            if (user == null) {
                return false;
            }
            List<String> roles = user.getRoles();
            if (roles == null) {
                roles = List.of("USER", "ADMIN");
            } else if (!roles.contains("ADMIN")) {
                java.util.List<String> mutableRoles = new java.util.ArrayList<>(roles);
                mutableRoles.add("ADMIN");
                roles = mutableRoles;
            }
            user.setRoles(roles);
            userRepository.save(user);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // User profile management methods
    public boolean updateUserProfile(String username, String firstName, String lastName, String email) {
        try {
            UserEntry user = getByUsername(username);
            if (user == null) {
                return false;
            }
            if (firstName != null)
                user.setFirstName(firstName);
            if (lastName != null)
                user.setLastName(lastName);
            if (email != null)
                user.changeEmail(email);
            userRepository.save(user);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // Enhanced profile update method with additional fields
    public boolean updateUserProfileEnhanced(String username, String firstName, String lastName,
            String email, String bio, String location) {
        try {
            UserEntry user = getByUsername(username);
            if (user == null) {
                return false;
            }
            if (firstName != null)
                user.setFirstName(firstName);
            if (lastName != null)
                user.setLastName(lastName);
            if (email != null)
                user.changeEmail(email);
            if (bio != null)
                user.setBio(bio);
            if (location != null)
                user.setLocation(location);
            userRepository.save(user);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Transactional
    public boolean changeUserPassword(String username, String currentPassword, String newPassword) {
        try {
            if (username == null || currentPassword == null || newPassword == null) {
                throw new IllegalArgumentException("All password fields are required");
            }
            
            if (newPassword.length() < 6 || newPassword.length() > 128) {
                throw new IllegalArgumentException("New password must be between 6 and 128 characters");
            }
            
            UserEntry user = getByUsername(username);
            if (user == null) {
                throw new IllegalArgumentException("User not found");
            }
            
            // Verify current password
            if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
                throw new IllegalArgumentException("Current password is incorrect");
            }
            
            // Update with new password
            user.setPassword(passwordEncoder.encode(newPassword));
            userRepository.save(user);
            revokeSessions(user);
            return true;
        } catch (IllegalArgumentException | TransientMongoDbException e) {
            throw e; // 400 with a safe, user-facing message; 409 for a write conflict
        } catch (Exception e) {
            throw new RuntimeException("Failed to change password", e);
        }
    }


    public boolean updateUserPartial(String username, java.util.Map<String, Object> updates) {
        try {
            UserEntry user = getByUsername(username);
            if (user == null) {
                return false;
            }

            // Apply partial updates
            updates.forEach((key, value) -> {
                switch (key) {
                    case "firstName" -> {
                        if (value instanceof String)
                            user.setFirstName((String) value);
                    }
                    case "lastName" -> {
                        if (value instanceof String)
                            user.setLastName((String) value);
                    }
                    case "email" -> {
                        if (value instanceof String)
                            user.changeEmail((String) value);
                    }
                    case "bio" -> {
                        if (value instanceof String)
                            user.setBio((String) value);
                    }
                    case "location" -> {
                        if (value instanceof String)
                            user.setLocation((String) value);
                    }
                    case "profileImageUrl" -> {
                        if (value instanceof String)
                            user.setProfileImageUrl((String) value);
                    }
                    // Note: username and password changes should use dedicated methods
                }
            });

            userRepository.save(user);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // Set user active/inactive status
    public boolean setUserActiveStatus(String username, boolean active) {
        try {
            UserEntry user = getByUsername(username);
            if (user == null) {
                return false;
            }
            user.setActive(active);
            userRepository.save(user);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // Add getById method to fix compilation error
    public UserEntry getById(String id) {
        try {
            if (id == null || id.trim().isEmpty()) {
                return null;
            }
            ObjectId objectId = new ObjectId(id);
            return userRepository.findById(objectId).orElse(null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    // Add getById method that accepts ObjectId directly
    public UserEntry getById(ObjectId id) {
        try {
            if (id == null) {
                return null;
            }
            return userRepository.findById(id).orElse(null);
        } catch (Exception e) {
            log.error("Error finding user by ObjectId: {}", id, e);
            return null;
        }
    }

    /**
     * Search users by username, firstName, or lastName
     */
    public Page<UserSummaryDTO> searchUsers(String query, Pageable pageable) {
        try {
            Page<UserEntry> users = userRepository.searchUsers(SearchText.literal(query), pageable);
            return users.map(this::convertToUserSummaryDTO);
        } catch (RuntimeException e) {
            return Page.empty(pageable);
        }
    }

    /**
     * Get user by ID
     */
    public UserSummaryDTO getUserById(String userId) {
        try {
            UserEntry user = userRepository.findById(new ObjectId(userId)).orElse(null);
            return user != null ? convertToUserSummaryDTO(user) : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Get user by username
     */
    public UserSummaryDTO getUserByUsername(String username) {
        try {
            UserEntry user = getByUsername(username);
            return user != null ? convertToUserSummaryDTO(user) : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Get user's followers
     */
    public Page<UserSummaryDTO> getFollowers(String userId, Pageable pageable) {
        try {
            ObjectId userObjectId = new ObjectId(userId);
            Page<FollowEntry> followEntries = followRepository.findByFollowingId(userObjectId, pageable);
            
            List<UserSummaryDTO> followers = followEntries.getContent().stream()
                .map(follow -> {
                    Optional<UserEntry> follower = userRepository.findById(follow.getFollowerId());
                    return follower.map(this::convertToUserSummaryDTO).orElse(null);
                })
                .filter(user -> user != null)
                .collect(Collectors.toList());
            
            return new PageImpl<>(followers, pageable, followEntries.getTotalElements());
        } catch (Exception e) {
            log.error("Error getting followers for user: {}", userId, e);
            return Page.empty(pageable);
        }
    }

    /**
     * Get user's following
     */
    public Page<UserSummaryDTO> getFollowing(String userId, Pageable pageable) {
        try {
            ObjectId userObjectId = new ObjectId(userId);
            Page<FollowEntry> followEntries = followRepository.findByFollowerId(userObjectId, pageable);
            
            List<UserSummaryDTO> following = followEntries.getContent().stream()
                .map(follow -> {
                    Optional<UserEntry> followedUser = userRepository.findById(follow.getFollowingId());
                    return followedUser.map(this::convertToUserSummaryDTO).orElse(null);
                })
                .filter(user -> user != null)
                .collect(Collectors.toList());
            
            return new PageImpl<>(following, pageable, followEntries.getTotalElements());
        } catch (Exception e) {
            log.error("Error getting following for user: {}", userId, e);
            return Page.empty(pageable);
        }
    }

    /**
     * Follow a user. Both arguments are database IDs (the caller's ID comes
     * from the JWT subject via the controller), never usernames.
     */
    // Not @Transactional: one insert, and the DuplicateKeyException catch below carries on after
    // a failed write, which a MongoDB transaction can't.
    public void followUser(String followerId, String userId) {
        ObjectId followerObjectId = parseUserId(followerId);
        ObjectId userObjectId = parseUserId(userId);

        if (followerObjectId.equals(userObjectId)) {
            throw new IllegalArgumentException("Users cannot follow themselves");
        }
        if (!userRepository.existsById(followerObjectId)) {
            throw new ResourceNotFoundException("Authenticated user not found");
        }
        if (!userRepository.existsById(userObjectId)) {
            throw new ResourceNotFoundException("User not found: " + userId);
        }
        if (followRepository.existsByFollowerIdAndFollowingId(followerObjectId, userObjectId)) {
            log.debug("User {} already follows user {}", followerId, userId);
            return;
        }

        FollowEntry followEntry = FollowEntry.builder()
                .followerId(followerObjectId)
                .followingId(userObjectId)
                .createdAt(LocalDateTime.now())
                .build();
        try {
            followRepository.save(followEntry);
        } catch (DuplicateKeyException e) {
            // A concurrent duplicate request is already satisfied by the unique
            // index on (followerId, followingId).
            log.debug("Concurrent duplicate follow for {} -> {}", followerId, userId);
        }
    }

    /**
     * Unfollow a user. Deleting a non-existent relationship is idempotent, but
     * an unknown target user and malformed IDs are still typed errors.
     */
    @Transactional
    public void unfollowUser(String followerId, String userId) {
        ObjectId followerObjectId = parseUserId(followerId);
        ObjectId userObjectId = parseUserId(userId);
        if (!userRepository.existsById(userObjectId)) {
            throw new ResourceNotFoundException("User not found: " + userId);
        }
        followRepository.deleteByFollowerIdAndFollowingId(followerObjectId, userObjectId);
    }

    /**
     * Check follow status. Validation failures propagate so callers can map
     * them to 400 instead of silently receiving "false".
     */
    public boolean isFollowing(String followerId, String userId) {
        ObjectId followerObjectId = parseUserId(followerId);
        ObjectId userObjectId = parseUserId(userId);
        return followRepository.existsByFollowerIdAndFollowingId(followerObjectId, userObjectId);
    }

    private ObjectId parseUserId(String id) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("User ID is required");
        }
        try {
            return new ObjectId(id);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid user ID: " + id);
        }
    }

    /**
     * Get user statistics
     */
    public UserStatsDTO getUserStats(String userId) {
        try {
            ObjectId userObjectId = new ObjectId(userId);
            
            // Get counts
            long postsCount = postRepository.countByAuthorId(userObjectId);
            long followersCount = followRepository.countByFollowingId(userObjectId);
            long followingCount = followRepository.countByFollowerId(userObjectId);
            long commentsCount = commentRepository.countByAuthorId(userObjectId);
            
            // Get user to get member since date
            Optional<UserEntry> userOpt = userRepository.findById(userObjectId);
            String memberSince = userOpt
                .map(user -> user.getCreatedAt() != null 
                    ? user.getCreatedAt().format(DateTimeFormatter.ofPattern("MMMM yyyy"))
                    : "Unknown")
                .orElse("Unknown");
            
            return UserStatsDTO.builder()
                .postsCount(postsCount)
                .followersCount(followersCount)
                .followingCount(followingCount)
                .commentsCount(commentsCount)
                .likesReceived(0L) // Can be implemented later
                .memberSince(memberSince)
                .build();
        } catch (Exception e) {
            log.error("Error getting user stats for user: {}", userId, e);
            return UserStatsDTO.builder()
                .postsCount(0)
                .followersCount(0)
                .followingCount(0)
                .commentsCount(0)
                .likesReceived(0)
                .memberSince("Unknown")
                .build();
        }
    }

    /**
     * Update user profile
     */
    @Transactional
    /** Points the user's photo at a stored image; returns the URL it replaced, if any. */
    public String setProfileImage(String username, String imageUrl) {
        UserEntry user = userRepository.findByuserName(username);
        if (user == null) {
            throw new org.adnan.travner.exception.ResourceNotFoundException("User not found");
        }
        String previous = user.getProfileImageUrl();
        user.setProfileImageUrl(imageUrl);
        userRepository.save(user);
        return previous;
    }

    public UserDetailDTO updateProfile(String username, ProfileUpdateRequest profileData) {
        try {
            UserEntry user = getByUsername(username);
            if (user == null) {
                throw new IllegalArgumentException("User not found: " + username);
            }
            
            // Update fields if provided
            if (profileData.getFirstName() != null && !profileData.getFirstName().isBlank()) {
                user.setFirstName(profileData.getFirstName());
            }
            if (profileData.getLastName() != null && !profileData.getLastName().isBlank()) {
                user.setLastName(profileData.getLastName());
            }
            if (profileData.getBio() != null) {
                user.setBio(profileData.getBio());
            }
            if (profileData.getLocation() != null) {
                user.setLocation(profileData.getLocation());
            }
            if (profileData.getProfileImageUrl() != null) {
                user.setProfileImageUrl(profileData.getProfileImageUrl());
            }
            if (profileData.getEmail() != null && !profileData.getEmail().isBlank()) {
                String email = IdentityNormalizer.normalizeEmail(profileData.getEmail());
                if (!email.equals(user.getEmail())) {
                    UserEntry owner = getUserByEmail(email);
                    if (owner != null && !owner.getId().equals(user.getId())) {
                        throw new DuplicateUserException();
                    }
                    // A new address must be verified again.
                    user.changeEmail(email);
                }
            }

            UserEntry updatedUser = userRepository.save(user);
            log.info("Profile updated for user: {}", username);
            return UserDetailDTO.from(updatedUser);
        } catch (DuplicateUserException | IllegalArgumentException e) {
            throw e;
        } catch (DuplicateKeyException e) {
            throw new DuplicateUserException();
        } catch (Exception e) {
            log.error("Error updating profile for user: {}", username, e);
            throw new RuntimeException("Failed to update profile", e);
        }
    }

    /**
     * Upload profile image
     * Note: This method expects the image URL to be provided.
     * Actual file upload should be handled by MediaService
     */
    public UserDetailDTO uploadProfileImage(String username, String imageUrl) {
        try {
            UserEntry user = getByUsername(username);
            if (user == null) {
                throw new IllegalArgumentException("User not found: " + username);
            }
            
            user.setProfileImageUrl(imageUrl);
            UserEntry updatedUser = userRepository.save(user);
            log.info("Profile image updated for user: {}", username);
            return UserDetailDTO.from(updatedUser);
        } catch (Exception e) {
            log.error("Error uploading profile image for user: {}", username, e);
            throw new RuntimeException("Failed to upload profile image", e);
        }
    }

    /**
     * Build the public summary used in search results, follower lists and author
     * references. Never includes email or any other private field.
     */
    private UserSummaryDTO convertToUserSummaryDTO(UserEntry user) {
        return UserSummaryDTO.builder()
                .id(user.getId().toString())
                .userName(user.getUserName())
                .firstName(user.getFirstName())
                .lastName(user.getLastName())
                .bio(user.getBio())
                .location(user.getLocation())
                .profileImageUrl(user.getProfileImageUrl())
                .roles(user.getRoles())
                .build();
    }

    /** A password change invalidates every outstanding refresh session. */
    private void revokeSessions(UserEntry user) {
        if (authService != null && user != null && user.getId() != null) {
            authService.revokeAllForUser(user.getId().toHexString());
        }
    }
}

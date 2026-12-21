package org.adnan.travner.service;

import org.adnan.travner.exception.ForbiddenException;
import org.adnan.travner.exception.ResourceNotFoundException;
import org.adnan.travner.util.SearchText;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.adnan.travner.dto.PostDTO;
import org.adnan.travner.dto.PostRequest;
import org.adnan.travner.dto.UserSummaryDTO;
import org.adnan.travner.entry.PostEntry;
import org.adnan.travner.entry.PostVoteEntry;
import org.adnan.travner.entry.UserEntry;
import org.adnan.travner.repository.CommentRepository;
import org.adnan.travner.repository.PostRepository;
import org.adnan.travner.repository.PostVoteRepository;
import org.adnan.travner.repository.UserRepository;
import org.adnan.travner.entry.MediaEntry;
import org.adnan.travner.repository.MediaRepository;
import org.bson.types.ObjectId;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.dao.DuplicateKeyException;
import org.adnan.travner.util.IdentityNormalizer;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.bson.Document;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class PostService {

    private final PostRepository postRepository;
    private final UserRepository userRepository;
    private final CommentRepository commentRepository;
    private final PostVoteRepository postVoteRepository;
    private final MediaRepository mediaRepository;
    private final MongoTemplate mongoTemplate;
    private final org.adnan.travner.repository.FollowRepository followRepository;

    @Transactional
    public PostDTO createPost(String username, PostRequest postRequest) {
        UserEntry user = userRepository.findByuserName(username);
        if (user == null) {
            throw new ResourceNotFoundException("User not found");
        }

        PostEntry post = PostEntry.builder()
                .title(postRequest.getTitle())
                .content(postRequest.getContent())
                .location(postRequest.getLocation())
                .author(user)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .tags(postRequest.getTags())
                .upvotes(0)
                .downvotes(0)
                .comments(new ArrayList<>())
                .mediaUrls(new ArrayList<>())
                .published(postRequest.isPublished())
                .build();

        PostEntry savedPost = postRepository.save(post);

        // Associate media with the post if media IDs are provided
        // This is now part of the same transaction
        if (postRequest.getMediaIds() != null && !postRequest.getMediaIds().isEmpty()) {
            List<String> mediaUrls = associateMediaWithPost(postRequest.getMediaIds(), savedPost.getId(), user);
            savedPost.setMediaUrls(mediaUrls);
            savedPost = postRepository.save(savedPost);
        }

        return convertToDTO(savedPost, 0);
    }

    public Page<PostDTO> getAllPublishedPosts(Pageable pageable) {
        // Get published posts using the derived query method
        Page<PostEntry> posts = postRepository.findByPublishedTrue(pageable);

        // Convert posts to DTOs with comment counts
        return posts.map(post -> {
            long commentCount = commentRepository.countByPostId(post.getId());
            return convertToDTO(post, commentCount);
        });
    }

    /**
     * Published posts from the last {@code days}, ranked by engagement with a
     * time decay so fresh activity outranks old totals. Cached (30 min TTL).
     */
    @Cacheable(value = "trendingPosts", key = "#days + '_' + #limit")
    public List<PostDTO> getTrendingPosts(int days, int limit) {
        LocalDateTime now = LocalDateTime.now();
        List<PostEntry> candidates =
                postRepository.findTop200ByPublishedTrueAndCreatedAtAfterOrderByCreatedAtDesc(now.minusDays(days));
        Map<ObjectId, Long> comments = commentCounts(candidates.stream().map(PostEntry::getId).toList());
        return candidates.stream()
                .sorted(Comparator.comparingDouble(
                        (PostEntry post) -> trendingScore(post, comments.getOrDefault(post.getId(), 0L), now)).reversed())
                .limit(limit)
                .map(post -> convertToDTO(post, comments.getOrDefault(post.getId(), 0L)))
                .toList();
    }

    /** (net votes + 2 x comments) / (age in hours + 2)^1.5, as in Hacker News-style ranking. */
    static double trendingScore(PostEntry post, long comments, LocalDateTime now) {
        double engagement = post.getUpvotes() - post.getDownvotes() + 2.0 * comments;
        LocalDateTime createdAt = post.getCreatedAt() == null ? now : post.getCreatedAt();
        double ageHours = Math.max(0, Duration.between(createdAt, now).toMinutes() / 60.0);
        return engagement / Math.pow(ageHours + 2, 1.5);
    }

    /** Published posts from the people the user follows, newest first by the caller's pageable. */
    public Page<PostDTO> getFollowingFeed(String userId, Pageable pageable) {
        List<ObjectId> following = followRepository.findByFollowerId(new ObjectId(userId)).stream()
                .map(org.adnan.travner.entry.FollowEntry::getFollowingId)
                .toList();
        if (following.isEmpty()) {
            return Page.empty(pageable);
        }
        Page<PostEntry> posts = postRepository.findPublishedByAuthorIds(following, pageable);
        Map<ObjectId, Long> comments = commentCounts(posts.getContent().stream().map(PostEntry::getId).toList());
        return posts.map(post -> convertToDTO(post, comments.getOrDefault(post.getId(), 0L)));
    }

    /** Comment totals for many posts in one aggregation (comments live in their own collection). */
    private Map<ObjectId, Long> commentCounts(List<ObjectId> postIds) {
        Map<ObjectId, Long> counts = new HashMap<>();
        if (postIds.isEmpty()) {
            return counts;
        }
        Aggregation aggregation = Aggregation.newAggregation(
                Aggregation.match(Criteria.where("postId").in(postIds)),
                Aggregation.group("postId").count().as("count"));
        mongoTemplate.aggregate(aggregation, "comments", Document.class).getMappedResults()
                .forEach(row -> counts.put(row.getObjectId("_id"), ((Number) row.get("count")).longValue()));
        return counts;
    }

    public Optional<PostDTO> getPostById(String id) {
        Optional<PostEntry> postOptional = postRepository.findById(new ObjectId(id));
        return postOptional.map(post -> {
            long commentCount = commentRepository.countByPostId(post.getId());
            return convertToDTO(post, commentCount);
        });
    }

    public Page<PostDTO> getPostsByUser(String username, Pageable pageable) {
        UserEntry user = userRepository.findByuserName(IdentityNormalizer.normalizeUsername(username));
        if (user == null) {
            throw new ResourceNotFoundException("User not found");
        }

        return postRepository.findByAuthor_Id(user.getId(), pageable)
                .map(post -> {
                    long commentCount = commentRepository.countByPostId(post.getId());
                    return convertToDTO(post, commentCount);
                });
    }

    public Page<PostDTO> searchPosts(String query, Pageable pageable) {
        return postRepository.searchPosts(SearchText.literal(query), pageable)
                .map(post -> {
                    long commentCount = commentRepository.countByPostId(post.getId());
                    return convertToDTO(post, commentCount);
                });
    }

    public Page<PostDTO> getPostsByLocation(String location, Pageable pageable) {
        return postRepository.findByLocationContainingIgnoreCase(SearchText.literal(location), pageable)
                .map(post -> {
                    long commentCount = commentRepository.countByPostId(post.getId());
                    return convertToDTO(post, commentCount);
                });
    }

    public Page<PostDTO> getPostsByTags(List<String> tags, Pageable pageable) {
        return postRepository.findByTagsIn(tags, pageable)
                .map(post -> {
                    long commentCount = commentRepository.countByPostId(post.getId());
                    return convertToDTO(post, commentCount);
                });
    }

    @Transactional
    public PostDTO updatePost(String postId, String username, PostRequest postRequest) {
        UserEntry user = userRepository.findByuserName(username);
        if (user == null) {
            throw new ResourceNotFoundException("User not found");
        }

        Optional<PostEntry> postOptional = postRepository.findById(new ObjectId(postId));
        if (postOptional.isEmpty()) {
            throw new ResourceNotFoundException("Post not found");
        }

        PostEntry post = postOptional.get();

        // Check if the user is the author of the post
        if (!post.getAuthor().getId().equals(user.getId())) {
            throw new ForbiddenException("You are not authorized to update this post");
        }

        post.setTitle(postRequest.getTitle());
        post.setContent(postRequest.getContent());
        post.setLocation(postRequest.getLocation());
        post.setTags(postRequest.getTags());
        post.setUpdatedAt(LocalDateTime.now());
        post.setPublished(postRequest.isPublished());

        // Handle media association for updated post
        if (postRequest.getMediaIds() != null) {
            // Clear existing media associations
            List<MediaEntry> existingMedia = mediaRepository.findByPostId(post.getId());
            for (MediaEntry media : existingMedia) {
                media.setPostId(null);
                mediaRepository.save(media);
            }

            // Associate new media
            List<String> mediaUrls = associateMediaWithPost(postRequest.getMediaIds(), post.getId(), user);
            post.setMediaUrls(mediaUrls);
        }

        PostEntry updatedPost = postRepository.save(post);
        long commentCount = commentRepository.countByPostId(updatedPost.getId());
        return convertToDTO(updatedPost, commentCount);
    }

    @Transactional
    public void deletePost(String id, String username) {
        UserEntry user = userRepository.findByuserName(username);
        if (user == null) {
            throw new ResourceNotFoundException("User not found");
        }

        Optional<PostEntry> postOptional = postRepository.findById(new ObjectId(id));
        if (postOptional.isEmpty()) {
            throw new ResourceNotFoundException("Post not found");
        }

        PostEntry post = postOptional.get();

        // Check if the user is the author or an admin
        boolean isAdmin = user.getRoles() != null && user.getRoles().contains("ADMIN");
        boolean isAuthor = post.getAuthor().getId().equals(user.getId());

        if (!isAuthor && !isAdmin) {
            throw new ForbiddenException("You are not authorized to delete this post");
        }

        // Delete associated media
        List<MediaEntry> postMedia = mediaRepository.findByPostId(post.getId());
        for (MediaEntry media : postMedia) {
            try {
                mediaRepository.delete(media);
            } catch (Exception e) {
                log.error("Error deleting media {}: {}", media.getId(), e.getMessage());
            }
        }

        // Delete associated votes when deleting post
        postVoteRepository.findByPostId(new ObjectId(id)).forEach(postVoteRepository::delete);

        postRepository.delete(post);
    }

    /**
     * Admin method to get all posts (including unpublished)
     */
    public Page<PostDTO> getAllPosts(Pageable pageable) {
        return postRepository.findAll(pageable)
                .map(post -> {
                    long commentCount = commentRepository.countByPostId(post.getId());
                    return convertToDTO(post, commentCount);
                });
    }

    /**
     * Get total post count for statistics
     */
    public long getPostCount() {
        return postRepository.count();
    }

    // Not @Transactional: the DuplicateKeyException recovery below carries on after a failed
    // write, which a MongoDB transaction can't. Totals are recounted from post_votes on every vote.
    public PostDTO updateVote(String id, String username, boolean isUpvote) {
        UserEntry user = userRepository.findByuserName(username);
        if (user == null) {
            throw new ResourceNotFoundException("User not found");
        }

        ObjectId postId = new ObjectId(id);
        Optional<PostEntry> postOptional = postRepository.findById(postId);
        if (postOptional.isEmpty()) {
            throw new ResourceNotFoundException("Post not found");
        }

        PostEntry post = postOptional.get();
        PostVoteEntry.VoteType newVoteType = isUpvote ? PostVoteEntry.VoteType.UPVOTE : PostVoteEntry.VoteType.DOWNVOTE;

        // Check if user has already voted
        Optional<PostVoteEntry> existingVote = postVoteRepository.findByPostIdAndUserId(postId, user.getId());

        if (existingVote.isPresent()) {
            PostVoteEntry vote = existingVote.get();
            if (vote.getVoteType() == newVoteType) {
                // User is trying to vote the same way again - remove the vote (toggle off)
                postVoteRepository.delete(vote);
            } else {
                // User is changing their vote
                vote.setVoteType(newVoteType);
                vote.setCreatedAt(LocalDateTime.now());
                postVoteRepository.save(vote);
            }
        } else {
            // New vote
            PostVoteEntry newVote = PostVoteEntry.builder()
                    .postId(postId)
                    .userId(user.getId())
                    .voteType(newVoteType)
                    .createdAt(LocalDateTime.now())
                    .build();
            try {
                postVoteRepository.save(newVote);
            } catch (DuplicateKeyException e) {
                // A concurrent vote for the same (post, user) already won the
                // unique index race; the counts below reflect the stored vote.
                log.debug("Concurrent duplicate vote ignored for post {}", id);
            }
        }

        // Update post vote counts
        long upvotes = postVoteRepository.countByPostIdAndVoteType(postId, PostVoteEntry.VoteType.UPVOTE);
        long downvotes = postVoteRepository.countByPostIdAndVoteType(postId, PostVoteEntry.VoteType.DOWNVOTE);

        post.setUpvotes((int) upvotes);
        post.setDownvotes((int) downvotes);

        PostEntry updatedPost = postRepository.save(post);
        long commentCount = commentRepository.countByPostId(updatedPost.getId());
        return convertToDTO(updatedPost, commentCount);
    }

    /**
     * Associate media with a post and return media URLs
     */
    private List<String> associateMediaWithPost(List<String> mediaIds, ObjectId postId, UserEntry user) {
        List<String> mediaUrls = new ArrayList<>();

        for (String mediaId : mediaIds) {
            try {
                Optional<MediaEntry> mediaOptional = mediaRepository.findById(new ObjectId(mediaId));
                if (mediaOptional.isPresent()) {
                    MediaEntry media = mediaOptional.get();

                    // Verify that the user owns this media or is an admin
                    boolean isAdmin = user.getRoles() != null && user.getRoles().contains("ADMIN");
                    boolean isOwner = media.getUploadedBy().equals(user.getId().toString());

                    if (isOwner || isAdmin) {
                        // Associate media with the post
                        media.setPostId(postId);
                        mediaRepository.save(media);

                        // Generate media URL
                        String mediaUrl = "/api/media/" + media.getId();
                        mediaUrls.add(mediaUrl);
                    } else {
                        log.warn("User {} is not authorized to associate media {} with post {}",
                                user.getUserName(), mediaId, postId);
                    }
                } else {
                    log.warn("Media not found with ID: {}", mediaId);
                }
            } catch (Exception e) {
                log.error("Error associating media {} with post {}: {}", mediaId, postId, e.getMessage());
            }
        }

        return mediaUrls;
    }

    /** Safe mapping for internal/admin callers that hold a raw entity. */
    public PostDTO toDTO(PostEntry post) {
        return convertToDTO(post, 0);
    }

    private PostDTO convertToDTO(PostEntry post, long commentCount) {
        UserEntry author = post.getAuthor();
        UserSummaryDTO authorDTO = null;
        if (author != null) {
            authorDTO = UserSummaryDTO.builder()
                    .id(author.getId() != null ? author.getId().toString() : null)
                    .userName(author.getUserName())
                    .firstName(author.getFirstName())
                    .lastName(author.getLastName())
                    .build();
        }

        return PostDTO.builder()
                .id(post.getId().toString())
                .title(post.getTitle())
                .content(post.getContent())
                .location(post.getLocation())
                .mediaUrls(post.getMediaUrls())
                .author(authorDTO)
                .createdAt(post.getCreatedAt())
                .updatedAt(post.getUpdatedAt())
                .tags(post.getTags())
                .upvotes(post.getUpvotes())
                .downvotes(post.getDownvotes())
                .commentCount((int) commentCount)
                .published(post.isPublished())
                .build();
    }
}
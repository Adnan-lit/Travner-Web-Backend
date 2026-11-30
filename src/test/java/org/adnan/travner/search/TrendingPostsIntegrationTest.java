package org.adnan.travner.search;

import org.adnan.travner.TravnerApplication;
import org.adnan.travner.config.BaseIntegrationTest;
import org.adnan.travner.dto.PostDTO;
import org.adnan.travner.entry.CommentEntry;
import org.adnan.travner.entry.PostEntry;
import org.adnan.travner.entry.UserEntry;
import org.adnan.travner.service.PostService;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Trending ranks with real comment counts from the comments collection. */
@SpringBootTest(classes = TravnerApplication.class)
@ActiveProfiles("test")
class TrendingPostsIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private PostService postService;

    @Autowired
    private CacheManager cacheManager;

    private UserEntry author;

    @BeforeEach
    void seed() {
        List.of("posts", "users", "comments").forEach(mongoTemplate::dropCollection);
        cacheManager.getCacheNames().forEach(name -> cacheManager.getCache(name).clear());
        author = mongoTemplate.insert(UserEntry.builder()
                .id(new ObjectId()).userName("alice").email("alice@example.com")
                .firstName("Alice").lastName("R").password("x").active(true).build());
    }

    @Test
    void commentsLiftAPostAboveEquallyVotedPostsAndDraftsAreExcluded() {
        LocalDateTime now = LocalDateTime.now();
        PostEntry discussed = mongoTemplate.insert(post("discussed", 2, now.minusHours(3), true));
        mongoTemplate.insert(post("quiet", 2, now.minusHours(3), true));
        mongoTemplate.insert(post("draft", 50, now.minusHours(1), false));
        mongoTemplate.insert(post("ancient", 99, now.minusDays(20), true));
        for (int i = 0; i < 4; i++) {
            mongoTemplate.insert(CommentEntry.builder()
                    .id(new ObjectId()).postId(discussed.getId()).content("c" + i)
                    .author(author).createdAt(now).build());
        }

        List<PostDTO> trending = postService.getTrendingPosts(7, 5);

        assertThat(trending).extracting(PostDTO::getTitle).containsExactly("discussed", "quiet");
        assertThat(trending.get(0).getCommentCount()).isEqualTo(4);
    }

    private PostEntry post(String title, int upvotes, LocalDateTime createdAt, boolean published) {
        return PostEntry.builder()
                .id(new ObjectId()).title(title).content("content").author(author)
                .createdAt(createdAt).upvotes(upvotes)
                .comments(new ArrayList<>()).mediaUrls(new ArrayList<>())
                .published(published).build();
    }
}

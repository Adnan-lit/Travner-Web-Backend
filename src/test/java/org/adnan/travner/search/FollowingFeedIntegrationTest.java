package org.adnan.travner.search;

import org.adnan.travner.TravnerApplication;
import org.adnan.travner.config.BaseIntegrationTest;
import org.adnan.travner.dto.PostDTO;
import org.adnan.travner.entry.FollowEntry;
import org.adnan.travner.entry.PostEntry;
import org.adnan.travner.entry.UserEntry;
import org.adnan.travner.service.PostService;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The feed query must match DBRef authors in real MongoDB. */
@SpringBootTest(classes = TravnerApplication.class)
@ActiveProfiles("test")
class FollowingFeedIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private PostService postService;

    private UserEntry alice;
    private UserEntry bob;
    private UserEntry carol;

    @BeforeEach
    void seed() {
        List.of("posts", "users", "follows", "comments").forEach(mongoTemplate::dropCollection);
        alice = user("alice");
        bob = user("bob");
        carol = user("carol");
        mongoTemplate.insert(FollowEntry.builder().id(new ObjectId())
                .followerId(alice.getId()).followingId(bob.getId()).build());
    }

    @Test
    void showsOnlyPublishedPostsFromFollowedUsersNewestFirst() {
        LocalDateTime now = LocalDateTime.now();
        mongoTemplate.insert(post(bob, "bob older", now.minusDays(2), true));
        mongoTemplate.insert(post(bob, "bob newer", now.minusHours(1), true));
        mongoTemplate.insert(post(bob, "bob draft", now, false));
        mongoTemplate.insert(post(carol, "carol post", now, true));

        List<String> titles = postService.getFollowingFeed(alice.getId().toHexString(),
                        PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "createdAt")))
                .map(PostDTO::getTitle).getContent();

        assertThat(titles).containsExactly("bob newer", "bob older");
    }

    @Test
    void profilePostListMatchesTheDbRefAuthor() {
        mongoTemplate.insert(post(bob, "bob post", LocalDateTime.now(), true));
        mongoTemplate.insert(post(carol, "carol post", LocalDateTime.now(), true));

        assertThat(postService.getPostsByUser("bob", PageRequest.of(0, 10)).map(PostDTO::getTitle).getContent())
                .containsExactly("bob post");
    }

    @Test
    void emptyWhenFollowingNobody() {
        assertThat(postService.getFollowingFeed(carol.getId().toHexString(), PageRequest.of(0, 10))).isEmpty();
    }

    private UserEntry user(String name) {
        return mongoTemplate.insert(UserEntry.builder().id(new ObjectId()).userName(name)
                .email(name + "@example.com").firstName(name).lastName("T").password("x").active(true).build());
    }

    private PostEntry post(UserEntry author, String title, LocalDateTime createdAt, boolean published) {
        return PostEntry.builder().id(new ObjectId()).title(title).content("content").author(author)
                .createdAt(createdAt).comments(new ArrayList<>()).mediaUrls(new ArrayList<>())
                .published(published).build();
    }
}

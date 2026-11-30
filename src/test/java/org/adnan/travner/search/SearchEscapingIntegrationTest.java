package org.adnan.travner.search;

import org.adnan.travner.TravnerApplication;
import org.adnan.travner.config.BaseIntegrationTest;
import org.adnan.travner.dto.PostDTO;
import org.adnan.travner.entry.AccountToken;
import org.adnan.travner.entry.PostEntry;
import org.adnan.travner.entry.UserEntry;
import org.adnan.travner.repository.AccountTokenRepository;
import org.adnan.travner.service.PostService;
import org.adnan.travner.service.UserService;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Search input must reach MongoDB as a literal, through Spring Data's real parameter binding. */
@SpringBootTest(classes = TravnerApplication.class)
@ActiveProfiles("test")
class SearchEscapingIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private PostService postService;

    @Autowired
    private UserService userService;

    @Autowired
    private AccountTokenRepository accountTokenRepository;

    private UserEntry author;

    @BeforeEach
    void seed() {
        List.of("posts", "users", "account_tokens").forEach(mongoTemplate::dropCollection);
        author = mongoTemplate.insert(UserEntry.builder()
                .id(new ObjectId())
                .userName("alice")
                .email("alice@example.com")
                .firstName("Alice (Ali)")
                .lastName("Rahman")
                .password("x")
                .active(true)
                .build());
        mongoTemplate.insert(post("Cox's Bazar (beach) trip", true));
        mongoTemplate.insert(post("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", true));
        mongoTemplate.insert(post("Cox draft notes", false));
    }

    @Test
    void specialCharactersMatchLiterally() {
        assertThat(titles("Cox's Bazar (beach")).containsExactly("Cox's Bazar (beach) trip");
        assertThat(titles("(a+)+$")).isEmpty();
        assertThat(titles(".*")).isEmpty();
    }

    @Test
    void searchNeverReturnsUnpublishedDrafts() {
        assertThat(titles("cox")).containsExactly("Cox's Bazar (beach) trip");
        assertThat(postService.getPostsByLocation("dhaka", PageRequest.of(0, 10)).getContent())
                .extracting(PostDTO::getTitle)
                .doesNotContain("Cox draft notes");
    }

    @Test
    void userSearchEscapesThroughTheQuotedPlaceholderQuery() {
        assertThat(userService.searchUsers("Alice (Ali")).extracting(UserEntry::getUserName).containsExactly("alice");
        assertThat(userService.searchUsers(".*")).isEmpty();
    }

    @Test
    void accountTokenConsumeIsAFindAndDelete() {
        accountTokenRepository.save(AccountToken.builder()
                .tokenHash("hash-1")
                .userId(author.getId().toHexString())
                .purpose(AccountToken.Purpose.PASSWORD_RESET)
                .createdAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(600))
                .build());

        AccountToken first = accountTokenRepository.deleteByTokenHash("hash-1");
        AccountToken second = accountTokenRepository.deleteByTokenHash("hash-1");

        assertThat(first).isNotNull();
        assertThat(first.getPurpose()).isEqualTo(AccountToken.Purpose.PASSWORD_RESET);
        assertThat(second).isNull();
    }

    private List<String> titles(String query) {
        return postService.searchPosts(query, PageRequest.of(0, 10)).getContent().stream()
                .map(PostDTO::getTitle)
                .toList();
    }

    private PostEntry post(String title, boolean published) {
        return PostEntry.builder()
                .id(new ObjectId())
                .title(title)
                .content("content")
                .location("Dhaka")
                .author(author)
                .createdAt(LocalDateTime.now())
                .tags(List.of("travel"))
                .comments(new ArrayList<>())
                .mediaUrls(new ArrayList<>())
                .published(published)
                .build();
    }
}

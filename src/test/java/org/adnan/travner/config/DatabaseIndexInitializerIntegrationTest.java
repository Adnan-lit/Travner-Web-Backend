package org.adnan.travner.config;

import org.adnan.travner.TravnerApplication;
import org.adnan.travner.entry.CartEntry;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexInfo;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(classes = TravnerApplication.class)
@ActiveProfiles("test")
class DatabaseIndexInitializerIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private DatabaseIndexInitializer initializer;

    @BeforeEach
    void cleanCollections() {
        List.of("users", "carts", "follows", "post_votes", "posts", "products",
                "chat_messages", "chat_conversations", "orders", "refresh_tokens")
                .forEach(mongoTemplate::dropCollection);
    }

    @Test
    void normalizesLegacyRowsAndCreatesRealUniqueIndexes() {
        mongoTemplate.insert(user(" Alice ", " ALICE@Example.COM "), "users");
        mongoTemplate.insert(user("Bob", "bob@example.com"), "users");
        mongoTemplate.insert(CartEntry.builder().id(new ObjectId()).userId(" Alice ").build());

        initializer.run(null);

        List<Document> users = mongoTemplate.findAll(Document.class, "users");
        assertEquals(Set.of("alice", "bob"), users.stream()
                .map(user -> user.getString("userName")).collect(Collectors.toSet()));
        assertEquals(Set.of("alice@example.com", "bob@example.com"), users.stream()
                .map(user -> user.getString("email")).collect(Collectors.toSet()));
        // Read the stored document, not the entity: its setter would hide a
        // failed migration by normalizing the value again on load.
        assertEquals("alice", mongoTemplate.findAll(Document.class, "carts").get(0).getString("userId"));

        Set<String> userIndexes = mongoTemplate.indexOps("users").getIndexInfo().stream()
                .filter(IndexInfo::isUnique)
                .map(IndexInfo::getName)
                .collect(Collectors.toSet());
        assertTrue(userIndexes.containsAll(Set.of("users_userName_unique", "users_email_unique")));
        assertTrue(uniqueNames("post_votes").contains("post_votes_post_user_unique"));
        assertTrue(uniqueNames("follows").contains("follows_follower_following_unique"));
        assertTrue(uniqueNames("carts").contains("carts_userId_unique"));
    }

    @Test
    void createsRealCompoundIndexesOnEveryQueriedCollection() {
        initializer.run(null);

        assertIndex("posts", "posts_published_createdAt_idx");
        assertIndex("posts", "posts_author_createdAt_idx");
        assertIndex("products", "products_available_createdAt_idx");
        assertIndex("products", "products_category_available_idx");
        assertIndex("chat_messages", "chat_messages_conversation_createdAt_idx");
        assertIndex("chat_conversations", "chat_conversations_participants_lastMessageAt_idx");
        assertIndex("orders", "orders_userId_orderedAt_idx");
        assertIndex("orders", "orders_payment_method_transactionId_idx");
        assertIndex("orders", "orders_itemsSellerId_status_idx");
    }

    @Test
    void indexesRefreshTokensAndExpiresThem() {
        initializer.run(null);

        assertTrue(uniqueNames("refresh_tokens").contains("refresh_tokens_tokenHash_unique"));
        assertIndex("refresh_tokens", "refresh_tokens_userId_idx");
        IndexInfo ttl = mongoTemplate.indexOps("refresh_tokens").getIndexInfo().stream()
                .filter(index -> "refresh_tokens_expiresAt_ttl".equals(index.getName()))
                .findFirst().orElseThrow();
        assertEquals(Duration.ZERO, ttl.getExpireAfter().orElseThrow());
    }

    @Test
    void duplicateNormalizedUsernamesAbortTheMigration() {
        mongoTemplate.insert(user("Alice", "alice@example.com"), "users");
        mongoTemplate.insert(user("alice", "other@example.com"), "users");

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> initializer.run(null));

        assertTrue(ex.getMessage().contains("username"));
    }

    @Test
    void aRecordedCleanUpIsNotRepeatedOnLaterStarts() {
        initializer.run(null);
        // Stored past the entity setters, as only a manual write could do now.
        mongoTemplate.insert(user(" Carol ", "carol@example.com"), "users");

        initializer.run(null);

        assertEquals(" Carol ", storedUserName());
    }

    @Test
    void deletingTheRecordRunsTheCleanUpAgain() {
        initializer.run(null);
        mongoTemplate.insert(user(" Carol ", "carol@example.com"), "users");
        mongoTemplate.remove(Query.query(Criteria.where("_id").is("identity-cleanup-v1")), "migrations");

        initializer.run(null);

        assertEquals("carol", storedUserName());
    }

    @Test
    void aMissingUniqueIndexRunsTheCleanUpAgainAndRebuildsIt() {
        initializer.run(null);
        mongoTemplate.insert(user(" Carol ", "carol@example.com"), "users");
        mongoTemplate.indexOps("users").dropIndex("users_email_unique");

        initializer.run(null);

        assertEquals("carol", storedUserName());
        assertTrue(uniqueNames("users").contains("users_email_unique"));
    }

    private void assertIndex(String collection, String name) {
        assertTrue(mongoTemplate.indexOps(collection).getIndexInfo().stream()
                        .anyMatch(index -> name.equals(index.getName()) && !index.isUnique()),
                "Missing non-unique index " + name + " on " + collection);
    }

    private Set<String> uniqueNames(String collection) {
        return mongoTemplate.indexOps(collection).getIndexInfo().stream()
                .filter(IndexInfo::isUnique)
                .map(IndexInfo::getName)
                .collect(Collectors.toSet());
    }

    private String storedUserName() {
        List<Document> users = mongoTemplate.findAll(Document.class, "users");
        assertEquals(1, users.size());
        return users.get(0).getString("userName");
    }

    private Document user(String userName, String email) {
        Document user = new Document("_id", new ObjectId());
        user.put("userName", userName);
        user.put("email", email);
        return user;
    }
}

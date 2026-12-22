package org.adnan.travner.config;

import org.adnan.travner.entry.CartEntry;
import org.adnan.travner.entry.FollowEntry;
import org.adnan.travner.entry.PostVoteEntry;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexField;
import org.springframework.data.mongodb.core.index.IndexInfo;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.data.mongodb.core.query.Query;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DatabaseIndexInitializerTest {

    @Mock
    private MongoTemplate mongoTemplate;

    @Mock
    private IndexOperations indexOperations;

    private DatabaseIndexInitializer initializer;

    @BeforeEach
    void setUp() {
        initializer = new DatabaseIndexInitializer(mongoTemplate);
    }

    @Test
    void duplicateNormalizedUsernamesFailLoudlyBeforeIndexesAreBuilt() {
        when(mongoTemplate.findAll(Document.class, "users")).thenReturn(List.of(
                user("Alice", "alice@example.com"),
                user("alice", "other@example.com")));

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> initializer.run(null));

        assertTrue(ex.getMessage().contains("username"));
        verify(mongoTemplate, never()).indexOps(anyString());
    }

    @Test
    void duplicateNormalizedEmailsFailLoudlyBeforeIndexesAreBuilt() {
        when(mongoTemplate.findAll(Document.class, "users")).thenReturn(List.of(
                user("alice", "ALICE@example.com"),
                user("bob", " alice@example.com ")));

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> initializer.run(null));

        assertTrue(ex.getMessage().contains("email"));
        verify(mongoTemplate, never()).indexOps(anyString());
    }

    @Test
    void missingEmailFailsLoudly() {
        when(mongoTemplate.findAll(Document.class, "users")).thenReturn(List.of(user("alice", null)));

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> initializer.run(null));

        assertTrue(ex.getMessage().contains("without an email"));
        verify(mongoTemplate, never()).indexOps(anyString());
    }

    @Test
    void usersAreNormalizedAndAllIndexesAreCreated() {
        when(mongoTemplate.findAll(Document.class, "users")).thenReturn(List.of(
                user(" Alice ", " ALICE@Example.com "),
                user(" BOB ", " BOB@Example.com ")));
        when(mongoTemplate.indexOps(anyString())).thenReturn(indexOperations);

        initializer.run(null);

        ArgumentCaptor<Document> savedUsers = ArgumentCaptor.forClass(Document.class);
        verify(mongoTemplate, times(2)).save(savedUsers.capture(), org.mockito.ArgumentMatchers.eq("users"));
        assertEquals(Set.of("alice", "bob"), savedUsers.getAllValues().stream()
                .map(user -> user.getString("userName")).collect(Collectors.toSet()));
        assertEquals(Set.of("alice@example.com", "bob@example.com"), savedUsers.getAllValues().stream()
                .map(user -> user.getString("email")).collect(Collectors.toSet()));

        ArgumentCaptor<Index> indexes = ArgumentCaptor.forClass(Index.class);
        verify(indexOperations, times(21)).ensureIndex(indexes.capture());
        assertEquals(Set.of("users_userName_unique", "users_email_unique",
                        "follows_follower_following_unique", "post_votes_post_user_unique",
                        "carts_userId_unique", "posts_published_createdAt_idx",
                        "posts_author_createdAt_idx", "products_available_createdAt_idx",
                        "products_category_available_idx", "chat_messages_conversation_createdAt_idx",
                        "chat_conversations_participants_lastMessageAt_idx", "orders_userId_orderedAt_idx", "orders_payment_method_transactionId_idx",
                        "orders_itemsSellerId_status_idx", "comments_post_parent_idx", "account_tokens_tokenHash_unique",
                        "account_tokens_user_purpose_idx", "account_tokens_expiresAt_ttl",
                        "refresh_tokens_tokenHash_unique", "refresh_tokens_userId_idx", "refresh_tokens_expiresAt_ttl"),
                indexes.getAllValues().stream()
                        .map(index -> index.getIndexOptions().getString("name"))
                        .collect(Collectors.toSet()));
        assertEquals(Set.of("users_userName_unique", "users_email_unique",
                        "follows_follower_following_unique", "post_votes_post_user_unique",
                        "carts_userId_unique", "account_tokens_tokenHash_unique", "refresh_tokens_tokenHash_unique"),
                indexes.getAllValues().stream()
                        .filter(index -> index.getIndexOptions().getBoolean("unique", false))
                        .map(index -> index.getIndexOptions().getString("name"))
                        .collect(Collectors.toSet()));
        assertTrue(indexes.getAllValues().stream()
                .anyMatch(index -> index.getIndexKeys().keySet().containsAll(List.of("postId", "userId"))));
    }

    @Test
    void compoundIndexesUsePersistedKeysAndQueryDirections() {
        when(mongoTemplate.findAll(Document.class, "users")).thenReturn(List.of());
        when(mongoTemplate.findAll(Document.class, "carts")).thenReturn(List.of());
        when(mongoTemplate.indexOps(anyString())).thenReturn(indexOperations);

        initializer.run(null);

        ArgumentCaptor<Index> indexes = ArgumentCaptor.forClass(Index.class);
        verify(indexOperations, times(21)).ensureIndex(indexes.capture());
        Document byName = new Document();
        indexes.getAllValues().forEach(index ->
                byName.put(index.getIndexOptions().getString("name"), index.getIndexKeys()));

        assertEquals(new Document("published", 1).append("createdAt", -1),
                byName.get("posts_published_createdAt_idx"));
        assertEquals(new Document("author.$id", 1).append("createdAt", -1),
                byName.get("posts_author_createdAt_idx"));
        assertEquals(new Document("is_available", 1).append("created_at", -1),
                byName.get("products_available_createdAt_idx"));
        assertEquals(new Document("category", 1).append("is_available", 1),
                byName.get("products_category_available_idx"));
        assertEquals(new Document("conversationId", 1).append("createdAt", -1),
                byName.get("chat_messages_conversation_createdAt_idx"));
        assertEquals(new Document("participantIds", 1).append("lastMessageAt", -1),
                byName.get("chat_conversations_participants_lastMessageAt_idx"));
        assertEquals(new Document("userId", 1).append("orderedAt", -1),
                byName.get("orders_userId_orderedAt_idx"));
        assertEquals(new Document("items.sellerId", 1).append("status", 1),
                byName.get("orders_itemsSellerId_status_idx"));
        assertEquals(new Document("userId", 1).append("purpose", 1),
                byName.get("account_tokens_user_purpose_idx"));
    }

    @Test
    void accountTokensExpireThroughATtlIndex() {
        when(mongoTemplate.findAll(Document.class, "users")).thenReturn(List.of());
        when(mongoTemplate.findAll(Document.class, "carts")).thenReturn(List.of());
        when(mongoTemplate.indexOps(anyString())).thenReturn(indexOperations);

        initializer.run(null);

        ArgumentCaptor<Index> indexes = ArgumentCaptor.forClass(Index.class);
        verify(indexOperations, times(21)).ensureIndex(indexes.capture());
        Index ttl = indexes.getAllValues().stream()
                .filter(index -> "account_tokens_expiresAt_ttl".equals(index.getIndexOptions().getString("name")))
                .findFirst()
                .orElseThrow();
        assertEquals(new Document("expiresAt", 1), ttl.getIndexKeys());
        assertEquals(0L, ((Number) ttl.getIndexOptions().get("expireAfterSeconds")).longValue());
    }

    @Test
    void duplicateCartsAreMergedAndKeyedByCanonicalUsername() {
        when(mongoTemplate.findAll(Document.class, "users")).thenReturn(List.of());
        when(mongoTemplate.findAll(Document.class, "carts")).thenReturn(List.of(
                rawCart("Alice"), rawCart("alice")));
        when(mongoTemplate.findAll(CartEntry.class)).thenReturn(List.of(cart("Alice"), cart("alice")));
        when(mongoTemplate.indexOps(anyString())).thenReturn(indexOperations);

        initializer.run(null);

        ArgumentCaptor<CartEntry> savedCart = ArgumentCaptor.forClass(CartEntry.class);
        verify(mongoTemplate).save(savedCart.capture());
        assertEquals("alice", savedCart.getValue().getUserId());
        assertEquals(2, savedCart.getValue().getItems().size());
        assertEquals(new BigDecimal("20.00"), savedCart.getValue().getTotalAmount());
        verify(mongoTemplate, times(1)).remove(any(CartEntry.class));
    }

    @Test
    void equivalentLegacyUniqueIndexIsReusedInsteadOfCreatingADuplicate() {
        when(mongoTemplate.findAll(Document.class, "users")).thenReturn(List.of());
        when(mongoTemplate.findAll(Document.class, "carts")).thenReturn(List.of());
        when(mongoTemplate.indexOps(anyString())).thenReturn(indexOperations);
        when(indexOperations.getIndexInfo()).thenReturn(List.of(
                new IndexInfo(List.of(IndexField.create("userName", Sort.Direction.ASC)),
                        "legacy_userName_unique", true, false, null)));

        initializer.run(null);

        ArgumentCaptor<Index> indexes = ArgumentCaptor.forClass(Index.class);
        verify(indexOperations, times(20)).ensureIndex(indexes.capture());
        assertTrue(indexes.getAllValues().stream().noneMatch(index ->
                index.getIndexKeys().containsKey("userName")));
    }

    @Test
    void nonUniqueIndexOnTheSameFieldsAbortsRatherThanSilentlySkippingUniqueness() {
        when(mongoTemplate.findAll(Document.class, "users")).thenReturn(List.of());
        when(mongoTemplate.findAll(Document.class, "carts")).thenReturn(List.of());
        when(mongoTemplate.indexOps(anyString())).thenReturn(indexOperations);
        when(indexOperations.getIndexInfo()).thenReturn(List.of(
                new IndexInfo(List.of(IndexField.create("userName", Sort.Direction.ASC)),
                        "legacy_userName", false, false, null)));

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> initializer.run(null));

        assertTrue(ex.getMessage().contains("not unique"));
        verify(indexOperations, never()).ensureIndex(any(Index.class));
    }

    @Test
    void singleMixedCaseCartIsRewrittenEvenWithoutDuplicates() {
        ObjectId cartId = new ObjectId();
        CartEntry stored = CartEntry.builder().id(cartId).userId("alice").build();
        Document raw = new Document("_id", cartId).append("userId", " Alice ");
        when(mongoTemplate.findAll(Document.class, "users")).thenReturn(List.of());
        when(mongoTemplate.findAll(Document.class, "carts")).thenReturn(List.of(raw));
        when(mongoTemplate.findAll(CartEntry.class)).thenReturn(List.of(stored));
        when(mongoTemplate.indexOps(anyString())).thenReturn(indexOperations);

        initializer.run(null);

        ArgumentCaptor<CartEntry> savedCart = ArgumentCaptor.forClass(CartEntry.class);
        verify(mongoTemplate).save(savedCart.capture());
        assertEquals(cartId, savedCart.getValue().getId());
        assertEquals("alice", savedCart.getValue().getUserId());
        verify(mongoTemplate, never()).remove(any(CartEntry.class));
    }

    @Test
    void duplicateFollowsAndVotesAreRemovedBeforeIndexCreation() {
        ObjectId follower = new ObjectId();
        ObjectId following = new ObjectId();
        FollowEntry follow1 = FollowEntry.builder().id(new ObjectId())
                .followerId(follower).followingId(following).createdAt(LocalDateTime.now().minusDays(1)).build();
        FollowEntry follow2 = FollowEntry.builder().id(new ObjectId())
                .followerId(follower).followingId(following).createdAt(LocalDateTime.now()).build();
        ObjectId post = new ObjectId();
        ObjectId voter = new ObjectId();
        PostVoteEntry vote1 = PostVoteEntry.builder().id(new ObjectId())
                .postId(post).userId(voter).createdAt(LocalDateTime.now().minusDays(1)).build();
        PostVoteEntry vote2 = PostVoteEntry.builder().id(new ObjectId())
                .postId(post).userId(voter).createdAt(LocalDateTime.now()).build();

        when(mongoTemplate.findAll(Document.class, "users")).thenReturn(List.of());
        when(mongoTemplate.findAll(Document.class, "carts")).thenReturn(List.of());
        when(mongoTemplate.findAll(CartEntry.class)).thenReturn(List.of());
        when(mongoTemplate.findAll(FollowEntry.class)).thenReturn(List.of(follow1, follow2));
        when(mongoTemplate.findAll(PostVoteEntry.class)).thenReturn(List.of(vote1, vote2));
        when(mongoTemplate.indexOps(anyString())).thenReturn(indexOperations);

        initializer.run(null);

        verify(mongoTemplate).remove(follow2);
        verify(mongoTemplate).remove(vote2);
        verify(indexOperations, times(21)).ensureIndex(any(Index.class));
    }

    @Test
    void laterStartsSkipTheWholeCollectionReadsOnceTheCleanUpIsRecordedAndEnforced() {
        givenARecordedCleanUpWithIndexes(allIdentityIndexes());

        initializer.run(null);

        verify(mongoTemplate, never()).findAll(any(), anyString());
        verify(mongoTemplate, never()).findAll(any());
    }

    @Test
    void aRecordedCleanUpRunsAgainWhenOneOfItsUniqueIndexesIsMissing() {
        givenARecordedCleanUpWithIndexes(identityIndexesExcept("carts_userId_unique"));

        initializer.run(null);

        verify(mongoTemplate).findAll(Document.class, "users");
        verify(mongoTemplate).findAll(Document.class, "carts");
        verify(mongoTemplate).findAll(FollowEntry.class);
        verify(mongoTemplate).findAll(PostVoteEntry.class);
    }

    @Test
    void aSuccessfulCleanUpIsRecordedSoLaterStartsCanSkipIt() {
        when(mongoTemplate.indexOps(anyString())).thenReturn(indexOperations);

        initializer.run(null);

        ArgumentCaptor<Document> record = ArgumentCaptor.forClass(Document.class);
        verify(mongoTemplate).save(record.capture(), eq("migrations"));
        assertEquals("identity-cleanup-v1", record.getValue().get("_id"));
    }

    @Test
    void aFailedCleanUpIsNotRecorded() {
        when(mongoTemplate.findAll(Document.class, "users")).thenReturn(List.of(
                user("Alice", "alice@example.com"),
                user("alice", "other@example.com")));

        assertThrows(IllegalStateException.class, () -> initializer.run(null));

        verify(mongoTemplate, never()).save(any(), eq("migrations"));
    }

    @Test
    void aStartOnAnIndexedDatabaseListsEachCollectionsIndexesOnce() {
        givenARecordedCleanUpWithIndexes(allIdentityIndexes());

        initializer.run(null);

        // The 21 indexes live on 12 collections.
        verify(indexOperations, times(12)).getIndexInfo();
    }

    private Document rawCart(String userId) {
        Document cart = new Document("_id", new ObjectId());
        cart.put("userId", userId);
        return cart;
    }

    private void givenARecordedCleanUpWithIndexes(List<IndexInfo> indexes) {
        when(mongoTemplate.exists(any(Query.class), eq("migrations"))).thenReturn(true);
        when(mongoTemplate.indexOps(anyString())).thenReturn(indexOperations);
        when(indexOperations.getIndexInfo()).thenReturn(indexes);
    }

    private List<IndexInfo> allIdentityIndexes() {
        return identityIndexesExcept();
    }

    private List<IndexInfo> identityIndexesExcept(String... missing) {
        Set<String> skipped = Set.of(missing);
        return List.of(
                        uniqueIndex("users_userName_unique", "userName"),
                        uniqueIndex("users_email_unique", "email"),
                        uniqueIndex("follows_follower_following_unique", "followerId", "followingId"),
                        uniqueIndex("post_votes_post_user_unique", "postId", "userId"),
                        uniqueIndex("carts_userId_unique", "userId"))
                .stream()
                .filter(index -> !skipped.contains(index.getName()))
                .toList();
    }

    private IndexInfo uniqueIndex(String name, String... fields) {
        return new IndexInfo(Arrays.stream(fields)
                .map(field -> IndexField.create(field, Sort.Direction.ASC))
                .toList(), name, true, false, null);
    }

    private Document user(String userName, String email) {
        Document user = new Document("userName", userName);
        user.put("email", email);
        return user;
    }

    private CartEntry cart(String userId) {
        CartEntry.CartItem item = CartEntry.CartItem.builder()
                .productId(new ObjectId().toHexString())
                .unitPrice(new BigDecimal("10.00"))
                .quantity(1)
                .subtotal(new BigDecimal("10.00"))
                .build();
        CartEntry cart = CartEntry.builder()
                .id(new ObjectId())
                .userId(userId)
                .createdAt(LocalDateTime.now())
                .build();
        cart.addItem(item);
        return cart;
    }
}

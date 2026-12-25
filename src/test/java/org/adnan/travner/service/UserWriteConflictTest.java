package org.adnan.travner.service;

import com.mongodb.client.ClientSession;
import com.mongodb.client.MongoClient;
import org.adnan.travner.TravnerApplication;
import org.adnan.travner.config.BaseIntegrationTest;
import org.adnan.travner.config.DatabaseIndexInitializer;
import org.adnan.travner.entry.FollowEntry;
import org.adnan.travner.entry.UserEntry;
import org.adnan.travner.exception.DuplicateUserException;
import org.adnan.travner.exception.ExceptionResponses;
import org.adnan.travner.repository.FollowRepository;
import org.adnan.travner.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

/**
 * Each test holds a conflicting write open in a MongoDB transaction, makes the call under test
 * from another thread, then commits. That reproduces two requests touching the same document
 * at once without relying on thread timing.
 */
@SpringBootTest(classes = TravnerApplication.class)
@ActiveProfiles("test")
class UserWriteConflictTest extends BaseIntegrationTest {

    @Autowired private UserService userService;
    @Autowired private UserRepository userRepository;
    @Autowired private FollowRepository followRepository;
    @Autowired private MongoTemplate mongoTemplate;
    @Autowired private MongoClient mongoClient;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private DatabaseIndexInitializer databaseIndexInitializer;

    private final ExecutorService pool = Executors.newSingleThreadExecutor();

    @BeforeEach
    void clean() {
        followRepository.deleteAll();
        userRepository.deleteAll();
        // Other test classes drop these collections, and the unique indexes tested here go with them
        databaseIndexInitializer.run(null);
    }

    @AfterEach
    void stopPool() {
        pool.shutdownNow();
    }

    @Test
    void signupThatRacesTheSameUsernameIsReportedAsDuplicate() throws Exception {
        Object outcome = whileHeld(
                held -> held.insert(user("racer", "first@example.com")),
                () -> {
                    UserEntry second = user("racer", "second@example.com");
                    second.setPassword("Password1");
                    userService.saveNewUser(second);
                    return "saved";
                });

        assertInstanceOf(DuplicateUserException.class, outcome);
        assertEquals(1, userRepository.count());
    }

    @Test
    void followThatRacesTheSameFollowSucceedsOnce() throws Exception {
        UserEntry alice = userRepository.save(user("alice", "alice@example.com"));
        UserEntry bob = userRepository.save(user("bob", "bob@example.com"));

        Object outcome = whileHeld(
                held -> held.insert(FollowEntry.builder()
                        .followerId(alice.getId()).followingId(bob.getId()).createdAt(LocalDateTime.now()).build()),
                () -> {
                    userService.followUser(alice.getId().toHexString(), bob.getId().toHexString());
                    return "followed";
                });

        assertEquals("followed", outcome);
        assertEquals(1, followRepository.count());
    }

    @Test
    void deleteThatRacesAnUpdateStillDeletes() throws Exception {
        UserEntry carol = userRepository.save(user("carol", "carol@example.com"));

        Object outcome = whileHeld(
                held -> held.updateFirst(query(where("_id").is(carol.getId())),
                        Update.update("bio", "held"), UserEntry.class),
                () -> userService.deleteUser(carol));

        assertEquals(Boolean.TRUE, outcome);
        assertFalse(userRepository.existsById(carol.getId()));
    }

    @Test
    void passwordChangeThatRacesAnotherWriteIsAConflict() throws Exception {
        UserEntry dave = user("dave", "dave@example.com");
        dave.setPassword(passwordEncoder.encode("OldPass1"));
        userRepository.save(dave);

        Object outcome = whileHeld(
                held -> held.updateFirst(query(where("_id").is(dave.getId())),
                        Update.update("lastLoginAt", LocalDateTime.now()), UserEntry.class),
                () -> userService.changeUserPassword("dave", "OldPass1", "NewPass1"));

        Throwable failure = assertInstanceOf(Throwable.class, outcome);
        assertEquals(HttpStatus.CONFLICT, ExceptionResponses.from(failure).getStatusCode());
        assertTrue(passwordEncoder.matches("OldPass1", userRepository.findByuserName("dave").getPassword()),
                "the rejected change leaves the old password in place");
    }

    /**
     * Runs {@code write} on another thread while an open transaction holds {@code held}'s write,
     * then commits that transaction. Returns what {@code write} returned or threw.
     */
    private Object whileHeld(Consumer<MongoOperations> held, Callable<Object> write) throws Exception {
        try (ClientSession session = mongoClient.startSession()) {
            session.startTransaction();
            held.accept(mongoTemplate.withSession(session));
            Future<Object> outcome = pool.submit(() -> {
                try {
                    return write.call();
                } catch (Throwable t) {
                    return t;
                }
            });
            Thread.sleep(300); // let the call reach the held document while the transaction is open
            session.commitTransaction();
            return outcome.get(10, TimeUnit.SECONDS);
        }
    }

    private static UserEntry user(String username, String email) {
        return UserEntry.builder().userName(username).email(email).roles(List.of("USER")).active(true).build();
    }
}

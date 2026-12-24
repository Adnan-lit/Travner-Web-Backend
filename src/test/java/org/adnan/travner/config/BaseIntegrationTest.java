package org.adnan.travner.config;

import org.bson.types.ObjectId;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Base class for integration tests that need MongoDB with transaction support.
 *
 * <p>The container starts a single-node replica set, which is required by
 * {@code @Transactional}. Tests are skipped automatically when Docker is not
 * available (for example on a developer machine); CI runs them with Docker.</p>
 *
 * <p>One container is shared by every subclass for the whole run (singleton
 * pattern). A per-class {@code @Container} would be stopped after the first
 * class while Spring keeps the cached context pointing at its port. Ryuk
 * removes the container when the JVM exits.</p>
 */
@Testcontainers(disabledWithoutDocker = true)
public abstract class BaseIntegrationTest {

    static final MongoDBContainer MONGODB = new MongoDBContainer("mongo:7.0");

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        // Started lazily so classes disabled for lack of Docker never touch it.
        synchronized (MONGODB) {
            if (!MONGODB.isRunning()) {
                MONGODB.start();
            }
        }
        // Runs once per Spring context, so each context gets its own database. The app refuses to
        // start on duplicate usernames: in a shared one, rows left by a class could stop the next.
        String database = "test_" + new ObjectId();
        registry.add("spring.data.mongodb.uri", () -> MONGODB.getReplicaSetUrl(database));
    }
}

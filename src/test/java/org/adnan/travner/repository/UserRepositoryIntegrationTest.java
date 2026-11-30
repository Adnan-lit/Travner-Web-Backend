package org.adnan.travner.repository;

import org.adnan.travner.TravnerApplication;
import org.adnan.travner.config.BaseIntegrationTest;
import org.adnan.travner.entry.UserEntry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = TravnerApplication.class)
@ActiveProfiles("test")
class UserRepositoryIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @BeforeEach
    void clean() {
        userRepository.deleteAll();
    }

    @Test
    void countAdminsCountsOnlyUsersWithTheAdminRole() {
        // Runs against real MongoDB: a @Query without count = true fails here but passes with mocks.
        assertThat(userRepository.countAdmins()).isZero();

        userRepository.save(UserEntry.builder().userName("reader").email("r@example.com").roles(List.of("USER")).build());
        userRepository.save(UserEntry.builder().userName("boss").email("b@example.com").roles(List.of("USER", "ADMIN")).build());

        assertThat(userRepository.countAdmins()).isEqualTo(1);
    }
}

package org.adnan.travner.entry;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UserEntryTest {

    @Test
    void changingToADifferentEmailRequiresVerificationAgain() {
        UserEntry user = UserEntry.builder().email("alice@example.com").emailVerified(true).build();

        user.changeEmail(" ALICE@example.com ");
        assertThat(user.isEmailVerified()).isTrue();

        user.changeEmail("alice@new.example");
        assertThat(user.getEmail()).isEqualTo("alice@new.example");
        assertThat(user.isEmailVerified()).isFalse();
    }
}

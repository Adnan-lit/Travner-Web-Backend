package org.adnan.travner.service;

import org.adnan.travner.dto.chat.UserPresenceDTO;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PresenceServiceTest {

    private final Instant now = Instant.parse("2026-11-30T10:00:00Z");
    private final PresenceService presence = new PresenceService(Clock.fixed(now, ZoneOffset.UTC));

    @Test
    void userStaysOnlineUntilTheirLastSessionCloses() {
        presence.connected("u1", "tab-a");
        presence.connected("u1", "tab-b");

        presence.disconnected("u1", "tab-a");
        assertThat(presence.isOnline("u1")).isTrue();

        presence.disconnected("u1", "tab-b");
        assertThat(presence.isOnline("u1")).isFalse();
        assertThat(presence.presenceOf(List.of("u1")))
                .containsExactly(new UserPresenceDTO("u1", false, now));
    }

    @Test
    void reconnectingClearsLastSeen() {
        presence.connected("u1", "s1");
        presence.disconnected("u1", "s1");
        presence.connected("u1", "s2");

        assertThat(presence.presenceOf(List.of("u1"))).containsExactly(new UserPresenceDTO("u1", true, null));
    }

    @Test
    void unknownUsersAreOfflineWithoutLastSeen() {
        assertThat(presence.presenceOf(List.of("nobody", "nobody")))
                .containsExactly(new UserPresenceDTO("nobody", false, null));
    }

    @Test
    void tracksUsersFromRealStompSessionEvents() {
        org.adnan.travner.security.UserPrincipal principal = new org.adnan.travner.security.UserPrincipal(
                "507f191e810c19729de860ea", "alice", null, "alice@example.com", List.of("USER"), true);
        var auth = new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                principal, null, principal.getAuthorities());
        org.springframework.messaging.Message<byte[]> message = org.springframework.messaging.support.MessageBuilder
                .withPayload(new byte[0]).setHeader("simpSessionId", "s1").build();

        presence.onConnected(new org.springframework.web.socket.messaging.SessionConnectedEvent(this, message, auth));
        assertThat(presence.isOnline("507f191e810c19729de860ea")).isTrue();

        presence.onDisconnected(new org.springframework.web.socket.messaging.SessionDisconnectEvent(
                this, message, "s1", org.springframework.web.socket.CloseStatus.NORMAL, auth));
        assertThat(presence.isOnline("507f191e810c19729de860ea")).isFalse();
    }
}

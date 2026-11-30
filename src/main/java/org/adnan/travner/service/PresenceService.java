package org.adnan.travner.service;

import org.adnan.travner.dto.chat.UserPresenceDTO;
import org.adnan.travner.security.PrincipalIdentity;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks who has an open chat WebSocket. A user is online while at least one
 * STOMP session (tab/device) is connected. State is in memory, which matches
 * the single-instance deployment (the simple broker is in memory too).
 */
@Service
public class PresenceService {

    private final Map<String, Set<String>> sessionsByUser = new ConcurrentHashMap<>();
    private final Map<String, Instant> lastSeen = new ConcurrentHashMap<>();
    private final Clock clock;

    public PresenceService() {
        this(Clock.systemUTC());
    }

    PresenceService(Clock clock) {
        this.clock = clock;
    }

    @EventListener
    public void onConnected(SessionConnectedEvent event) {
        String sessionId = (String) event.getMessage().getHeaders().get("simpSessionId");
        userId(event.getUser()).ifPresent(userId -> connected(userId, sessionId));
    }

    @EventListener
    public void onDisconnected(SessionDisconnectEvent event) {
        userId(event.getUser()).ifPresent(userId -> disconnected(userId, event.getSessionId()));
    }

    void connected(String userId, String sessionId) {
        if (sessionId == null) {
            return;
        }
        sessionsByUser.computeIfAbsent(userId, id -> ConcurrentHashMap.newKeySet()).add(sessionId);
        lastSeen.remove(userId);
    }

    void disconnected(String userId, String sessionId) {
        sessionsByUser.computeIfPresent(userId, (id, sessions) -> {
            sessions.remove(sessionId);
            return sessions.isEmpty() ? null : sessions;
        });
        if (!sessionsByUser.containsKey(userId)) {
            lastSeen.put(userId, clock.instant());
        }
    }

    public boolean isOnline(String userId) {
        return sessionsByUser.containsKey(userId);
    }

    public List<UserPresenceDTO> presenceOf(Collection<String> userIds) {
        return userIds.stream()
                .distinct()
                .map(id -> {
                    boolean online = isOnline(id);
                    return new UserPresenceDTO(id, online, online ? null : lastSeen.get(id));
                })
                .toList();
    }

    private static java.util.Optional<String> userId(Principal principal) {
        return PrincipalIdentity.findUserId(principal);
    }
}

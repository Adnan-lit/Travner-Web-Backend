package org.adnan.travner.controller;

import org.adnan.travner.dto.chat.UserPresenceDTO;
import org.adnan.travner.security.UserPrincipal;
import org.adnan.travner.service.ChatAttachmentService;
import org.adnan.travner.service.ChatService;
import org.adnan.travner.service.PresenceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatPresenceControllerTest {

    @Mock
    private ChatService chatService;
    @Mock
    private ChatAttachmentService chatAttachmentService;
    @Mock
    private SimpMessagingTemplate messagingTemplate;
    @Mock
    private PresenceService presenceService;

    private ChatController controller;
    private UsernamePasswordAuthenticationToken alice;

    @BeforeEach
    void setUp() {
        controller = new ChatController(chatService, chatAttachmentService, messagingTemplate, presenceService);
        UserPrincipal principal = new UserPrincipal("507f191e810c19729de860ea", "alice", null,
                "alice@example.com", List.of("USER"), true);
        alice = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
    }

    @Test
    void onlyReportsUsersWhoShareAConversationWithTheCaller() {
        when(chatService.contactIds("507f191e810c19729de860ea")).thenReturn(Set.of("bob"));
        when(presenceService.presenceOf(List.of("bob"))).thenReturn(List.of(new UserPresenceDTO("bob", true, null)));

        ResponseEntity<?> response = controller.getPresence(List.of("bob", "stranger"), alice);

        verify(presenceService).presenceOf(List.of("bob"));
        assertThat(response.getStatusCode().value()).isEqualTo(200);
    }

    @Test
    void rejectsOversizedRequests() {
        List<String> tooMany = java.util.stream.IntStream.range(0, 101).mapToObj(i -> "u" + i).toList();

        assertThatThrownBy(() -> controller.getPresence(tooMany, alice)).isInstanceOf(IllegalArgumentException.class);
    }
}

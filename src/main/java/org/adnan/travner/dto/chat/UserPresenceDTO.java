package org.adnan.travner.dto.chat;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** Whether a user has an open chat connection, or when they were last connected. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserPresenceDTO {

    private String userId;
    private boolean online;
    /** Null while online, or when the user hasn't connected since the server started. */
    private Instant lastSeen;
}

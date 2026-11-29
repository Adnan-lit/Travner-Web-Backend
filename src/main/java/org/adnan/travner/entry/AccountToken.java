package org.adnan.travner.entry;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.bson.types.ObjectId;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Single-use token mailed to a user for email verification or password reset.
 * Only the SHA-256 digest is stored; a TTL index on {@code expiresAt} (see
 * DatabaseIndexInitializer) removes expired tokens.
 */
@Document(collection = "account_tokens")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AccountToken {

    public enum Purpose {
        EMAIL_VERIFICATION,
        PASSWORD_RESET
    }

    @Id
    private ObjectId id;

    private String tokenHash;

    private String userId;

    private Purpose purpose;

    private Instant createdAt;

    private Instant expiresAt;
}

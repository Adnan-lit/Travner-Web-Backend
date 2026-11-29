package org.adnan.travner.entry;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.bson.types.ObjectId;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.annotation.CreatedDate;
import org.adnan.travner.util.IdentityNormalizer;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDateTime;
import java.util.List;

@Document(collection = "users")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserEntry {

    @Id
    private ObjectId id;

    @Indexed(unique = true)
    @NotBlank(message = "Username is required")
    @Size(min = 3, max = 20, message = "Username must be between 3 and 20 characters")
    @Pattern(regexp = "^[a-z0-9_]+$", message = "Username must be lowercase letters, numbers, and underscores")
    private String userName;

    /** Accepted on input (signup) but never serialized, even if an entity is returned by mistake. */
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @NotBlank(message = "Password is required")
    @Size(min = 6, message = "Password must be at least 6 characters long")
    private String password;
    
    @Email(message = "Email must be valid")
    @NotBlank(message = "Email is required")
    private String email;
    
    @NotBlank(message = "First name is required")
    @Size(max = 50, message = "First name must not exceed 50 characters")
    private String firstName;
    
    @NotBlank(message = "Last name is required")
    @Size(max = 50, message = "Last name must not exceed 50 characters")
    private String lastName;
    private List<String> roles;

    @Builder.Default
    private boolean active = true;

    /** Set only by the verification/reset flows; never accepted from request bodies. */
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    @Builder.Default
    private boolean emailVerified = false;

    @CreatedDate
    private LocalDateTime createdAt;

    private LocalDateTime lastLoginAt;

    // Additional profile fields
    @Size(max = 500, message = "Bio must not exceed 500 characters")
    private String bio;
    
    @Size(max = 100, message = "Location must not exceed 100 characters")
    private String location;
    
    @Pattern(regexp = "^(https?://)?[\\w\\-]+(\\.[\\w\\-]+)+([\\w\\-\\.,@?^=%&:/~\\+#]*[\\w\\-\\@?^=%&/~\\+#])?$", 
             message = "Profile image URL must be valid")
    private String profileImageUrl;

    /** Normalize on every write path that uses the generated setter (Jackson included). */
    public void setUserName(String userName) {
        this.userName = IdentityNormalizer.normalizeUsername(userName);
    }

    public void setEmail(String email) {
        this.email = IdentityNormalizer.normalizeEmail(email);
    }

    /** Profile-edit path: a different address must be verified again. */
    public void changeEmail(String newEmail) {
        String normalized = IdentityNormalizer.normalizeEmail(newEmail);
        if (normalized != null && !normalized.equals(this.email)) {
            this.email = normalized;
            this.emailVerified = false;
        }
    }

    /** Lombok's builder assigns fields directly, so normalize in the builder too. */
    public static class UserEntryBuilder {
        public UserEntryBuilder userName(String userName) {
            this.userName = IdentityNormalizer.normalizeUsername(userName);
            return this;
        }

        public UserEntryBuilder email(String email) {
            this.email = IdentityNormalizer.normalizeEmail(email);
            return this;
        }
    }
}

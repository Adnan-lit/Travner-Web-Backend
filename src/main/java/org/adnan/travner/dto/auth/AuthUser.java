package org.adnan.travner.dto.auth;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuthUser {

    private String id;
    private String username;
    private String email;
    private List<String> roles;
    /** Null when unknown (e.g. built from a JWT principal without a DB read). */
    private Boolean emailVerified;
    /** Display details so the client can show the user's name and photo straight after sign-in. */
    private String firstName;
    private String lastName;
    private String profileImageUrl;
}

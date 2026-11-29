package org.adnan.travner.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class TokenRequest {

    @NotBlank(message = "Token is required")
    @Size(max = 200, message = "Token is invalid")
    private String token;
}

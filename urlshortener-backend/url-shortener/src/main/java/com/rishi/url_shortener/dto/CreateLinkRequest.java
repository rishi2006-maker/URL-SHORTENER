package com.rishi.url_shortener.dto;

import jakarta.validation.constraints.*;
import lombok.*;

/**
 * Request body for creating a new short link.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CreateLinkRequest {

    @NotBlank(message = "URL is required")
    @Pattern(
            regexp = "^https?://.*",
            message = "URL must start with http:// or https://"
    )
    @Size(max = 2048, message = "URL must not exceed 2048 characters")
    private String longUrl;

    @Pattern(
            regexp = "^[a-zA-Z0-9-]*$",
            message = "Alias can only contain letters, numbers, and hyphens"
    )
    @Size(max = 20, message = "Alias must not exceed 20 characters")
    private String alias;

    @Min(value = 1, message = "Expiry must be at least 1 day")
    @Max(value = 365, message = "Expiry must not exceed 365 days")
    private Integer expiryDays;

    private Boolean isPrivate;

    @Size(min = 4, max = 50, message = "Password must be between 4 and 50 characters")
    private String password;
}

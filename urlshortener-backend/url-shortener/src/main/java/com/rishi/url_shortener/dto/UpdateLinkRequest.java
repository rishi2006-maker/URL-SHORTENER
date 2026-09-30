package com.rishi.url_shortener.dto;

import jakarta.validation.constraints.Size;
import lombok.*;

/**
 * Request body for updating an existing link (title and/or active status).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UpdateLinkRequest {

    @Size(max = 200, message = "Title must not exceed 200 characters")
    private String title;

    private Boolean isActive;

    private Boolean isPrivate;

    @Size(min = 4, max = 50, message = "Password must be between 4 and 50 characters")
    private String password;
}

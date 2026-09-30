package com.rishi.url_shortener.controller;

import com.rishi.url_shortener.dto.AuthResponse;
import com.rishi.url_shortener.dto.LoginRequest;
import com.rishi.url_shortener.dto.RegisterRequest;
import com.rishi.url_shortener.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * REST controller for user authentication endpoints.
 * Handles registration, login, and current user retrieval.
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@Tag(name = "Authentication", description = "User registration and login")
public class AuthController {

    private final AuthService authService;

    /**
     * Register a new user account.
     * POST /api/auth/register
     */
    @PostMapping("/register")
    @Operation(summary = "Register a new user account",
               description = "Creates a new user with username, email, and password. Returns a JWT token.")
    @ApiResponse(responseCode = "201", description = "User registered successfully")
    @ApiResponse(responseCode = "400", description = "Validation failed")
    @ApiResponse(responseCode = "409", description = "Username or email already taken")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        AuthResponse response = authService.register(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Authenticate a user and return a JWT token.
     * POST /api/auth/login
     */
    @PostMapping("/login")
    @Operation(summary = "Log in with username/email and password",
               description = "Authenticates the user and returns a JWT token.")
    @ApiResponse(responseCode = "200", description = "Login successful")
    @ApiResponse(responseCode = "401", description = "Invalid credentials")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        AuthResponse response = authService.login(request);
        return ResponseEntity.ok(response);
    }

    /**
     * Get the currently authenticated user's info.
     * GET /api/auth/me
     */
    @GetMapping("/me")
    @Operation(summary = "Get current user info",
               description = "Returns the authenticated user's username and role. Requires a valid JWT token.")
    @ApiResponse(responseCode = "200", description = "User info returned")
    @ApiResponse(responseCode = "401", description = "Not authenticated")
    public ResponseEntity<?> getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();

        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getPrincipal())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Not authenticated"));
        }

        return ResponseEntity.ok(Map.of(
                "username", auth.getName(),
                "authorities", auth.getAuthorities()
        ));
    }
}

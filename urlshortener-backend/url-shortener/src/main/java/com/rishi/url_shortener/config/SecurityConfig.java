package com.rishi.url_shortener.config;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Security configuration for the URL Shortener.
 * <p>
 * <b>Public endpoints</b>: Auth routes, redirect, link creation, swagger, and actuator health/info.
 * <b>Protected endpoints</b>: {@code /actuator/metrics} — restricted to ACTUATOR_ADMIN role.
 * <b>JWT-protected endpoints</b>: {@code /api/auth/me} — requires valid Bearer token.
 * <p>
 * The actuator admin credentials are read from environment variables:
 * {@code ACTUATOR_USERNAME} (default: admin) and {@code ACTUATOR_PASSWORD} (default: admin).
 * <p>
 * CSRF is disabled because the API is stateless and consumed by a separate
 * frontend via CORS (no cookies for authentication).
 */
@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    @Value("${app.actuator.username:admin}")
    private String actuatorUsername;

    @Value("${app.actuator.password:admin}")
    private String actuatorPassword;

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final UserDetailsService userDetailsService;

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // Public: auth endpoints (register, login)
                        .requestMatchers("/api/auth/register", "/api/auth/login").permitAll()
                        // Protected: current user endpoint requires authentication
                        .requestMatchers("/api/auth/me").authenticated()
                        // Public: health and info endpoints (load balancers, uptime monitors)
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        // Protected: metrics expose JVM internals — require auth
                        .requestMatchers("/actuator/**").hasRole("ACTUATOR_ADMIN")
                        // Everything else is public (API, redirect, swagger)
                        .anyRequest().permitAll()
                )
                .authenticationProvider(authenticationProvider())
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.realmName("URL Shortener Actuator"));
        return http.build();
    }

    @Bean
    public AuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder());
        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    @Bean
    public BCryptPasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}

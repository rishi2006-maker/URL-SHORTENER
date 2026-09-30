package com.rishi.url_shortener.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI / Swagger UI configuration.
 * <p>
 * Swagger UI: {@code /swagger-ui.html}
 * OpenAPI spec: {@code /v3/api-docs}
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI urlShortenerOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("URL Shortener API")
                        .version("1.0.0")
                        .description("Production-grade URL shortening service with "
                                + "Redis caching, rate limiting, and comprehensive analytics.")
                        .contact(new Contact()
                                .name("Rishi")
                                .url("https://github.com/rishi")));
    }
}

package com.rishi.url_shortener.config;

import com.redis.testcontainers.RedisContainer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Shared Testcontainers configuration for integration tests.
 * <p>
 * Uses {@code @ServiceConnection} so Spring Boot automatically
 * configures datasource URL, username, password (PostgreSQL),
 * MongoDB connection URI, and Redis connection from the running containers.
 * <p>
 * Containers are singleton-scoped — shared across all test classes
 * that import this configuration for faster test execution.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfig {

    private static final PostgreSQLContainer<?> POSTGRES_CONTAINER =
            new PostgreSQLContainer<>(DockerImageName.parse("postgres:15-alpine"))
                    .withDatabaseName("urlshortener_test")
                    .withUsername("test")
                    .withPassword("test");

    private static final MongoDBContainer MONGODB_CONTAINER =
            new MongoDBContainer(DockerImageName.parse("mongo:6.0"));

    private static final RedisContainer REDIS_CONTAINER =
            new RedisContainer(DockerImageName.parse("redis:7-alpine"));

    static {
        POSTGRES_CONTAINER.start();
        MONGODB_CONTAINER.start();
        REDIS_CONTAINER.start();
    }

    @Bean
    @ServiceConnection
    public PostgreSQLContainer<?> postgresContainer() {
        return POSTGRES_CONTAINER;
    }

    @Bean
    @ServiceConnection
    public MongoDBContainer mongoDbContainer() {
        return MONGODB_CONTAINER;
    }

    @Bean
    @ServiceConnection
    public RedisContainer redisContainer() {
        return REDIS_CONTAINER;
    }
}

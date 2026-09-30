# COMMANDS

Since this is a standard Maven and Spring Boot project, the following standard commands apply.

## Run
```bash
# Start the application locally using the Maven wrapper
./mvnw spring-boot:run
```
*Purpose*: Boots the application locally. Requires a running PostgreSQL, MongoDB, and Redis instance (usually provided via `docker-compose.yml` if configured).

## Build
```bash
# Compile and package the application into an executable JAR
./mvnw clean package -DskipTests
```
*Purpose*: Produces `target/url-shortener-0.0.1-SNAPSHOT.jar` for deployment.

## Test
```bash
# Run all unit and integration tests
./mvnw test
```
*Purpose*: Executes JUnit tests. Integration tests will automatically spin up Docker containers (Testcontainers) for DBs, so Docker must be running on the host machine.

## Lint / Format
```bash
# Check code formatting (if a plugin like spotless/checkstyle were configured)
./mvnw checkstyle:check
```
*Note*: No specific linter or formatter plugin is visible in the `pom.xml`, but standard Java IDE formatting applies.

## Docker
```bash
# Start local infrastructure
docker-compose up -d
```
*Purpose*: Assumes a `docker-compose.yml` exists to spin up PostgreSQL on port 5432, MongoDB on 27017, and Redis on 6379 for local development.

## Database (Flyway)
```bash
# Manually trigger Flyway migrations (if configured in Maven)
./mvnw flyway:migrate
```
*Note*: The application runs Flyway automatically on startup (`spring.flyway.enabled=true`), so this command is usually unnecessary.

## Production
```bash
# Run the compiled jar in production
java -jar target/url-shortener-0.0.1-SNAPSHOT.jar --spring.profiles.active=prod
```
*Purpose*: Boots the application using the `application-prod.properties` configuration file.

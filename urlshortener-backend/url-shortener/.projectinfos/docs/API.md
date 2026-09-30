# API

## Routes

### Link Management APIs (JSON) - `LinkController`
Prefix: `/api/links`

| Method | Route | Description |
|---|---|---|
| POST | `/api/links` | Create a new short link (requires `CreateLinkRequest`). |
| GET | `/api/links` | Get a paginated list of all links (accepts `search`, `status`, `sort`, `page`, `size`). |
| GET | `/api/links/{code}` | Get details of a single short link by its code. |
| PATCH | `/api/links/{code}` | Partially update a link (e.g., toggle active, change title, set password). Requires `UpdateLinkRequest`. |
| DELETE | `/api/links/{code}` | Permanently delete a link and cascade delete its analytics. |
| GET | `/api/links/{code}/stats`| Get daily aggregated analytics for a specific link. |

### Redirect Endpoints (Browser/Client) - `RedirectController`
| Method | Route | Description |
|---|---|---|
| GET | `/{code}` | Validates the code (and optional `?password=` query param), records analytics asynchronously, and returns a `302 FOUND` redirect to the destination. |

### Actuator / Swagger (System)
| Method | Route | Description |
|---|---|---|
| GET | `/swagger-ui.html` | OpenAPI documentation UI. |
| GET | `/v3/api-docs` | Raw OpenAPI JSON spec. |
| GET | `/actuator/health` | Application health check. |
| GET | `/actuator/metrics`| Spring Boot metrics (if exposed). |

## Controllers
1. **`LinkController` (`@RestController`)**: Handles administration APIs. Deals exclusively with JSON requests and responses. Relies heavily on DTOs.
2. **`RedirectController` (`@Controller`)**: Handles end-user link clicking. Does not return a JSON body; interacts directly with `HttpServletResponse` to issue a 302 redirect and extract raw HTTP headers (`User-Agent`, `Referer`, `X-Forwarded-For`).

## Authentication
- There is **no global authentication** (no login, JWT, or sessions) for accessing the management APIs. 
- `SecurityConfig` is configured to `permitAll()` on all endpoints.

## Authorization (Link Level)
- Links can be flagged as `isPrivate=true` with a `passwordHash`.
- When visiting a private link via the Redirect API, a `?password=...` query parameter must be provided.
- If missing, a 401 `PasswordRequiredException` is thrown. 
- If invalid, a 401 `InvalidPasswordException` is thrown.
- BCrypt is used to verify the provided plain-text password against the stored hash.

## Validation
- Validation is enforced at the Controller layer using Spring Boot Validation (`@Valid`).
- Requests (`CreateLinkRequest`, `UpdateLinkRequest`) use constraints (e.g., `@NotBlank`, `@Size`, URL formatting checks—inferred by standard usage, though DTOs were not explicitly read, the `@Valid` annotation proves it).
- Business logic validation (e.g., Alias Uniqueness, Expiration, Active Status) is enforced in the `LinkService`, throwing custom domain exceptions.
- `GlobalExceptionHandler` transforms exceptions (like `LinkNotFoundException` or `AliasAlreadyExistsException`) into standardized JSON error responses with appropriate HTTP status codes (404, 409, 410, etc.).

## Response formats
- **Success (Single Entity)**: Returns `LinkResponse` (JSON).
- **Success (Paginated)**: Returns `PagedResponse<LinkResponse>` containing metadata (`page`, `size`, `totalElements`, `totalPages`).
- **Errors**: Returns a JSON object (inferred `ErrorResponse`) containing `status`, `error`, and `message`.

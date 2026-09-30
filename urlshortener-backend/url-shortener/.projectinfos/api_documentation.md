# REST API Documentation — Snip.ly URL Shortener

This document details the REST API endpoints, request/response JSON structures, validation constraints, and specific edge-case error scenarios handled by the Spring Boot backend.

## Base URL
* **Development Backend:** `http://localhost:8080`
* **API Namespace:** `/api/links` (except redirect route)

---

## 1. REST Endpoints

### Create Short Link
Creates a short URL from a destination long URL. If a custom alias is provided, it is validated for format and uniqueness. If no alias is provided, a Base62 short code is auto-generated based on the database ID.

* **Method:** `POST`
* **Path:** `/api/links`
* **Content-Type:** `application/json`
* **Request Body:**
  ```json
  {
    "longUrl": "https://github.com",
    "alias": "gh",
    "expiryDays": 30
  }
  ```
  * `longUrl` *(String, Required)*: The destination URL. Must start with `http://` or `https://`.
  * `alias` *(String, Optional)*: Custom short code. Must be alphanumeric (plus hyphens), max 20 characters.
  * `expiryDays` *(Integer, Optional)*: Days until expiration (1 to 365). If null, link never expires.

* **Success Response (201 Created):**
  ```json
  {
    "id": 1,
    "shortCode": "gh",
    "longUrl": "https://github.com",
    "title": "",
    "isActive": true,
    "clickCount": 0,
    "expiresAt": "2026-07-23T14:01:31.249710Z",
    "createdAt": "2026-06-23T14:01:31.254190Z",
    "updatedAt": "2026-06-23T14:01:31.254190Z",
    "fullShortUrl": "http://localhost:8080/gh",
    "status": "Active"
  }
  ```

---

### List All Links
Retrieves a list of all created links. Supports optional full-text search, status-based filtering, and sorting.

* **Method:** `GET`
* **Path:** `/api/links`
* **Query Parameters:**
  * `search` *(String, Optional)*: Matches short code, long URL, or title.
  * `status` *(String, Optional)*: Filter by status: `Active`, `Expired`, `Inactive` (or `All`/null).
  * `sort` *(String, Optional, Default: `newest`)*: Sort order: `newest`, `oldest`, `clicks`.

* **Success Response (200 OK):**
  ```json
  [
    {
      "id": 1,
      "shortCode": "gh",
      "longUrl": "https://github.com",
      "title": "GitHub Homepage",
      "isActive": true,
      "clickCount": 14,
      "expiresAt": "2026-07-23T14:01:31.249710Z",
      "createdAt": "2026-06-23T14:01:31.254190Z",
      "updatedAt": "2026-06-23T14:01:47.354139Z",
      "fullShortUrl": "http://localhost:8080/gh",
      "status": "Active"
    }
  ]
  ```

---

### Get Single Link Details
Retrieves details for a specific short link.

* **Method:** `GET`
* **Path:** `/api/links/{code}`

* **Success Response (200 OK):**
  ```json
  {
    "id": 1,
    "shortCode": "gh",
    "longUrl": "https://github.com",
    "title": "GitHub Homepage",
    "isActive": true,
    "clickCount": 14,
    "expiresAt": "2026-07-23T14:01:31.249710Z",
    "createdAt": "2026-06-23T14:01:31.254190Z",
    "updatedAt": "2026-06-23T14:01:47.354139Z",
    "fullShortUrl": "http://localhost:8080/gh",
    "status": "Active"
  }
  ```

---

### Update Link (Partial Update)
Allows modifying the descriptive title or disabling/enabling a short link.

* **Method:** `PATCH`
* **Path:** `/api/links/{code}`
* **Content-Type:** `application/json`
* **Request Body:**
  ```json
  {
    "title": "New Updated Title",
    "isActive": false
  }
  ```
  * `title` *(String, Optional)*: Title metadata for the link (max 200 characters).
  * `isActive` *(Boolean, Optional)*: Toggles redirect status. If false, users attempting to access the short URL will receive a 410 Gone status.

* **Success Response (200 OK):**
  ```json
  {
    "id": 1,
    "shortCode": "gh",
    "longUrl": "https://github.com",
    "title": "New Updated Title",
    "isActive": false,
    "clickCount": 14,
    "expiresAt": "2026-07-23T14:01:31.249710Z",
    "createdAt": "2026-06-23T14:01:31.254190Z",
    "updatedAt": "2026-06-23T14:02:15.110294Z",
    "fullShortUrl": "http://localhost:8080/gh",
    "status": "Inactive"
  }
  ```

---

### Delete Link
Permanently deletes a short link from the database.

* **Method:** `DELETE`
* **Path:** `/api/links/{code}`

* **Success Response (204 No Content):**
  *(Empty Response Body)*

---

### Public Redirect Route
Resolves a short code, increments the click counter atomically, and issues a 302 redirect to the destination URL.

* **Method:** `GET`
* **Path:** `/{code}`

* **Success Response (302 Found):**
  * Redirects to the configured `longUrl`.
  * **Headers:**
    ```http
    Location: https://github.com
    ```

---

## 2. Validation & Edge-Case Error Handling

The application features a global exception handler that returns standardized error JSON bodies instead of default stack traces.

### Error Response Schema
```json
{
  "status": 400,
  "error": "Bad Request",
  "message": "Validation failed",
  "timestamp": "2026-06-23T14:01:02.110Z",
  "fieldErrors": {
    "longUrl": "URL must start with http:// or https://"
  }
}
```

### Handled Scenarios

| Scenario | HTTP Status | Message Code / Reason | Details |
|---|---|---|---|
| **Validation Failure** | `400 Bad Request` | `Bad Request` | Returned when bean validation constraints fail on incoming DTOs. Includes detailed `fieldErrors` map. |
| **Link Not Found** | `404 Not Found` | `Not Found` | Returned when requesting metadata or redirecting with a short code that does not exist in the database. |
| **Alias Already Exists** | `409 Conflict` | `Conflict` | Returned when trying to create a custom alias that has already been registered. |
| **Link Expired** | `410 Gone` | `Gone` | Returned when trying to access a redirect URL whose expiration timestamp (`expiresAt`) is in the past. |
| **Link Deactivated** | `410 Gone` | `Gone` | Returned when trying to redirect through a short link that has been toggled to `isActive = false`. |
| **Invalid Resource Route** | `404 Not Found` | `Not Found` | Spring Boot framework routing fallback handled gracefully using `NoResourceFoundException`. |
| **Server Error** | `500 Internal Server Error` | `Internal Server Error` | Unhandled runtime exceptions are intercepted, logged securely on the backend, and returned as a generic user-friendly error. |

---

## 3. Input Validation Rules

### Create Request Validation
* **`longUrl`**:
  * Must not be empty or blank (`@NotBlank`).
  * Must match regex `^https?://.*`. (Must start with `http://` or `https://`).
* **`alias`**:
  * Can be null or blank (will trigger auto-generation).
  * If provided, must match regex `^[a-zA-Z0-9-]*$`. (Letters, numbers, and hyphens only).
  * Maximum length is 20 characters (`@Size`).
* **`expiryDays`**:
  * Minimum value is 1 day.
  * Maximum value is 365 days.

### Update Request Validation
* **`title`**:
  * Maximum length is 200 characters (`@Size`).
* **`isActive`**:
  * Optional boolean.

---

## 4. Analytics

### Get Link Analytics Stats
Retrieves the aggregated daily statistics (clicks split by country, device, and referrer) for a specific short link.

* **Method:** `GET`
* **Path:** `/api/links/{code}/stats`

* **Success Response (200 OK):**
  ```json
  [
    {
      "date": "2026-06-24",
      "clickCount": 14,
      "countryCode": "US",
      "deviceType": "MOBILE",
      "referrerDomain": "t.co"
    },
    {
      "date": "2026-06-24",
      "clickCount": 2,
      "countryCode": "US",
      "deviceType": "DESKTOP",
      "referrerDomain": "direct"
    }
  ]
  ```

* **Test Coverage:**
  * **Verified Edge Cases:**
    * Simulating redirects with missing `Referer` headers defaults to `direct`.
    * Simulating redirects with unknown User-Agents defaults to `DESKTOP`.
    * Ensures atomic DB upserts function properly using async background threads.
    * Ensures fetching stats for non-existent links returns `404 Not Found`.

---

## 5. API & Integration Test Report
### 5.0 Current Run - 2026-06-25
**Scope:** URL Shortener API unit tests and API-to-PostgreSQL end-to-end tests
**Command:** `$env:JAVA_HOME='C:\Program Files\Java\jdk-26.0.1'; mvn.cmd test`
**Status:** PASS - 30 tests run, 0 failures, 0 errors, 0 skipped

| Test Class | Type | Tests | Result |
|---|---:|---:|---|
| `LinkControllerTest` | Web/API unit slice with mocked services | 7 | PASS |
| `LinkServiceTest` | Pure service unit tests with mocked repositories | 11 | PASS |
| `IntegrationTest` | MockMvc API-to-PostgreSQL end-to-end tests | 11 | PASS |
| `UrlShortenerApplicationTests` | Spring context smoke test | 1 | PASS |

Verified coverage added in this run:

* API unit coverage for controller validation, response status codes, structured errors, update/delete behavior, and stats response shape.
* Service unit coverage for alias handling, Base62 ID-offset generation, private-link password checks, redirect tracking, and delete cleanup ordering.
* API-to-PostgreSQL lifecycle coverage for create, persisted row verification, redirect click count, update, delete, and database absence.

Regression found and fixed:

* `DELETE /api/links/{code}` initially returned `500 Internal Server Error` when a link had analytics rows, because `link_analytics_daily.link_id` still referenced `links.id`.
* Added `LinkAnalyticsDailyRepository.deleteByLinkId(Long linkId)`.
* Updated `LinkService.deleteLink()` to delete analytics rows inside the same transaction before deleting the parent link.
* Added service unit coverage to verify analytics cleanup happens before the parent link delete.

### Historical Previous Run
**Date:** 2026-06-24
**Scope:** URL Shortener API (Core + Postgres Analytics)
**Status:** ✅ All 11 Integration Tests Passed (BUILD SUCCESS)

### 5.1 Core API Test Coverage
The integration test suite (`IntegrationTest.java`) simulates real HTTP requests using MockMvc against an actual PostgreSQL test database to ensure the entire layer stack works cohesively.

#### Link Creation (`POST /api/links`)
* ✅ **Standard URL Creation:** Verified that a valid URL generates a Base62 short code and returns a `201 Created` with a dynamically generated `qrCodeUrl`.
* ✅ **Custom Alias Creation:** Verified that users can define custom slugs (e.g., `my-alias`).
* ✅ **Duplicate Alias Prevention:** Tested that attempting to claim an existing alias correctly throws an `AliasAlreadyExistsException`, yielding a `409 Conflict`.
* ✅ **Invalid URL Formats:** Ensured that missing the `http://` or `https://` prefix is caught by `@Valid` constraints, yielding a `400 Bad Request`.

#### Security & Privacy
* ✅ **Private Link Creation:** Verified that setting `isPrivate = true` correctly hashes the provided password using BCrypt.
* ✅ **Unauthorized Access Prevention:** Verified that accessing a private link without a password or with an incorrect password blocks the redirect, yielding a `401 Unauthorized`.
* ✅ **Authorized Access:** Verified that providing the correct password successfully yields the `302 Found` redirect.

#### Lifecycle Management (`PATCH` & `DELETE`)
* ✅ **Updates:** Tested updating metadata (titles) and toggling the `isActive` flag.
* ✅ **Deactivation Enforcement:** Verified that accessing an inactive link safely catches a `LinkInactiveException`, yielding a `410 Gone`.
* ✅ **Deletion:** Verified that `DELETE /api/links/{code}` removes the record, causing subsequent access attempts to yield `404 Not Found`.

### 5.2 Analytics Test Coverage
The new PostgreSQL analytics pipeline (combining async UPSERTs and aggregated reporting) was rigorously tested.

#### Click Tracking & Geolocation Defaults
* ✅ **Atomic Upserts (Postgres ON CONFLICT):** Tested the new native SQL `ON CONFLICT` strategy, confirming that high-concurrency inserts properly execute `UPDATE click_count = click_count + 1`.
* ✅ **User-Agent Parsing:** Simulated requests with iPhone and Windows User-Agents, verifying classification as `MOBILE` and `DESKTOP`.
* ✅ **Referrer Extraction:** Simulated requests coming from `https://t.co/xyz` and verified the analytics engine extracted just the domain (`t.co`). Requests without referrers were logged as `direct`.

#### Analytics Reporting (`GET /api/links/{code}/stats`)
* ✅ **Data Aggregation:** Verified it returns the correct shape (`LinkStatsResponse`). Asserted that simulated clicks were correctly binned into separate JSON objects.


# API Test Results

Date: 2026-06-25

Command:

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-26.0.1'; mvn.cmd test
```

Result: PASS

| Test Class | Tests | Failures | Errors | Skipped |
|---|---:|---:|---:|---:|
| `LinkControllerTest` | 7 | 0 | 0 | 0 |
| `LinkServiceTest` | 11 | 0 | 0 | 0 |
| `IntegrationTest` | 11 | 0 | 0 | 0 |
| `UrlShortenerApplicationTests` | 1 | 0 | 0 | 0 |

Total: 30 tests, 0 failures, 0 errors, 0 skipped.

Notes:

* Added API unit tests for controller validation, response status codes, structured errors, update/delete behavior, and stats response shape.
* Added service unit tests for alias handling, Base62 ID-offset generation, private-link password checks, redirect tracking, and delete cleanup ordering.
* Added API-to-PostgreSQL lifecycle coverage for create, persisted row verification, redirect click count, update, delete, and database absence.
* Fixed a delete-path regression where links with analytics rows returned `500` because the analytics table still referenced the parent link.

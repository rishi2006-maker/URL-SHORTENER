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

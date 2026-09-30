# Project Info Rule

Always consult the documentation inside the `.projectinfos` directory before making architectural decisions, adding new endpoints, or modifying the database schema. 
Key files to reference include:
- `PROJECT_DOCUMENTATION.md` for overall architecture and context.
- `REQUIREMENTS_AND_USER_PERSONAS.md` for feature requirements and constraints.
- `api_documentation.md` for REST endpoint contracts and validations.
- `database_schemas.md` for PostgreSQL and MongoDB table/collection schemas.
- `walkthrough.md` for the current status of the implementation.

Make sure to keep these files updated whenever you complete a major feature.

# API Documentation Maintenance Rule

Always update the `api_documentation.md` file whenever you implement new endpoints, fix bugs, or run tests. The API documentation must include:
- Detailed information about the endpoints (request/response schema, headers, status codes).
- The current implementation progress.
- Specifics on working test cases and edge cases that have been verified for each endpoint.

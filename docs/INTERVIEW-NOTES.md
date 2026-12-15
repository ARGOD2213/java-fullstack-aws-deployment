# Interview notes

Short answers to the questions this project usually raises, each tied to code in the repo.

## What is it?

A JHipster 9.1 monolith: Spring Boot 4 (Java 21) serves a REST API under `/api/**` and the compiled React 19 SPA from
the same jar. Domain: users own bank accounts, accounts have operations, operations carry labels (many-to-many).

## How does authentication work?

- `POST /api/authenticate` checks the username/password (BCrypt hashes in the `jhi_user` table) and returns a JWT
  signed with HS512 (`SecurityUtils.JWT_ALGORITHM`, `SecurityJwtConfiguration`).
- The SPA sends it as `Authorization: Bearer ...`. Spring Security's resource-server support validates the signature
  and expiry on each request. There is no server-side session.
- Token lifetime is 24 h (30 days with "remember me"), set by `jhipster.security.authentication.jwt.*`.
- The signing key comes from `JHIPSTER_SECURITY_AUTHENTICATION_JWT_BASE64_SECRET`. The sample key in
  `application-secret-samples.yml` is only for dev and CI.
- Limitations to mention: no refresh tokens and no revocation list. A stolen token is valid until it expires.

## How is authorization done?

- URL rules in `SecurityConfiguration`: `/api/admin/**` needs `ROLE_ADMIN`, the rest of `/api/**` needs any
  authenticated user.
- Object-level rules in the resources (added on top of the generated code):
  - `BankAccountResource`: non-admins only see their own accounts, new and updated accounts are always assigned to
    the caller.
  - `OperationResource`: an operation belongs to the owner of its bank account, and a non-admin cannot book an
    operation on someone else's account.
- Before this change, any logged-in user could read or change any account by id. That is an insecure direct object
  reference (OWASP API1, broken object level authorization).
- Foreign objects answer `404` rather than `403`, so ids cannot be probed.
- Proved by `BankAccountOwnershipIT` and `OperationOwnershipIT`.

## Caching

- Ehcache is the Hibernate second-level cache (`CacheConfiguration`). Entities annotated `@Cache` are served from
  memory after the first load, with a TTL and a max entry count from `jhipster.cache.ehcache.*`.
- The cache is per JVM. Running several instances would need a distributed cache (for example Redis or Hazelcast), or
  the second-level cache turned off for entities that change often.

## Database and migrations

- H2 in memory for dev and tests, MySQL for prod.
- Liquibase changelogs (`src/main/resources/config/liquibase`) create the schema. The same changelogs run in tests,
  so schema drift shows up in CI.

## Testing strategy

- Integration tests (`*IT`) boot the full Spring context with MockMvc and `@WithMockUser`. They run in a transaction
  or clean up after each test.
- CI runs them twice: on H2, and against real MySQL in Testcontainers (`-Pprod`).
- `TechnicalStructureTest` (ArchUnit) enforces which layers may use which. For example, only config may depend on the
  web layer, and the domain may not depend on repositories.
- Frontend: Vitest unit tests for reducers and components, plus ESLint and Prettier in CI. Cypress e2e specs exist but
  are not run in CI because they need a running app and a browser.

## What would you do next?

- Deployment: there is no cloud infrastructure code yet. A natural path is a Jib image pushed to a registry, a managed
  MySQL database, and the JWT secret from a secrets manager, with a deploy job gated on the CI checks.
- Refresh tokens with rotation, or short-lived access tokens.
- Rate limiting on `/api/authenticate`.
- Moving the ownership checks into a service layer, or into `@PostAuthorize` / `@PreAuthorize` expressions.

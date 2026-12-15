# Java full-stack banking sample (Spring Boot 4 + React 19)

[![CI](https://github.com/ARGOD2213/java-fullstack-aws-deployment/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/ARGOD2213/java-fullstack-aws-deployment/actions/workflows/ci.yml)

This README is a knowledge-transfer (KT) document. Read it once from top to bottom and you should be able to open any
class in the repo and explain what it does, why it is there and what happens when something goes wrong.

Short interview answers are in [docs/INTERVIEW-NOTES.md](docs/INTERVIEW-NOTES.md). They follow the same structure.

**Contents:** 1. What it does - 2. Architecture - 3. Project structure - 4. Database - 5. API walkthrough - 6. Cross-cutting concerns - 7. Run and test - 8. Known limits

---

## 1. What the project does

A small online-banking back office. Users log in, open **bank accounts**, book **operations** (money in or out) on them
and tag operations with **labels** such as "groceries" or "salary". Admins can see everything and manage users.

It started as a JHipster 9.1 sample and was extended with an ownership check (a user can only touch their own
accounts), a service layer for the banking entities, CI and tests. Backend and React frontend ship as **one Spring Boot
jar** (a monolith).

| Layer      | Technology                                                                                     |
| ---------- | ---------------------------------------------------------------------------------------------- |
| Language   | Java 21                                                                                        |
| Backend    | Spring Boot 4, Spring Web MVC, Spring Security (stateless JWT, HS512), Spring Data JPA         |
| ORM        | Hibernate, with Ehcache as the second-level cache                                              |
| Database   | H2 in memory (dev and default tests), MySQL (prod); schema created by Liquibase                |
| Mapping    | MapStruct (entity to DTO and back)                                                             |
| Frontend   | React 19, TypeScript, Redux Toolkit, Webpack                                                   |
| Tests      | JUnit 5, Spring MockMvc integration tests, Testcontainers (MySQL), ArchUnit, Vitest, Cypress   |
| Build / CI | Maven wrapper, GitHub Actions (backend on H2 and on MySQL, frontend lint + tests + build)      |
| Packaging  | Executable jar, Docker image with Jib (`./mvnw -Pprod verify jib:dockerBuild`), Docker Compose |

> Deployment status: there is no AWS (or other cloud) infrastructure code in this repo yet. CI builds and tests the
> app; it does not deploy it. `src/main/docker` holds Docker Compose files to run the app with MySQL on your machine.

---

## 2. Architecture

```mermaid
flowchart LR
    Browser["React SPA<br/>(served by the same jar)"] -->|"JSON over HTTP<br/>Authorization: Bearer JWT"| Filters

    subgraph App["Spring Boot application (one JVM)"]
        Filters["Spring Security filter chain<br/>SecurityConfiguration<br/>(JWT check, URL rules)"] --> Controllers
        Controllers["REST controllers<br/>web/rest/*Resource"] --> Services
        Controllers -->|"labels, authorities<br/>(no service)"| Repos
        Services["Services<br/>BankAccountService, OperationService,<br/>UserService, MailService"] --> Repos
        Repos["Spring Data JPA repositories<br/>repository/*Repository"] --> Hibernate["Hibernate<br/>+ Ehcache L2 cache"]
        Errors["ExceptionTranslator<br/>(@ControllerAdvice, RFC 7807 errors)"] -.-> Controllers
    end

    Hibernate --> DB[("H2 (dev/test)<br/>MySQL (prod)")]
    Liquibase["Liquibase changelogs"] -->|"creates tables at startup"| DB
    Services -.->|"@Async e-mails"| SMTP["SMTP server"]
```

**React SPA.** The browser app in `src/main/webapp`. It calls the REST API with the JWT it got at login. In production
it is compiled into the jar and served by Spring Boot, so there is only one thing to deploy.

**Security filter chain.** Every request first passes through Spring Security, configured in `SecurityConfiguration`.
It reads the `Authorization: Bearer <token>` header, checks the JWT signature and expiry (decoder built in
`SecurityJwtConfiguration`) and applies the URL rules (for example `/api/admin/**` needs `ROLE_ADMIN`). No token or a
bad token gives **401**; a valid token with the wrong role gives **403**. There is no HTTP session: every request
carries its own token.

**REST controllers** (`web/rest/*Resource`). They only deal with HTTP: read the request, check simple things (for
example "a new account must not have an id"), call a service and build the response with the right status and headers.

**Services** (`service/*Service`). The business rules and the transaction boundaries. `BankAccountService` and
`OperationService` hold the ownership rule ("a user may only touch their own accounts"). `UserService` holds
registration, activation, password reset and admin user management. `MailService` sends e-mails in the background.

**Repositories** (`repository/*Repository`). Spring Data JPA interfaces. Spring builds the SQL from the method name (for
example `findOneByLogin`) or from the `@Query` on the method.

**Hibernate + Ehcache.** Hibernate turns entity objects into SQL. Ehcache keeps recently read entities in memory (the
second-level cache) so reading the same row again does not hit the database.

**ExceptionTranslator.** One `@ControllerAdvice` that turns every exception into a JSON error in the RFC 7807 "problem
details" format, with the right status code.

**Liquibase.** Creates and updates the tables when the app starts, from the XML changelogs in
`src/main/resources/config/liquibase`. The same changelogs run in the tests, so a schema mistake fails CI.

### One request end to end (a user books an operation)

```mermaid
sequenceDiagram
    participant B as Browser
    participant S as Security filters
    participant C as OperationResource
    participant Svc as OperationService
    participant BA as BankAccountService
    participant R as OperationRepository
    participant DB as Database

    B->>S: POST /api/operations + Bearer JWT
    S->>S: check signature and expiry (401 if bad)
    S->>C: createOperation(dto)
    C->>C: id must be null (else 400 idexists)
    C->>Svc: create(dto)
    Note over Svc: transaction starts (@Transactional)
    Svc->>BA: findAccessibleAccount(bankAccountId)
    BA->>DB: select bank_account join owner
    BA-->>Svc: empty if not the caller's account (then 400)
    Svc->>R: save(operation)
    R->>DB: insert into operation, rel_operation__label
    Note over Svc: transaction commits
    Svc-->>C: OperationDTO
    C-->>B: 201 Created + Location header
```

---

## 3. Project structure

Only the folders and classes you will be asked about. Java code lives under `src/main/java/io/github/jhipster/sample/`.

```text
JhipsterSampleApplicationReactApp.java   Main class (starts Spring Boot)
config/
  SecurityConfiguration.java             URL rules, JWT resource server, 401/403 handlers, security headers, BCrypt
  SecurityJwtConfiguration.java          JWT encoder/decoder built from the base64 secret (HS512)
  CacheConfiguration.java                Ehcache setup: which caches exist, time-to-live and size
  DatabaseConfiguration.java             Switches on JPA repositories and transaction management
  LiquibaseConfiguration.java            Runs the Liquibase changelogs at startup
  WebConfigurer.java                     CORS (dev profile) and servlet settings
  LoggingAspectConfiguration.java        Switches on LoggingAspect in the dev profile
domain/                                  JPA entities = database tables
  BankAccount.java                       bank_account (name, balance, owner)
  Operation.java                         operation (date, description, amount, bank account, labels)
  Label.java                             label
  User.java, Authority.java              jhi_user and jhi_authority (login, password hash, roles)
  AbstractAuditingEntity.java            created_by / created_date / last_modified_* columns (used by User)
repository/                              Spring Data JPA interfaces, one per entity
  BankAccountRepository.java             findByUserIsCurrentUser(), fetch-join queries for the owner
  OperationRepository.java               findAllWithEagerRelationshipsByOwnerLogin(login, pageable), fetch joins
  OperationRepositoryWithBagRelationshipsImpl.java   loads the labels of a page of operations in one extra query
  LabelRepository.java, UserRepository.java, AuthorityRepository.java
service/                                 Business rules + transactions
  BankAccountService.java                CRUD for accounts + the ownership rule (findAccessibleAccount)
  OperationService.java                  CRUD for operations + "may this user book on that account?"
  BankAccountAccessException.java        Thrown when an account rule is broken; controllers turn it into 400
  UserService.java                       Register, activate, reset password, admin user management, cache eviction
  MailService.java                       Activation / reset e-mails, sent asynchronously (@Async)
  dto/                                   Objects sent to and from the API (BankAccountDTO, OperationDTO, ...)
  mapper/                                MapStruct mappers entity <-> DTO (BankAccountMapper, ...)
security/
  SecurityUtils.java                     "Who is calling?" helpers: getCurrentUserLogin(), hasCurrentUserThisAuthority()
  DomainUserDetailsService.java          Loads a user by login or e-mail at login time
  AuthoritiesConstants.java              ROLE_ADMIN, ROLE_USER, ROLE_ANONYMOUS
web/rest/                                REST controllers
  AuthenticateController.java            POST /api/authenticate (login, returns the JWT)
  AccountResource.java                   /api/register, /api/activate, /api/account/** (the logged-in user)
  UserResource.java                      /api/admin/users/** (admin only)
  PublicUserResource.java                GET /api/users (ids and logins only)
  AuthorityResource.java                 /api/authorities (admin only)
  BankAccountResource.java               /api/bank-accounts/**
  OperationResource.java                 /api/operations/**
  LabelResource.java                     /api/labels/**
  errors/ExceptionTranslator.java        Global exception handler (RFC 7807 problem details)
  errors/BadRequestAlertException.java   400 with an error key and alert headers
src/main/resources/config/
  application.yml, application-dev.yml, application-prod.yml   Settings per profile
  liquibase/changelog/*.xml              Table definitions and constraints
src/test/java/...                        Unit tests, *IT integration tests, ArchUnit test
.github/workflows/ci.yml                 CI pipeline
```

**Why do labels and authorities have no service class?** They have no business rules: no owner, nothing to check except
"does it exist". A service would only forward each call to the repository, so `LabelResource` and `AuthorityResource`
call their repository directly and are `@Transactional` themselves. Bank accounts, operations and users have real rules,
so they have a service.

**The layer rules are enforced by a test.** `TechnicalStructureTest` (ArchUnit) fails the build if, for example, a
service imports a web class or the domain imports a repository. That is why the services throw
`BankAccountAccessException` (a service class) and not the web error classes.

**Small code note.** You will see `optional.orElseThrow()` right after an `isEmpty()` check in the services. It does
the same as `get()`; the Modernizer check in the build asks for `orElseThrow()`.

---

## 4. Database

Tables come from the Liquibase changelogs in `src/main/resources/config/liquibase/changelog`. Primary keys are `bigint`
auto-increment (`GenerationType.IDENTITY` in the entities).

```mermaid
erDiagram
    JHI_USER ||--o{ BANK_ACCOUNT : "owns (user_id)"
    BANK_ACCOUNT ||--o{ OPERATION : "has (bank_account_id)"
    OPERATION }o--o{ LABEL : "rel_operation__label"
    JHI_USER }o--o{ JHI_AUTHORITY : "jhi_user_authority"
    BANK_ACCOUNT {
        bigint id PK
        varchar name
        decimal balance
        bigint version
        bigint user_id FK
    }
    OPERATION {
        bigint id PK
        timestamp date
        varchar description
        decimal amount
        bigint bank_account_id FK
    }
    LABEL {
        bigint id PK
        varchar label
    }
    JHI_USER {
        bigint id PK
        varchar login UK
        varchar email UK
        varchar password_hash
        boolean activated
    }
```

| Table                  | Key columns                                                                            | Constraints and why they exist                                                                                                                                                                                                                                                        |
| ---------------------- | -------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `jhi_user`             | `login`, `email`, `password_hash` (BCrypt), `activated`, `activation_key`, `reset_key` | **Unique `ux_user_login` and `ux_user_email`** = duplicate protection. Even if two sign-ups with the same login get past the Java check at the same moment, the database rejects the second insert.                                                                                   |
| `jhi_authority`        | `name` (primary key, e.g. `ROLE_ADMIN`)                                                | The role name is the primary key, so a role cannot exist twice.                                                                                                                                                                                                                       |
| `jhi_user_authority`   | `user_id`, `authority_name`                                                            | **Composite primary key (user_id, authority_name)**: a user cannot get the same role twice. Foreign keys to both tables.                                                                                                                                                              |
| `bank_account`         | `name` (not null), `balance` decimal(21,2) (not null), `version` (not null), `user_id` | **FK `user_id` -> `jhi_user`**: an account can only point to a real user, and a user who still owns accounts cannot be deleted. `decimal`, not float, so money is exact. No unique constraint: two accounts may share a name. `version` is the optimistic lock counter (section 5.2). |
| `operation`            | `date` (not null), `description`, `amount` decimal(21,2) (not null), `bank_account_id` | **FK `bank_account_id` -> `bank_account`**: an operation cannot point to a missing account, and an account that still has operations cannot be deleted.                                                                                                                               |
| `label`                | `label` (not null; at least 3 characters, checked by `@Size` in Java)                  | No unique constraint, so two labels with the same text are allowed.                                                                                                                                                                                                                   |
| `rel_operation__label` | `operation_id`, `label_id`                                                             | **Composite primary key (operation_id, label_id)**: the same label cannot be attached twice to one operation. Foreign keys to both tables.                                                                                                                                            |

**Indexes.** Primary keys and unique constraints are indexed. The changelogs declare no other indexes. MySQL (InnoDB)
creates an index for every foreign key column on its own, which covers the lookups this app does (`bank_account.user_id`,
`operation.bank_account_id`). An index on `bank_account(user_id, name)` would be the next one if accounts were searched
by name.

**Sample data.** In the dev profile Liquibase also loads fake rows (context `faker`) from
`src/main/resources/config/liquibase/fake-data`. The default users and roles in `src/main/resources/config/liquibase/data`
are loaded in every profile.

---

## 5. API walkthrough

How to read this section:

- **Who** = who may call it. "Any logged-in user" means any valid JWT (the `/api/**` rule in `SecurityConfiguration`).
- **Flow** = the classes and methods the request passes through, in order.
- Every write on bank accounts and operations runs inside one transaction of its service: either everything in the
  method is saved or, on a runtime exception, nothing is.
- Error bodies are RFC 7807 JSON built by `ExceptionTranslator`, for example
  `{"title":"Entity not found","status":400,"message":"error.idnotfound","entityName":"bankAccount","errorKey":"idnotfound"}`.

### 5.1 Authentication

#### POST /api/authenticate (login)

**Who:** anyone.

```json
{ "username": "user", "password": "user", "rememberMe": false }
```

Response `200 OK` (the token is also sent in the `Authorization` response header):

```json
{ "id_token": "eyJhbGciOiJIUzUxMiJ9..." }
```

**Flow:** `AuthenticateController.authorize()` -> Spring `AuthenticationManager` ->
`DomainUserDetailsService.loadUserByUsername()` -> `UserRepository.findOneWithAuthoritiesByLogin()` (or
`findOneWithAuthoritiesByEmailIgnoreCase()` when an e-mail was typed) -> tables `jhi_user`, `jhi_user_authority` ->
`AuthenticateController.createToken()`.

1. `@Valid` checks the body (username and password present).
2. The authentication manager loads the user. A user who never activated their account is rejected
   (`UserNotActivatedException`).
3. The typed password is compared with the stored BCrypt hash. Wrong password -> `BadCredentialsException` -> **401**.
4. `createToken()` builds the JWT: `sub` = login, `auth` = roles separated by spaces, `userId`, `iat`, `exp`. It is
   valid 24 hours, or 30 days with `rememberMe` (`jhipster.security.authentication.jwt.token-validity-in-seconds*`).
5. The token is signed with HS512 and the base64 secret (`SecurityJwtConfiguration.jwtEncoder()`).

**Interview angles:**

- _Stateless:_ the server stores no session. Each later request sends `Authorization: Bearer <token>`, and the resource
  server filter checks signature and expiry with `SecurityJwtConfiguration.jwtDecoder()`. Any app instance can check any
  token, so running more instances needs no shared session store.
- _Caching:_ `findOneWithAuthoritiesByLogin` is `@Cacheable("usersByLogin")`, so repeated logins skip the database.
  `UserService.clearUserCaches()` evicts the entry whenever the user changes (password, activation, roles).
- _Failure handling:_ invalid signature, expired and malformed tokens are counted by `SecurityMetersService` before the
  401 goes out (visible on `/management/prometheus`).
- _Gaps:_ no refresh token and no revocation, so a stolen token works until it expires. No rate limit or lockout on
  wrong passwords. The secret must come from the environment (`JHIPSTER_SECURITY_AUTHENTICATION_JWT_BASE64_SECRET`);
  the value in `application-secret-samples.yml` is for dev and CI only.

#### GET /api/authenticate (am I logged in?)

**Who:** anyone. **Flow:** `AuthenticateController.isAuthenticated()`. Answers **204** when a valid token was sent and
**401** otherwise. No database access.

### 5.2 Bank accounts: /api/bank-accounts

Classes: `BankAccountResource` -> `BankAccountService` -> `BankAccountRepository` -> table `bank_account` (owner read
from `jhi_user`). DTO `BankAccountDTO`, mapper `BankAccountMapper`.

**The ownership rule (IDOR protection), used by every endpoint below.** It lives in
`BankAccountService.findAccessibleAccount(id)`:

1. Load the account with its owner (`BankAccountRepository.findOneWithEagerRelationships(id)`, one fetch-join query).
2. Caller has `ROLE_ADMIN` -> return it.
3. Caller is the owner (`isOwnedByCurrentUser(account)`: owner login equals the login in the JWT) -> return it.
4. Otherwise -> return empty, **exactly as if the account did not exist**.

Without this rule any logged-in user could read or change any account by changing the id in the URL. That bug class is
called IDOR (insecure direct object reference) or BOLA (broken object level authorization, OWASP API Security #1). The
answer is "not found" (404, or 400 `idnotfound` on updates) and not 403, so nobody can even learn which ids exist.

#### POST /api/bank-accounts (open an account)

**Who:** any logged-in user.

```json
{ "name": "Checking", "balance": 100.0 }
```

Response `201 Created`, header `Location: /api/bank-accounts/1501`:

```json
{ "id": 1501, "name": "Checking", "balance": 100.0, "version": 0, "user": { "id": 1100, "login": "user" } }
```

**Flow:** `BankAccountResource.createBankAccount()` -> `BankAccountService.create()` -> `BankAccountRepository.save()`
-> `insert into bank_account`.

1. `@Valid` checks `BankAccountDTO`: `name` and `balance` are `@NotNull`. Failure -> **400** with `fieldErrors`.
2. Body has an `id` -> **400** `idexists` (a create must never overwrite an existing row).
3. The service maps the DTO to an entity. For a non-admin the owner is **forced to the caller**
   (`bankAccount.setUser(getCurrentUser())`), whatever `user` the body contains. An admin may choose any owner.
4. Save, map back to a DTO, answer 201 with the new id.

**Interview angles:**

- _Duplicates / idempotency:_ none. The same POST sent twice (double click, client retry after a timeout) creates two
  accounts: there is no idempotency key and no unique constraint on `(user_id, name)`. Fix: an `Idempotency-Key` header
  saved with a unique constraint, or a unique constraint on `(user_id, name)` if names must be unique per user.
- _Transactions:_ one insert in one transaction; on failure nothing is stored.
- _Failure:_ database down -> the repository throws a `DataAccessException` -> `ExceptionTranslator` answers **500**
  (in prod the detail only says "Failure during data access").
- _Edge case:_ if the caller's user row was deleted after the token was issued, `getCurrentUser()` throws
  `BankAccountAccessException` with key `usernotfound`, and the controller answers **400**.

#### PUT /api/bank-accounts/{id} (replace all fields)

**Who:** the owner, or an admin.

**Flow:** `BankAccountResource.updateBankAccount()` -> `checkIdInPathMatchesBody()` -> `BankAccountService.update()`
-> `findAccessibleAccount()` -> `checkVersionIsCurrent()` -> `BankAccountRepository.saveAndFlush()` ->
`update bank_account ... where id = ? and version = ?`.

1. `@Valid` body check, then `checkIdInPathMatchesBody()`: no id in the body -> 400 `idnull`; URL id different from body
   id -> 400 `idinvalid`.
2. `findAccessibleAccount(id)` is empty -> the service returns `Optional.empty()` -> the controller answers **400**
   `idnotfound` (same answer for "does not exist" and "not yours").
3. `checkVersionIsCurrent()`: the body carries the `version` the client last read. If it is not the stored version,
   someone else changed the account in between -> `ObjectOptimisticLockingFailureException` -> **409 Conflict**. A body
   without `version` skips this check (older clients keep working).
4. For a non-admin the owner is set back to the caller, so a user cannot hand their account to someone else.
5. `saveAndFlush()` writes the new state; Hibernate adds `version = version + 1` to the update. 200 with the saved DTO,
   which carries the new version.

**Interview angles:**

- _Concurrency (lost update):_ `BankAccount` has a **`@Version` column (optimistic locking)**. Example: two browser
  tabs both show balance 100 at version 0. One saves 150 -> the row becomes version 1. The other saves 80 with version 0
  -> **409 Conflict** (message key `error.concurrencyFailure`), and the 150 is kept. The check works on two levels: the
  service compares the version from the request with the stored one (`checkVersionIsCurrent()`), and Hibernate's
  `where version = ?` on the UPDATE catches the case where two requests pass that check at the same moment (the second
  update matches 0 rows). Both end up as a `ConcurrencyFailureException`, which `ExceptionTranslator.getMappedStatus()`
  maps to 409. The client should reload the account and try again. `BankAccountOptimisticLockingIT` proves it.
  Optimistic, not pessimistic, because conflicting edits of one account are rare and no row lock is held between the
  read and the write.
- _Idempotency:_ PUT is idempotent here: the same body sent twice gives the same final row.
- _Transactions:_ the ownership check and the write happen in the same service transaction.

#### PATCH /api/bank-accounts/{id} (change some fields)

**Who:** the owner, or an admin. Content type `application/json` or `application/merge-patch+json`.

```json
{ "id": 1501, "balance": 250.0 }
```

**Flow:** `BankAccountResource.partialUpdateBankAccount()` -> `BankAccountService.partialUpdate()` ->
`findAccessibleAccount()` -> `checkVersionIsCurrent()` -> `BankAccountMapper.partialUpdate()` ->
`BankAccountRepository.saveAndFlush()`.

1. Same id checks as PUT (no `@Valid`, because a PATCH may leave fields out).
2. Not accessible -> 400 `idnotfound`.
3. For a non-admin, `user` in the body is set to null; the mapper skips null fields, so the owner never changes.
4. If the body has a `version` that is not the stored one -> **409 Conflict**, as for PUT.
5. The mapper copies only the non-null fields onto the loaded entity; save; 200.

**Interview angles:** same optimistic locking as PUT. A PATCH cannot set a field to null (null means "leave it").

#### GET /api/bank-accounts (list)

**Who:** any logged-in user. An admin sees all accounts, anyone else only their own.

**Flow:** `BankAccountResource.getAllBankAccounts(eagerload)` -> `BankAccountService.findAll(eagerload)` ->
`BankAccountRepository.findByUserIsCurrentUser()` for a regular user, `findAllWithEagerRelationships()` (or `findAll()`
with `?eagerload=false`) for an admin.

1. Regular user: `findByUserIsCurrentUser()` runs `... where bankAccount.user.login = ?#{authentication.name}`. The
   owner filter is **in the SQL**, so other users' rows are never even loaded.
2. Admin with `eagerload=true` (the default): one query with `left join fetch bankAccount.user`, so the owners come in
   the same query. This avoids the **N+1 query problem** (1 query for the list plus 1 query per account for its owner).
3. `@Transactional(readOnly = true)`: Hibernate skips dirty checking, which makes the read cheaper.

**Interview angles:** _Caching:_ `BankAccount` is `@Cache(READ_WRITE)`, so loading the same account by id again comes
from Ehcache. List queries are not cached (no query cache). _Gap:_ no paging on this endpoint.

#### GET /api/bank-accounts/{id}

**Who:** the owner, or an admin. **Flow:** `BankAccountResource.getBankAccount()` -> `BankAccountService.findOne()` ->
`findAccessibleAccount()`. 200, or **404** if it does not exist or is not yours (`ResponseUtil.wrapOrNotFound`).

#### DELETE /api/bank-accounts/{id}

**Who:** the owner, or an admin. **Flow:** `BankAccountResource.deleteBankAccount()` -> `BankAccountService.delete()`
-> `findAccessibleAccount()` (regular users only) -> `BankAccountRepository.deleteById()`.

1. Regular user and not accessible -> the service returns `false` -> **404**.
2. Otherwise delete -> **204 No Content**.

**Interview angles:**

- _Idempotency:_ an admin deleting a missing id also gets 204 (Spring Data ignores a missing id), so a repeated DELETE
  is harmless.
- _Referential integrity:_ if the account still has operations, the foreign key `operation.bank_account_id` makes the
  database reject the delete when the transaction commits. Spring turns that into a `DataIntegrityViolationException`,
  `ExceptionTranslator` answers **409 Conflict**, and the account stays as it was (the transaction rolls back). Delete
  the operations first. `ReferentialIntegrityIT` proves this.

### 5.3 Operations: /api/operations

Classes: `OperationResource` -> `OperationService` -> `OperationRepository` (and `BankAccountService` for the account
rule) -> tables `operation`, `rel_operation__label`. DTO `OperationDTO`, mapper `OperationMapper`.

**Ownership rule:** an operation belongs to the owner of its bank account.

- `OperationService.findAccessibleOperation(id)` loads the operation with its bank account and labels and returns it
  only for an admin, or when `BankAccountService.isOwnedByCurrentUser(operation.getBankAccount())` is true.
- `OperationService.checkCurrentUserCanUseBankAccount(dto, required)` makes sure a regular user only books on **their
  own** account. Without it, a user could add operations to another customer's account by sending that account's id.

> Important: saving an operation does **not** change `bank_account.balance`. The balance is a separate field that is
> only changed through the bank account endpoints. See section 8.

#### POST /api/operations (book an operation)

**Who:** any logged-in user, on their own account.

```json
{
  "date": "2026-12-15T09:00:00Z",
  "description": "Coffee",
  "amount": -3.5,
  "bankAccount": { "id": 1501 },
  "labels": [{ "id": 1500 }]
}
```

Response `201 Created` with the saved operation (bank account shown as `{id, name}`, labels as `{id, label}`).

**Flow:** `OperationResource.createOperation()` -> `OperationService.create()` ->
`checkCurrentUserCanUseBankAccount(dto, true)` -> `BankAccountService.findAccessibleAccount()` ->
`OperationRepository.save()` -> `insert into operation` and `insert into rel_operation__label`.

1. `@Valid`: `date` and `amount` are `@NotNull`. Body with an `id` -> 400 `idexists`.
2. Regular user without a bank account -> `BankAccountAccessException` key `bankaccountrequired`; with someone else's
   (or a missing) account -> key `bankaccountnotfound`. The controller catches it and answers **400** with that key.
3. Save; 201.

**Interview angles:**

- _Duplicates:_ no idempotency key, so a retried POST books the operation twice. For payments this is the most
  important gap: the client should send a unique request id, stored with a unique constraint, so a retry returns the
  first result instead of booking again.
- _Concurrency:_ two operations booked at the same moment on one account are two separate inserts; they do not clash,
  because nothing updates the account row. If booking **did** update the balance, the code would need one of: an atomic
  SQL update (`update bank_account set balance = balance + :amount where id = :id`), a pessimistic lock
  (`@Lock(LockModeType.PESSIMISTIC_WRITE)` = `select ... for update` on the account row first), or the existing
  `@Version` plus a retry. Because the account already has `@Version`, a plain "read balance, add amount, save" would
  not lose an update silently: the slower request would fail with 409 and would have to be retried. For a busy account
  the atomic SQL update is the better choice, because it never fails and needs no retry.
- _Account fields in the request:_ only the account id is used; the operation is linked to the stored account row, so
  sending a different account name or balance inside an operation changes nothing (`OperationKeepsBankAccountIT`).
- _Transactions:_ the account check and the inserts share one transaction (`OperationService` is `@Transactional`). If
  the label insert fails, the operation insert is rolled back too.
- _Validation gap:_ any amount is accepted, including 0; there is no "enough money" check.

#### PUT /api/operations/{id} and PATCH /api/operations/{id}

**Who:** the owner of the operation's account, or an admin.

**Flow (PUT):** `OperationResource.updateOperation()` -> `checkIdInPathMatchesBody()` -> `OperationService.update()` ->
`findAccessibleOperation()` -> `checkCurrentUserCanUseBankAccount(dto, true)` -> `OperationRepository.save()`.

**Flow (PATCH):** `OperationResource.partialUpdateOperation()` -> `OperationService.partialUpdate()` ->
`findAccessibleOperation()` -> `checkCurrentUserCanUseBankAccount(dto, false)` -> `OperationMapper.partialUpdate()` ->
`OperationRepository.save()`.

1. Id checks (400 `idnull` / `idinvalid`).
2. Operation missing or on someone else's account -> 400 `idnotfound`.
3. If the body names a bank account, it must be the caller's own, otherwise 400 `bankaccountnotfound`. This stops a user
   from moving their operation onto another customer's account. In a PATCH, no bank account means "keep the current one".
4. The operation is linked to the **stored** account row by id (`linkStoredBankAccount()`, which uses
   `BankAccountRepository.getReferenceById()`). The account fields inside the request (name, balance, version) are
   ignored, so an operation request can never rename an account or change its balance. `OperationKeepsBankAccountIT`
   proves it.
5. Save; 200.

**Interview angles:** `Operation` has no `@Version`, so concurrent edits of one operation are last-write-wins (the fix
would be the same `@Version` as on accounts). A PUT replaces the whole label list.

#### GET /api/operations (paged list)

**Who:** any logged-in user. An admin sees all operations, anyone else only those on their own accounts.

`GET /api/operations?page=0&size=20&sort=date,desc` -> 200 with a JSON array, plus the headers `X-Total-Count` and
`Link` (first, previous, next, last page) from `PaginationUtil`.

**Flow:** `OperationResource.getAllOperations(pageable, eagerload)` -> `OperationService.findAll(pageable, eagerload)` ->

- regular user: `OperationRepository.findAllWithEagerRelationshipsByOwnerLogin(login, pageable)`. The owner filter
  (`where bankAccount.user.login = :login`) is in the SQL **and** in the count query, so page numbers and totals are right.
- admin: `findAllWithEagerRelationships(pageable)`, or `findAll(pageable)` with `?eagerload=false`.

Then `OperationRepositoryWithBagRelationshipsImpl.fetchLabels(operations)` loads the labels of the whole page in **one**
extra query (`where operation in :operations`) and puts the rows back in page order.

**Interview angles:** _Why two queries?_ Fetch-joining a many-to-many collection together with `LIMIT/OFFSET` makes
Hibernate page in memory (it loads every row first), and fetching two such collections at once throws
`MultipleBagFetchException`. So query 1 loads one page of operations with their account, and query 2 loads the labels for
exactly those ids: 2 queries per page instead of 1 + N.

#### GET /api/operations/{id} and DELETE /api/operations/{id}

**Flow:** `OperationResource.getOperation()` -> `OperationService.findOne()` -> `findAccessibleOperation()` (200 or 404).
`OperationResource.deleteOperation()` -> `OperationService.delete()` -> `OperationRepository.deleteById()` (204, or 404
for a regular user when it is not theirs). Deleting an operation also deletes its rows in `rel_operation__label`,
because `Operation` is the owning side of the many-to-many.

### 5.4 Labels: /api/labels

Classes: `LabelResource` -> `LabelRepository` -> table `label` (no service, see section 3). The controller class is
`@Transactional`. DTO `LabelDTO` (`label` is `@NotNull` and `@Size(min = 3)`).

**Who:** any logged-in user, for every label. Labels are shared and have no owner.

| Endpoint                  | Flow                                                                                | Result                                         |
| ------------------------- | ----------------------------------------------------------------------------------- | ---------------------------------------------- |
| `POST /api/labels`        | `createLabel()` -> `LabelRepository.save()`                                         | 201; 400 `idexists` if the body has an id      |
| `PUT /api/labels/{id}`    | `updateLabel()` -> `existsById()` -> `save()`                                       | 200; 400 `idnull` / `idinvalid` / `idnotfound` |
| `PATCH /api/labels/{id}`  | `partialUpdateLabel()` -> `findById()` -> `LabelMapper.partialUpdate()` -> `save()` | 200; same 400s                                 |
| `GET /api/labels`         | `getAllLabels()` -> `findAll()`                                                     | 200, every label (not paged)                   |
| `GET /api/labels/{id}`    | `getLabel()` -> `findById()`                                                        | 200 or 404                                     |
| `DELETE /api/labels/{id}` | `deleteLabel()` -> `deleteById()`                                                   | 204                                            |

**Interview angles:** _Security gap:_ any user can rename or delete a label that other users' operations use. If labels
should be private, add a `user_id` column and the same ownership check as for accounts. _Duplicates:_ no unique
constraint on `label.label`, so "Food" can exist twice. _Delete:_ a label still attached to an operation is rejected by
the foreign key in `rel_operation__label`, and the API answers 409 Conflict (`ReferentialIntegrityIT`).

### 5.5 The logged-in user's own account: AccountResource

All endpoints go `AccountResource` -> `UserService` -> `UserRepository` -> table `jhi_user`. E-mails go through
`MailService`, whose methods are `@Async`: the HTTP request does not wait for the mail server, and a failed e-mail is
logged and does not fail the request.

| Endpoint                                  | Who       | Flow                                                                                                       | Notes                                                                                                                      |
| ----------------------------------------- | --------- | ---------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------- |
| `POST /api/register`                      | anyone    | `registerAccount()` -> `UserService.registerUser()` -> `MailService.sendActivationEmail()`                 | 201. Password must be 4 to 100 characters (else 400). Duplicate login or e-mail -> 400 (see below). Gets `ROLE_USER` only. |
| `GET /api/activate?key=...`               | anyone    | `activateAccount()` -> `UserService.activateRegistration()`                                                | Sets `activated = true` and clears the key (single use). Unknown key -> 500 (`AccountResourceException`).                  |
| `GET /api/account`                        | logged in | `getAccount()` -> `UserService.getUserWithAuthorities()`                                                   | Current user with roles; the SPA calls it right after login.                                                               |
| `POST /api/account`                       | logged in | `saveAccount()` -> `UserRepository.findOneByEmailIgnoreCase()` -> `UserService.updateUser(firstName, ...)` | Update own profile. E-mail used by someone else -> 400. Login and roles cannot be changed here.                            |
| `POST /api/account/change-password`       | logged in | `changePassword()` -> `UserService.changePassword()`                                                       | Checks the current password with `passwordEncoder.matches()`; wrong -> 400.                                                |
| `POST /api/account/reset-password/init`   | anyone    | `requestPasswordReset()` -> `UserService.requestPasswordReset()` -> `MailService.sendPasswordResetMail()`  | Always 200, also for an unknown e-mail, so nobody can find out which e-mails are registered (user enumeration protection). |
| `POST /api/account/reset-password/finish` | anyone    | `finishPasswordReset()` -> `UserService.completePasswordReset()`                                           | The key must be less than one day old and works only once.                                                                 |

**Interview angles (registration):**

- _Duplicates:_ `registerUser()` first looks up the login and the e-mail. Owned by an **activated** user ->
  `UsernameAlreadyUsedException` / `EmailAlreadyUsedException` -> 400. Owned only by a **never activated** user -> that
  old row is deleted (`removeNonActivatedUser()`, with a `flush()` so the DELETE reaches the database before the INSERT)
  and the name is reused.
- _Concurrency:_ two sign-ups with the same login at the same moment can both pass the Java check. The unique constraint
  `ux_user_login` makes the second INSERT fail, so two users never share a login. That second caller gets **409
  Conflict** (`ExceptionTranslator` maps `DataIntegrityViolationException` to 409), not a clean "login already used"
  message.
- _Housekeeping:_ `UserService.removeNotActivatedUsers()` runs every night at 01:00 (`@Scheduled`) and deletes
  registrations older than 3 days that were never activated.
- _Caching:_ every change calls `clearUserCaches()`, so the login cache never serves an old password hash.
- _Gap:_ changing the password does not invalidate tokens that were already issued (stateless JWT).

### 5.6 User administration: /api/admin/users (UserResource)

**Who:** `ROLE_ADMIN` only, enforced twice: by the URL rule `/api/admin/**` in `SecurityConfiguration` **and** by
`@PreAuthorize("hasAuthority(\"ROLE_ADMIN\")")` on each method. A regular user gets **403**.

| Endpoint                               | Flow                                                                                                     | Notes                                                                                    |
| -------------------------------------- | -------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------- |
| `POST /api/admin/users`                | `createUser()` -> login/e-mail checks -> `UserService.createUser()` -> `MailService.sendCreationEmail()` | 201. Activated at once, with a random password and a reset key to choose their own.      |
| `PUT /api/admin/users` (or `/{login}`) | `updateUser()` -> duplicate e-mail/login checks -> `UserService.updateUser(AdminUserDTO)`                | 200 or 404. Roles are replaced. Caches cleared before and after the change.              |
| `GET /api/admin/users`                 | `getAllUsers()` -> `UserService.getAllManagedUsers()`                                                    | Paged. Sorting only on whitelisted fields (`ALLOWED_ORDERED_PROPERTIES`), otherwise 400. |
| `GET /api/admin/users/{login}`         | `getUser()` -> `UserService.getUserWithAuthoritiesByLogin()`                                             | 200 or 404. `login` must match `Constants.LOGIN_REGEX`.                                  |
| `DELETE /api/admin/users/{login}`      | `deleteUser()` -> `UserService.deleteUser()`                                                             | 204. 409 if the user still owns bank accounts (FK `bank_account.user_id`).               |

**Other user endpoints:**

- `GET /api/users`: `PublicUserResource.getAllPublicUsers()` -> `UserService.getAllPublicUsers()`. Returns only `id`
  and `login` of activated users, to any logged-in user. The bank account form uses it to pick an owner.
- `/api/authorities`: `AuthorityResource` -> `AuthorityRepository`, admin only (`@PreAuthorize`). Create, list, get and
  delete roles. Creating a role that exists -> 400 `idexists`.

---

## 6. Cross-cutting concerns

### Security flow

1. `SecurityConfiguration.filterChain()` decides per URL. Public: static files, `/api/authenticate`, `/api/register`,
   `/api/activate`, password reset, `/management/health`, `/management/info`, `/management/prometheus`. Admin only:
   `/api/admin/**` and the other `/management/**` endpoints. Any valid token: the rest of `/api/**`.
2. `oauth2ResourceServer(jwt)` checks the bearer token with `SecurityJwtConfiguration.jwtDecoder()` (HS512, same secret
   as the encoder) and turns the `auth` claim into roles.
3. **401 vs 403.** `BearerTokenAuthenticationEntryPoint` answers **401** when there is no valid token ("we do not know
   who you are"). `BearerTokenAccessDeniedHandler` (URL rules) and `ExceptionTranslator` (an `AccessDeniedException` from
   `@PreAuthorize`) answer **403** when the token is valid but the role is not allowed ("we know you, but no").
   Object-level rules (someone else's account) answer **404**, see section 5.2. `AccessRulesIT` proves the 401 and 403
   cases; the ownership tests prove the 404 case.
4. CSRF protection is off because the API uses bearer tokens, not cookies; a browser never attaches the token to a
   cross-site request on its own.
5. Security headers (Content-Security-Policy, `X-Frame-Options: SAMEORIGIN`, referrer policy, permissions policy) are
   set in the same method.
6. Passwords are stored as BCrypt hashes (`SecurityConfiguration.passwordEncoder()`).

### Error handling

`ExceptionTranslator` (a `@ControllerAdvice`) converts every exception into RFC 7807 JSON:

| Exception                                                   | Status                                                           |
| ----------------------------------------------------------- | ---------------------------------------------------------------- |
| `MethodArgumentNotValidException` (`@Valid` failed)         | 400 with `fieldErrors`                                           |
| `BadRequestAlertException` (`idexists`, `idnotfound`, ...)  | 400 with `errorKey`, plus an alert header for the SPA            |
| `BadCredentialsException`                                   | 401                                                              |
| `AccessDeniedException`                                     | 403                                                              |
| `ConcurrencyFailureException` (for example optimistic lock) | 409                                                              |
| `DataIntegrityViolationException` (unique or foreign key)   | 409                                                              |
| anything else (database down, ...)                          | 500; in prod the detail is hidden ("Failure during data access") |

Services never throw web exceptions (ArchUnit forbids it). `BankAccountAccessException` carries an error key and the
controllers turn it into a `BadRequestAlertException`.

### Transactions

- `BankAccountService`, `OperationService` and `UserService` are `@Transactional` at class level; read methods use
  `@Transactional(readOnly = true)`.
- `LabelResource` and `AuthorityResource` are `@Transactional` at class level (they have no service).
- `spring.jpa.open-in-view: false`: the database session closes when the transactional method ends, so lazy data must
  be loaded inside the service. That is why services return DTOs, not entities.
- A runtime exception inside a transactional method rolls back everything that method wrote.

### Caching

- **Hibernate second-level cache (Ehcache)** for `BankAccount`, `Operation`, `Label`, `Authority` (`READ_WRITE`) and
  `User` (`NONSTRICT_READ_WRITE`), plus their collections. Writes made through Hibernate update or evict the cached
  entry. Settings: `jhipster.cache.ehcache.time-to-live-seconds` (3600) and `max-entries` (100 in dev, 1000 in prod).
- **Spring cache** `usersByLogin` / `usersByEmail` on the two login lookups in `UserRepository`, evicted by
  `UserService.clearUserCaches()`.
- The cache lives **inside one JVM**. With two app instances, A does not see B's change and can serve stale data until
  the time-to-live ends. For several instances use a distributed cache (Redis, Hazelcast) or switch the L2 cache off for
  data that changes often.

### Logging and audit

- `LoggingAspect` logs entry and exit of every repository, service and controller method, in the dev profile only.
- `CRLFLogConverter` strips line breaks from logged values (protection against log injection).
- `User` extends `AbstractAuditingEntity`: `created_by`, `created_date`, `last_modified_by`, `last_modified_date` are
  filled from the logged-in user (`SpringSecurityAuditorAware`). Bank accounts and operations have **no** audit columns.
- Health and metrics on `/management/**` (Spring Boot Actuator; Prometheus format on `/management/prometheus`).

### Rate limiting

Not implemented. Without it the login endpoint allows password guessing; a limiter (for example Bucket4j, or a gateway
rule) in front of `/api/authenticate` is the fix.

### Configuration

- `application.yml` (shared), `application-dev.yml` (H2, CORS, fake data), `application-prod.yml` (MySQL).
- Secrets come from environment variables, for example `JHIPSTER_SECURITY_AUTHENTICATION_JWT_BASE64_SECRET`,
  `SPRING_DATASOURCE_URL` and `SPRING_DATASOURCE_PASSWORD`. Never commit real values.

---

## 7. How to run and how to test

### Run

```bash
./mvnw                            # backend + built React app on http://localhost:8080, H2 database (dev profile)
./npmw install && ./npmw start    # optional: React dev server with live reload on http://localhost:9000
```

Dev logins are `admin/admin` and `user/user`. Change them before any real deployment. In the dev profile the API docs
are at http://localhost:8080/swagger-ui/index.html (log in as admin first).

With MySQL in Docker:

```bash
./mvnw -Pprod verify jib:dockerBuild -DskipTests
docker compose -f src/main/docker/app.yml up -d
```

### Test commands

| Command                                                       | What it runs                                                          |
| ------------------------------------------------------------- | --------------------------------------------------------------------- |
| `./mvnw -P-webapp verify`                                     | All backend unit and integration tests on H2, Checkstyle, Modernizer  |
| `./mvnw -Pprod -Dskip.installnodenpm -Dskip.npm verify`       | Same integration tests against MySQL in Testcontainers (needs Docker) |
| `./npmw run lint && ./npmw run prettier:check && ./npmw test` | ESLint, Prettier (it also checks Java and Markdown files) and Vitest  |
| `./npmw run e2e`                                              | Cypress end-to-end tests (needs a running app and a browser)          |

### Which test proves which claim

| Claim                                                                                                     | Test class                                                        |
| --------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------- |
| A user only lists, reads, updates and deletes their own bank accounts                                     | `BankAccountOwnershipIT`                                          |
| New accounts belong to the caller; a user cannot transfer ownership                                       | `BankAccountOwnershipIT`                                          |
| Operations are limited to the owner of their account; no booking on, or moving to, someone else's account | `OperationOwnershipIT`                                            |
| 401 without a token, 403 for the wrong role, public endpoints stay public                                 | `AccessRulesIT`                                                   |
| Deleting a row that is still referenced (account with operations, label in use) answers 409, not 500      | `ReferentialIntegrityIT`                                          |
| An update of a bank account based on an old version answers 409 and keeps the newer change                | `BankAccountOptimisticLockingIT`                                  |
| Saving an operation never changes the linked account's name, balance or version                           | `OperationKeepsBankAccountIT`                                     |
| CRUD, validation (`@NotNull`, `@Size`) and paging of the entities                                         | `BankAccountResourceIT`, `OperationResourceIT`, `LabelResourceIT` |
| Login returns a JWT; a wrong password gives 401                                                           | `AuthenticateControllerIT`                                        |
| Expired, wrongly signed and malformed tokens are rejected and counted                                     | `TokenAuthenticationIT`, `TokenAuthenticationSecurityMetersIT`    |
| Register, activate, change and reset password, duplicate login or e-mail                                  | `AccountResourceIT`, `UserServiceIT`                              |
| Admin user management                                                                                     | `UserResourceIT`                                                  |
| Layer rules (a service may not use the web layer, the domain may not use repositories, ...)               | `TechnicalStructureTest` (ArchUnit)                               |
| The Liquibase schema and all queries work on real MySQL, not only on H2                                   | CI job `Backend tests (mysql)`, which runs every `*IT` class      |

### Continuous integration

`.github/workflows/ci.yml` runs on every push and pull request:

- `Backend tests (h2)` and `Backend tests (mysql)`: `./mvnw verify` with the two setups above; test reports are
  uploaded as build artifacts.
- `Frontend lint, unit tests and production build`: `npm ci`, ESLint, Prettier check, Vitest and the production Webpack
  build.

No secrets are needed: the tests use the sample JWT key and throwaway databases. Cypress does not run in CI.

---

## 8. Not implemented / known limits

Say these openly in an interview; each one has a known fix.

| Topic                | What the code does today                                                                                  | Fix                                                                              |
| -------------------- | --------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------- |
| Balance              | Booking an operation does not change `bank_account.balance`; the balance is edited directly via PUT/PATCH | Update it in `OperationService.create()` with an atomic SQL update or a row lock |
| Concurrent updates   | Bank accounts have `@Version` (stale update -> 409). Operations and labels do not: last-write-wins        | Add `@Version` to `Operation` and `Label` the same way                           |
| Duplicate POSTs      | No idempotency key; a retried POST creates a second account or operation                                  | `Idempotency-Key` header saved in a table with a unique constraint               |
| Delete with children | Deleting an account that has operations, a label in use or a user with accounts is refused with 409       | Return a message that says what still uses the row, or soft-delete               |
| Labels               | Shared by all users; any user can rename or delete any label; duplicates allowed                          | Owner column or admin-only writes; unique constraint on the text                 |
| Tokens               | No refresh token, no revocation; a password change does not log out other sessions                        | Short-lived access token plus refresh token with rotation, or a deny-list        |
| Rate limiting        | None, also not on `/api/authenticate`                                                                     | Bucket4j filter or a gateway rule                                                |
| Business validation  | Any amount is accepted (0, huge, negative); no "enough money" check                                       | Checks in `OperationService`                                                     |
| Audit                | Only `jhi_user` has created/modified columns; no audit trail for money movements                          | Audit columns, or an append-only ledger table                                    |
| Paging               | `GET /api/bank-accounts` and `GET /api/labels` return every row                                           | Take a `Pageable` like `GET /api/operations`                                     |
| Cache in a cluster   | Ehcache is local to one JVM                                                                               | Distributed cache, or no L2 cache for data that changes often                    |
| Deployment           | No cloud infrastructure code; CI does not deploy                                                          | Jib image to a registry, managed MySQL, JWT secret from a secrets manager        |

---

_Originally generated with [JHipster 9.1.0](https://www.jhipster.tech/documentation-archive/v9.1.0). Other JHipster
tooling still in the repo: Docker Compose files in `src/main/docker` (MySQL, monitoring, Sonar), Gatling simulations in
`src/test/java/gatling/simulations` and Cypress tests in `src/test/javascript/cypress`._

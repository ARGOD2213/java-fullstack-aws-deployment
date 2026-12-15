# Interview notes

Short answers in plain words, each tied to a class in the repo. The long version of every answer, with the full request
flow per endpoint, is in the [README](../README.md) (section numbers in brackets).

## The project

**Q: What is this project, in two sentences?**
A Spring Boot 4 (Java 21) + React 19 banking back office shipped as one jar. Users own bank accounts, book operations on
them and tag operations with labels; admins manage everything. [1]

**Q: What architecture does it use?**
A layered monolith: Security filters -> REST controller -> service -> Spring Data repository -> Hibernate -> H2/MySQL.
Controllers only handle HTTP, services hold the rules and the transactions. `TechnicalStructureTest` (ArchUnit) fails
the build if a layer uses one it should not. [2, 3]

**Q: Why do bank accounts and operations have a service class but labels do not?**
Accounts and operations have rules (ownership, "may you book on this account"). Labels have no rules, so a service
would only forward calls; `LabelResource` uses `LabelRepository` directly and is `@Transactional` itself. [3]

**Q: Walk me through one request.**
`POST /api/operations`: the security filter checks the JWT (401 if bad) -> `OperationResource.createOperation()`
rejects a body with an id (400) -> `OperationService.create()` opens a transaction, calls
`checkCurrentUserCanUseBankAccount()` which uses `BankAccountService.findAccessibleAccount()` (400 if the account is not
the caller's) -> `OperationRepository.save()` inserts into `operation` and `rel_operation__label` -> commit -> 201 with a
`Location` header. [2, 5.3]

## Security

**Q: How does login work?**
`POST /api/authenticate` -> `AuthenticateController.authorize()` -> `DomainUserDetailsService` loads the user ->
BCrypt password check -> `createToken()` signs a JWT with HS512 (`sub` = login, `auth` = roles, 24 h or 30 days with
remember-me). [5.1]

**Q: Where is the session?**
There is none. Every request sends `Authorization: Bearer <token>` and the resource-server filter checks signature and
expiry with `SecurityJwtConfiguration.jwtDecoder()`. Any instance can check any token, so scaling out needs no shared
session store.

**Q: 401 or 403?**
401 = we do not know who you are (no token, bad signature, expired). 403 = valid token, but your role may not call this
(for example a `ROLE_USER` calling `/api/admin/users`). `AccessRulesIT` tests both. [6]

**Q: Then why does someone else's bank account give 404, not 403?**
A 403 would confirm the id exists. Answering "not found" for both "missing" and "not yours" stops id probing.
`BankAccountService.findAccessibleAccount()` returns empty in both cases. [5.2]

**Q: What is IDOR and how did you fix it here?**
Insecure direct object reference (OWASP API #1, "BOLA"): before the fix any logged-in user could read or change any
account by changing the id in the URL. Now every account endpoint goes through
`BankAccountService.findAccessibleAccount()` (admin or owner only), new accounts are always owned by the caller, and a
regular user cannot change the owner. Operations use the owner of their account, and
`OperationService.checkCurrentUserCanUseBankAccount()` stops booking on, or moving an operation to, someone else's
account. Proved by `BankAccountOwnershipIT` and `OperationOwnershipIT`. [5.2, 5.3]

**Q: Why is CSRF disabled?**
The token travels in a header, not a cookie, so a browser never adds it to a forged cross-site request.

**Q: Weak spots in the security?**
No refresh tokens or revocation (a stolen token works until it expires, a password change does not log other sessions
out), no rate limit on login, labels can be changed by any user. [8]

## Database, duplicates and concurrency

**Q: Which constraints protect the data?**
Unique `ux_user_login` and `ux_user_email` on `jhi_user` (no duplicate users); composite primary keys on
`jhi_user_authority` and `rel_operation__label` (no role or label twice); foreign keys from `bank_account.user_id` and
`operation.bank_account_id` (no orphan rows); `decimal(21,2)` for money. [4]

**Q: What happens if the same POST arrives twice?**
For users: the second registration with the same login gets 400 from the Java check, and if both arrive at the same
instant the unique constraint rejects the second insert (that caller gets 409 Conflict). For accounts and
operations: two rows are created, because there is no idempotency key. The fix is an `Idempotency-Key` header stored
with a unique constraint. [5.2, 5.3, 5.5]

**Q: Two requests update the same bank account at the same time. What happens?**
`BankAccount` has a `@Version` column (optimistic locking). Each response carries the version; the client sends it back
on PUT/PATCH. If it is old, `BankAccountService.checkVersionIsCurrent()` refuses the update, and if two requests pass
that check at the same instant, Hibernate's `where version = ?` catches the second one. Both cases end as a
`ConcurrencyFailureException`, which `ExceptionTranslator` maps to 409 Conflict; the newer change is kept and the client
reloads. `BankAccountOptimisticLockingIT` proves it. Operations and labels have no `@Version` yet (last write wins). [5.2,
8]

**Q: Two operations are booked on one account at the same moment. Is the balance safe?**
In this code booking an operation does not touch the balance at all (it is a separate field), so the two inserts do not
clash. If booking updated the balance, use one of: an atomic `update ... set balance = balance + :amount`, a pessimistic
lock (`select ... for update`), or the existing `@Version` plus a retry. With `@Version` already on the account, a
plain "read, add, save" would not lose an update silently, but the slower request would get 409 and need a retry, so
for a busy account the atomic update is better. [5.3, 8]

**Q: Can an operation request change the account it points to?**
No. `OperationService.linkStoredBankAccount()` links the operation to the stored account row by id
(`getReferenceById()`); the account name, balance or version inside the request are ignored. `OperationKeepsBankAccountIT`
proves it. [5.3]

**Q: Optimistic or pessimistic locking, which would you pick?**
Optimistic (`@Version`) when conflicts are rare, like profile edits: no lock is held, the loser retries. Pessimistic
(`select ... for update`) or an atomic SQL update for hot rows like a balance hit by many payments, where retries would
pile up.

**Q: Where are the transaction boundaries?**
On the services (`@Transactional` at class level, `readOnly = true` on reads), and on `LabelResource` /
`AuthorityResource`. `open-in-view` is off, so lazy data is loaded inside the service and DTOs leave it. A runtime
exception rolls back everything the method wrote. [6]

**Q: How do you avoid N+1 queries?**
Fetch joins: `findAllWithEagerRelationships()` loads accounts with their owner in one query. For operations, the page is
loaded with its bank account, then `OperationRepositoryWithBagRelationshipsImpl.fetchLabels()` loads the labels of the
whole page in one more query (fetch-joining a many-to-many with paging would page in memory). [5.2, 5.3]

**Q: What happens when you delete an account that has operations?**
The foreign key rejects it when the transaction commits, Spring raises a `DataIntegrityViolationException`,
`ExceptionTranslator` answers 409 Conflict and nothing is deleted. `ReferentialIntegrityIT` proves it. [5.2]

## Caching

**Q: What is cached?**
Hibernate second-level cache in Ehcache for the entities (`@Cache` on `BankAccount`, `Operation`, `Label`, `User`,
`Authority`), and Spring caches `usersByLogin` / `usersByEmail` on the login lookups. [6]

**Q: How do you keep the cache correct?**
Writes through Hibernate update the L2 cache. For the login caches, `UserService.clearUserCaches()` is called after
every user change, so a new password or activation is seen at the next login.

**Q: What if you run two instances?**
Ehcache is per JVM, so instance A can serve stale data that B changed until the time-to-live (1 hour) ends. Use Redis or
Hazelcast, or turn the L2 cache off for data that changes often.

## Failure handling

**Q: What does the client see when something fails?**
RFC 7807 JSON from `ExceptionTranslator`: 400 for validation and business errors (with `errorKey`), 401, 403, 409 for
concurrency failures and database constraint violations, 500 for everything else (for example database down). In prod the 500 detail is hidden.
[6]

**Q: What if the mail server is down during registration?**
`MailService` methods are `@Async`: the user is saved, the request returns 201, and the failed e-mail is only logged.
The user cannot activate yet, but can simply register again: `registerUser()` replaces a never-activated
registration with the same login or e-mail.

**Q: What if the database is down?**
Repositories throw a `DataAccessException`, the request answers 500, and `/management/health` reports the database as
down. There is no retry or circuit breaker.

## Testing and CI

**Q: How is it tested?**
`*IT` classes boot the full Spring context and call the API with MockMvc (`@WithMockUser` for roles).
`BankAccountOwnershipIT` and `OperationOwnershipIT` prove the ownership rules, `AccessRulesIT` proves 401 vs 403,
`TokenAuthenticationIT` covers expired and forged tokens, ArchUnit guards the layers. [7]

**Q: Why run the tests on MySQL too?**
H2 is not MySQL. CI runs every integration test twice: on H2 and on real MySQL started by Testcontainers (`-Pprod`), so
Liquibase changelogs and queries are checked on the production database engine.

## What next

**Q: What would you do next?**

- `@Version` on `Operation` and `Label` too (accounts already have it).
- Update the balance atomically when an operation is booked.
- Idempotency keys on POST requests.
- Clear messages for constraint conflicts (say which rows still use the one being deleted).
- Refresh tokens and a rate limit on login.
- Deployment: Jib image to a registry, managed MySQL, JWT secret from a secrets manager, deploy job gated on CI. [8]

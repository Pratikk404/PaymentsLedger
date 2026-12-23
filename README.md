<div align="center">

# 💳 PaymentsLedger

**A double-entry payments ledger API that stays correct under concurrency and badly behaved retries, including retries from an LLM agent.**

![Java](https://img.shields.io/badge/Java-21-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.5.9-6DB33F?style=for-the-badge&logo=springboot&logoColor=white)
![Spring JDBC](https://img.shields.io/badge/Spring_JDBC-6DB33F?style=for-the-badge&logo=spring&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-4169E1?style=for-the-badge&logo=postgresql&logoColor=white)
![Flyway](https://img.shields.io/badge/Flyway-Migrations-CB3837?style=for-the-badge&logo=flyway&logoColor=white)
![JUnit 5](https://img.shields.io/badge/JUnit_5-Tests-25A162?style=for-the-badge&logo=junit5&logoColor=white)
![Testcontainers](https://img.shields.io/badge/Testcontainers-PostgreSQL-2496ED?style=for-the-badge&logo=docker&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-Compose-2496ED?style=for-the-badge&logo=docker&logoColor=white)
![Maven](https://img.shields.io/badge/Maven-Build-C71A36?style=for-the-badge&logo=apachemaven&logoColor=white)
![REST API](https://img.shields.io/badge/REST_API-JSON-009688?style=for-the-badge&logoColor=white)
![Idempotency](https://img.shields.io/badge/Idempotency-Keys-8B5CF6?style=for-the-badge&logoColor=white)
![Ledger](https://img.shields.io/badge/Double--Entry-Ledger-6DB33F?style=for-the-badge&logoColor=white)
[![CI](https://github.com/Pratikk404/PaymentsLedger/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/Pratikk404/PaymentsLedger/actions/workflows/ci.yml)
![Tests](https://img.shields.io/badge/tests-37_passing-2EA043?style=for-the-badge&logo=githubactions&logoColor=white)

</div>

---

The project tests a specific failure that normal idempotency examples miss: an AI agent may retry with the same key, change the amount under the same key, create a new key for the same payment intent, send parallel duplicates, or lose the response after the payment already committed.

---

## 🏗️ Tech Stack

- Java 21 (built with `--release 21`)
- Spring Boot 3.5.9, Spring Web MVC, Spring JDBC
- PostgreSQL
- Flyway
- JUnit 5, AssertJ, Mockito
- Testcontainers (PostgreSQL container) with an embedded PostgreSQL fallback for machines without Docker
- Dockerfile and Docker Compose

---

## 🧭 Architecture

```mermaid
flowchart LR
    subgraph Client["Client / Agent"]
        REQ["HTTP request<br/>Idempotency-Key"]
        FAKE["Deterministic fake agent<br/>retry scenarios"]
    end

    subgraph App["Spring Boot API"]
        CTRL["Controllers<br/>accounts · transfers · intents"]
        IDEM["IdempotencyExecutor<br/>advisory lock · fingerprint · replay"]
        SVC["Services<br/>Account · Transfer · PaymentIntent"]
        WRITER["TransferWriter<br/>sorted row locks · balance checks<br/>direct-transfer guard"]
    end

    PG[("PostgreSQL 16<br/>accounts · transfers · entries<br/>payment_intents · idempotency_keys")]
    DBCHECK["Database guards<br/>deferred balance triggers<br/>append-only entries · immutable transfers<br/>one line per direction<br/>unique payment_intent_id<br/>unique source + external_reference"]

    REQ --> CTRL --> IDEM --> SVC --> WRITER --> PG
    PG --- DBCHECK
    FAKE --> REQ
```

---

## 🚀 Run

### Docker Compose

```bash
docker compose up --build
```

The API listens on `http://localhost:8080` and PostgreSQL listens on `5432`.
Flyway runs on start.

### Local

Start PostgreSQL, create a database and user, then run:

```bash
export DB_URL=jdbc:postgresql://localhost:5432/payments_ledger
export DB_USER=payments
export DB_PASSWORD=payments
./mvnw spring-boot:run
```

---

## 🧪 Test

```bash
./mvnw test
```

The test database is chosen at runtime:

1. Testcontainers PostgreSQL (`postgres:16-alpine`) when Docker is available.
2. Embedded PostgreSQL when Docker is not available.

The tests run the full HTTP stack against a real PostgreSQL server. Triggers,
constraints, advisory locks, and transactions are not mocked.

### Results on 23 December 2026

Command run: `./mvnw test` (JDK 25, compiling with release 21).

| Test class | Tests | Result |
|---|---:|---|
| `AgentFailureHarnessTest` | 5 | passed |
| `IdempotencyApiTest` | 6 | passed |
| `KeyAndEntriesCommitAtomicallyTest` | 1 | passed |
| `LedgerFlowTest` | 10 | passed |
| `SchemaInvariantTest` | 6 | passed |
| `SmokeTest` | 1 | passed |
| `ValidationApiTest` | 8 | passed |
| **Total** | **37** | **37 passed, 0 failed** |

On that machine Docker was not installed, so the run used the embedded PostgreSQL fallback. GitHub Actions CI runs the same suite on Ubuntu with JDK 21 and Testcontainers; see the CI badge above for the latest run on `main`. The Docker image and Compose file were not built or started on that machine.

`./mvnw -DskipTests package` also built `target/payments-ledger-0.0.1-SNAPSHOT.jar`.

---

## 📡 API

All write endpoints require `Idempotency-Key`. Error responses use
`application/problem+json`.

Direct transfers (`POST /api/transfers`) accept a source account only when
`allowOverdraft` is `true`. Every other account moves money through a payment
intent: create, approve, then execute.

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/accounts` | Create an account |
| `GET` | `/api/accounts/{id}` | Account details and balance |
| `GET` | `/api/accounts/{id}/balance` | Balance only |
| `GET` | `/api/accounts/{id}/entries?after={entryId}&limit={n}` | Append-only entry history, oldest first |
| `POST` | `/api/transfers` | Create a balanced transfer |
| `GET` | `/api/transfers/{id}` | Transfer with entries |
| `POST` | `/api/transfers/{id}/reverse` | Reversing transfer |
| `POST` | `/api/payment-intents` | Create a `PENDING` intent |
| `GET` | `/api/payment-intents/{id}` | Intent status |
| `POST` | `/api/payment-intents/{id}/approve` | Move `PENDING` to `APPROVED` |
| `POST` | `/api/payment-intents/{id}/execute` | Execute an approved intent and create its transfer |

### Example flow

```bash
# Funding account. It may go negative. In a real system this is admin-only.
curl -sS -X POST http://localhost:8080/api/accounts \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: "acc-funding"' \
  -d '{"name":"Funding","currency":"USD","allowOverdraft":true}'

curl -sS -X POST http://localhost:8080/api/accounts \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: "acc-alice"' \
  -d '{"name":"Alice","currency":"USD"}'

# Transfer 10000 minor units (USD 100.00) from account 1 to account 2.
curl -sS -X POST http://localhost:8080/api/transfers \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: "tx-1"' \
  -d '{"sourceAccountId":1,"destinationAccountId":2,"amountMinor":10000,"currency":"USD"}'

# Create, approve, then execute a payment intent.
curl -sS -X POST http://localhost:8080/api/payment-intents \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: "pi-1"' \
  -d '{"sourceAccountId":2,"destinationAccountId":1,"amountMinor":2500,"currency":"USD","externalReference":"invoice-1"}'

curl -sS -X POST http://localhost:8080/api/payment-intents/1/approve \
  -H 'Idempotency-Key: "pi-1-approve"'

curl -sS -X POST http://localhost:8080/api/payment-intents/1/execute \
  -H 'Idempotency-Key: "pi-1-execute"'
```

---

## 🛡️ Invariants and Enforcement

| # | Invariant | Enforced by | Automated tests |
|---|---|---|---|
| 1 | Every transfer's debits equal its credits, with one `DEBIT` and one `CREDIT` line per transfer | Database deferred constraint triggers on `transfers` and `entries` at commit; `UNIQUE(transfer_id, direction)` in V3 | `SchemaInvariantTest.unbalancedTransferIsRejectedByDatabaseAtCommit`, `transferWithNoEntriesIsRejectedByDatabaseAtCommit`, `extraEntriesOnCommittedTransferAreRejected` |
| 2 | Money is integer minor units, never floating point | `BIGINT` columns, `CHECK` limits, strict JSON parsing that rejects fractional numbers | `SchemaInvariantTest.moneyColumnsAreIntegerMinorUnitsOnly`, `ValidationApiTest.fractionalAmountIsRejected` |
| 3 | Entries are append-only; corrections are reversing entries | Database triggers reject `UPDATE`, `DELETE`, `TRUNCATE` on `entries`; reversal creates opposite entries; unique `reverses_transfer_id` | `SchemaInvariantTest.entriesAreAppendOnlyInDatabase`, `LedgerFlowTest.reversalRestoresBalancesAndCannotRunTwice` |
| 4 | An account that disallows overdraft never goes below zero | Transaction logic: account rows locked in sorted ID order, balance checked before insert | `LedgerFlowTest.overdraftIsPreventedUnderConcurrentTransfers`, `reversalRespectsOverdraftRule` |
| 5 | Same key and payload moves money once and returns the original response | Primary key on `idempotency_keys`, stored response, one transaction | `IdempotencyApiTest.sameKeyAndPayloadReplaysOriginalResponseAndMovesMoneyOnce`, `AgentFailureHarnessTest.identicalRetryMovesMoneyOnceAndReplaysResponse`, `lostResponseAfterCommitReplaysOriginalResult` |
| 6 | Same key with a different payload is rejected | Stored SHA-256 fingerprint; mismatch gives `422` | `IdempotencyApiTest.sameKeyWithDifferentPayloadIsRejectedWith422`, `sameKeyOnDifferentOperationIsRejectedWith422`, `AgentFailureHarnessTest.sameKeyWithChangedAmountIsRejected` |
| 7 | One approved payment intent executes at most once, even with a new key | `UNIQUE(payment_intent_id)` plus row lock and conditional `APPROVED -> EXECUTED` update | `LedgerFlowTest.paymentIntentIsExecutedAtMostOnceEvenWithNewKey`, `concurrentIntentExecutionWithDifferentKeysRunsOnce`, `AgentFailureHarnessTest.newKeyForSameIntentIsRejected` |
| 8 | Key record and ledger entries commit in one database transaction | Single `@Transactional` boundary per write operation; no early commit | `KeyAndEntriesCommitAtomicallyTest.failureAfterEntriesRollsBackKeyAndLedgerWrites`, `IdempotencyApiTest.failedRequestDoesNotStoreKeySoSamePayloadCanRunAfterFunding`, `LedgerFlowTest.failedIntentExecutionRollsBackStatusAndKeySoRetryCanSucceed` |
| 9 | Direct transfers cannot bypass the approval flow | `executeDirect` rejects any source account with `allowOverdraft = false`; those accounts use payment intents | `LedgerFlowTest.directTransferFromNonOverdraftAccountIsRejected` |
| 10 | Transfers cannot be changed or removed | Database triggers on `transfers` reject `UPDATE`, `DELETE`, `TRUNCATE` (V4) | `SchemaInvariantTest.transfersAreImmutableInDatabase` |
| 11 | A transfer is reversed at most once, and a reversal cannot be reversed | Transaction check on `reverses_transfer_id`; `UNIQUE(reverses_transfer_id)` | `LedgerFlowTest.reversalRestoresBalancesAndCannotRunTwice`, `reversalOfReversalIsRejectedWith409` |
| 12 | One source account cannot create two payment intents with the same `externalReference` | `UNIQUE(source_account_id, external_reference)` in V5; a repeat returns `409 Conflict` | `LedgerFlowTest.duplicateExternalReferenceOnSameSourceReturns409` |

---

## 🔁 Idempotency

Status codes follow `draft-ietf-httpapi-idempotency-key-header-09`:

- Missing `Idempotency-Key`: `400 Bad Request`
- Same key, different payload or path: `422 Unprocessable Content`
- Same key, original request still running: `409 Conflict`
- Same key, completed request: replays the stored status and body

See [docs/idempotency.md](docs/idempotency.md) for the full behaviour and fingerprint rules.

### Design choice: one transaction and an advisory lock

The key row and ledger entries must commit together (invariant 8). Committing an
`IN_PROGRESS` key row first would allow `409` without a lock, but it breaks
invariant 8 and leaves stuck keys after a crash. Instead, each request takes a
PostgreSQL transaction-level advisory lock on the key hash. A concurrent retry
fails fast with `409`; after commit, a retry replays the stored response.

Trade-offs:

- The advisory lock is PostgreSQL-specific.
- A 64-bit hash collision can cause a false `409`; it cannot cause a double debit.
- A concurrent retry with a different payload gets `409` while the original runs.
  After commit, the same mismatch gets `422`.

---

## ⚙️ Concurrency Choice: Row Locks vs SERIALIZABLE

Before transfer code, I compared two options.

**Option A: `SELECT ... FOR UPDATE` with consistent lock ordering (chosen).**

- Lock the intent row (if any), then the original transfer row (for reversals), then account rows in sorted ID order.
- Compute the account balance from entries while holding the lock.
- Check the overdraft rule in application code.
- Trade-off: every write path must follow the same lock order. Busy accounts serialize. A deadlock test and a concurrent overdraft test cover this.

**Option B: `SERIALIZABLE` isolation with retries.**

- Let PostgreSQL detect conflicts and retry the whole transaction on serialization failure.
- Less manual lock code.
- Trade-off: every transaction needs a retry loop. A retry must use the same idempotency key and must not fail with a duplicate key error. High contention can cause repeated aborts. Debugging is harder.

I recommend Option A because it makes the overdraft rule explicit and avoids retry loops. Invariants 1, 3, 5, 6, and 7 also have database constraints or triggers as a second line of defense. Option B is a valid alternative and can be evaluated next.

---

## 🧭 Key Design Decisions and Trade-offs

- **Minor units:** `BIGINT`, positive amounts only, capped at `2^53 - 1` to stay safe in JavaScript JSON clients.
- **Currency:** one currency per transfer. Cross-currency transfers are rejected, not converted.
- **Funds:** accounts start at zero; a seeded-style funding account with `allowOverdraft = true` can debit to fund accounts. Every funding action is a balanced transfer. Direct transfers are limited to source accounts with `allowOverdraft = true` (funding or admin). Every other move uses an approved payment intent.
- **Balance:** computed from append-only entries. No stored balance can drift. Trade-off: slower reads at large entry counts.
- **Failed requests:** only `2xx` responses are stored. A failed request rolls back its key row and can run again later. A failed response is not replayed.
- **Retention:** idempotency keys are kept without automatic deletion in v1.
- **Reversals:** create a new transfer with opposite entries and a unique link to the original. Reversal follows the overdraft rule of the account that must pay back. A reversal is itself a transfer and cannot be reversed; that request returns `409 Conflict`.
- **Duplicate intents:** `externalReference` is optional. A repeat on the same source account returns `409 Conflict`, even with a new idempotency key. `null` references do not conflict. The same reference on a different source account is allowed.

---

## 📂 Project Structure

```text
PaymentsLedger/
├── .github/workflows/ci.yml
├── docs/idempotency.md
├── src/main/java/com/paymentsledger/
│   ├── api/              (controllers, DTOs, problem+json handler)
│   ├── exception/        (API errors and idempotency docs link)
│   ├── repository/       (JDBC queries and row mappers)
│   └── service/          (idempotency, accounts, transfers, intents)
├── src/main/resources/
│   ├── application.yml
│   └── db/migration/     (V1 schema; V2-V5 triggers and constraints)
├── src/test/java/com/paymentsledger/
│   ├── harness/          (FakeAgentClient)
│   ├── support/          (Testcontainers / embedded Postgres, HTTP client)
│   └── ...               (invariant, idempotency, flow, atomicity tests)
├── Dockerfile
├── compose.yaml
└── pom.xml
```

---

## ⚠️ Limits

- No authentication or authorization. `allowOverdraft` is open on account creation; in production it should be admin-only.
- Direct transfers are only allowed from accounts with `allowOverdraft = true`. Normal accounts must use the payment intent flow.
- `externalReference` is optional and unique only within one source account.
- No real money, UI, microservices, or message queues.
- No FX or multi-currency conversions.
- No idempotency key expiry or cleanup job.
- No cached balances or performance claims.
- The deterministic fake agent covers the five failure cases. A real LLM agent run is not included because it needs an external model and API key and is nondeterministic.
- Docker and Compose files are provided. They were not built or started on the machine used for this run because Docker was not installed.

---

*Built by [Pratik Kalambe](https://github.com/Pratikk404) — a double-entry payments ledger API that stays correct under concurrency and badly behaved retries.*

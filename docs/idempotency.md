# Idempotency behaviour

This project follows `draft-ietf-httpapi-idempotency-key-header-09`.
The draft is an Internet-Draft, not a final RFC. It expires on 25 May 2027.

## Required header

Every `POST` endpoint requires `Idempotency-Key`.

The draft defines the value as a Structured Field String. Quoted values like
`"8e03978e-40d5-43e8-bc93-6894a57f9324"` are the standard form. This project also
accepts the bare form without quotes because most clients send that form.

Keys must be 1 to 255 characters. Use a UUID or another random identifier.

## Status codes

| Case | Status | Body |
|---|---|---|
| Header missing on an operation that requires it | `400 Bad Request` | `application/problem+json` with a `type` link to this document |
| Key reused with a different operation, path, or request body | `422 Unprocessable Content` | `application/problem+json` with a `type` link to this document |
| Same key and same request, original still running | `409 Conflict` | `application/problem+json` with a `type` link to this document |
| Same key and same request, original already committed | Stored status (`200` or `201`) | Stored response body |

The fingerprint covers the operation, the concrete path (including IDs in the
path for approve, execute, and reverse), and the canonical JSON body. Canonical
means sorted object keys and fixed formatting. Unknown JSON fields are rejected
before fingerprinting.

## One transaction

The idempotency row and the ledger writes commit in one database transaction.
A failure rolls back both. A successful response is stored with the key, so a
retry after a lost response gets the same status and body.

Only committed `2xx` responses are stored. A business failure such as
insufficient funds moves no money, rolls back the key row, and can be retried
after the account is funded. The response of a failed attempt is not replayed.

## In-flight detection

A concurrent duplicate is detected with a PostgreSQL transaction-level advisory
lock on the key hash. The lock is released when the transaction ends.

- The first request takes the lock and runs the ledger work and key insert in one
  transaction.
- A second request with the same key fails to take the lock and gets `409`.
- If the first request rolls back or the process crashes, the lock is released.
- After commit, a retry takes the lock, reads the stored row, and replays it.

The lock hash is 64-bit. A hash collision can cause a false `409`; it cannot
move money. The client can retry.

## Validated payment intents

Approving an intent moves it from `PENDING` to `APPROVED`. Executing it moves it
from `APPROVED` to `EXECUTED` in the same transaction as the transfer and its
entries.

`transfers.payment_intent_id` has a `UNIQUE` constraint. A new idempotency key
cannot execute the same approved intent twice. The second request gets `409
Conflict`. If execution fails, the intent status, key row, and ledger writes all
roll back, so the intent can be executed later.

An intent may include an optional `externalReference`. `payment_intents` has a
`UNIQUE (source_account_id, external_reference)` constraint, so a repeat for the
same source account returns `409 Conflict` even with a new idempotency key.
`NULL` references do not conflict. A failed create rolls back its key row.

## Retention

Keys are kept without automatic deletion in this version. You can add a retention
policy later. A short retention period weakens replay protection for old retries.

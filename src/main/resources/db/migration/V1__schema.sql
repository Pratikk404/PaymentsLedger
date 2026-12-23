CREATE TABLE accounts (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name            TEXT NOT NULL,
    currency        CHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    allow_overdraft BOOLEAN NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (id, currency)
);

CREATE TABLE payment_intents (
    id                     BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    source_account_id      BIGINT NOT NULL,
    destination_account_id BIGINT NOT NULL,
    currency               CHAR(3) NOT NULL,
    amount_minor           BIGINT NOT NULL
                           CHECK (amount_minor > 0 AND amount_minor <= 9007199254740991),
    status                 TEXT NOT NULL
                           CHECK (status IN ('PENDING', 'APPROVED', 'EXECUTED', 'CANCELLED')),
    created_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
    approved_at            TIMESTAMPTZ,
    executed_at            TIMESTAMPTZ,
    CHECK (source_account_id <> destination_account_id),
    UNIQUE (id, currency),
    FOREIGN KEY (source_account_id, currency) REFERENCES accounts (id, currency),
    FOREIGN KEY (destination_account_id, currency) REFERENCES accounts (id, currency)
);

CREATE TABLE transfers (
    id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    payment_intent_id    BIGINT UNIQUE REFERENCES payment_intents (id),
    reverses_transfer_id BIGINT UNIQUE REFERENCES transfers (id),
    currency             CHAR(3) NOT NULL,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (id, currency),
    CHECK (reverses_transfer_id IS NULL OR reverses_transfer_id <> id)
);

CREATE TABLE entries (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    transfer_id  BIGINT NOT NULL,
    account_id   BIGINT NOT NULL,
    currency     CHAR(3) NOT NULL,
    direction    TEXT NOT NULL CHECK (direction IN ('DEBIT', 'CREDIT')),
    amount_minor BIGINT NOT NULL
                 CHECK (amount_minor > 0 AND amount_minor <= 9007199254740991),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    FOREIGN KEY (transfer_id, currency) REFERENCES transfers (id, currency),
    FOREIGN KEY (account_id, currency) REFERENCES accounts (id, currency)
);

CREATE INDEX entries_account_history_idx ON entries (account_id, id);
CREATE INDEX entries_transfer_idx ON entries (transfer_id);

CREATE TABLE idempotency_keys (
    idempotency_key     TEXT PRIMARY KEY
                        CHECK (length(idempotency_key) BETWEEN 1 AND 255),
    operation           TEXT NOT NULL,
    request_fingerprint BYTEA NOT NULL
                        CHECK (octet_length(request_fingerprint) = 32),
    response_status     INT NOT NULL CHECK (response_status BETWEEN 200 AND 299),
    response_body       JSONB NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);

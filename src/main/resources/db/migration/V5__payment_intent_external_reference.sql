-- Optional caller reference for a payment intent. One source account cannot
-- create two intents with the same reference. NULL values do not conflict.

ALTER TABLE payment_intents
    ADD COLUMN external_reference TEXT
        CHECK (external_reference IS NULL OR length(btrim(external_reference)) BETWEEN 1 AND 255);

ALTER TABLE payment_intents
    ADD CONSTRAINT payment_intents_source_external_reference
        UNIQUE (source_account_id, external_reference);

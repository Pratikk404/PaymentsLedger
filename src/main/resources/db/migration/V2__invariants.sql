-- Invariant 1: every transfer's debits equal its credits.
-- Deferred constraint triggers run at COMMIT, so debit and credit rows may be
-- inserted in any order inside one transaction.

CREATE OR REPLACE FUNCTION check_transfer_balanced()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    debit_total  NUMERIC;
    credit_total NUMERIC;
    line_count   BIGINT;
BEGIN
    SELECT COALESCE(SUM(CASE WHEN direction = 'DEBIT' THEN amount_minor ELSE 0 END), 0),
           COALESCE(SUM(CASE WHEN direction = 'CREDIT' THEN amount_minor ELSE 0 END), 0),
           COUNT(*)
      INTO debit_total, credit_total, line_count
      FROM entries
     WHERE transfer_id = NEW.id;

    IF line_count < 2 THEN
        RAISE EXCEPTION 'transfer % must have at least two entries', NEW.id
            USING ERRCODE = '23514';
    END IF;

    IF debit_total <> credit_total THEN
        RAISE EXCEPTION 'transfer % is unbalanced: debits % credits %',
            NEW.id, debit_total, credit_total
            USING ERRCODE = '23514';
    END IF;

    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER transfers_balanced
    AFTER INSERT ON transfers
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW
    EXECUTE FUNCTION check_transfer_balanced();

CREATE OR REPLACE FUNCTION check_entry_transfer_balanced()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    debit_total  NUMERIC;
    credit_total NUMERIC;
    line_count   BIGINT;
BEGIN
    SELECT COALESCE(SUM(CASE WHEN direction = 'DEBIT' THEN amount_minor ELSE 0 END), 0),
           COALESCE(SUM(CASE WHEN direction = 'CREDIT' THEN amount_minor ELSE 0 END), 0),
           COUNT(*)
      INTO debit_total, credit_total, line_count
      FROM entries
     WHERE transfer_id = NEW.transfer_id;

    IF line_count < 2 THEN
        RAISE EXCEPTION 'transfer % must have at least two entries', NEW.transfer_id
            USING ERRCODE = '23514';
    END IF;

    IF debit_total <> credit_total THEN
        RAISE EXCEPTION 'transfer % is unbalanced: debits % credits %',
            NEW.transfer_id, debit_total, credit_total
            USING ERRCODE = '23514';
    END IF;

    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER entries_balanced
    AFTER INSERT ON entries
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW
    EXECUTE FUNCTION check_entry_transfer_balanced();

-- Invariant 3: entries are append-only. Corrections are reversing entries.

CREATE OR REPLACE FUNCTION forbid_entries_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'entries are append-only'
        USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER entries_no_update_delete
    BEFORE UPDATE OR DELETE ON entries
    FOR EACH ROW
    EXECUTE FUNCTION forbid_entries_mutation();

CREATE TRIGGER entries_no_truncate
    BEFORE TRUNCATE ON entries
    FOR EACH STATEMENT
    EXECUTE FUNCTION forbid_entries_mutation();

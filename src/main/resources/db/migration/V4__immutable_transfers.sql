-- Transfers are immutable. A mistake is corrected by a reversal transfer,
-- never by changing or removing the original transfer row.

CREATE OR REPLACE FUNCTION forbid_transfers_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'transfers are immutable; create a reversal transfer instead'
        USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER transfers_no_update_delete
    BEFORE UPDATE OR DELETE ON transfers
    FOR EACH ROW
    EXECUTE FUNCTION forbid_transfers_mutation();

CREATE TRIGGER transfers_no_truncate
    BEFORE TRUNCATE ON transfers
    FOR EACH STATEMENT
    EXECUTE FUNCTION forbid_transfers_mutation();

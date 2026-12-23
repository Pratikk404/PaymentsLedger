-- A transfer can have only one DEBIT line and one CREDIT line.
-- V2 balanced the totals, but a second balanced pair (for example +900/+900)
-- would still pass. This constraint blocks extra lines on a committed transfer.

ALTER TABLE entries ADD CONSTRAINT entries_one_per_direction
  UNIQUE (transfer_id, direction);

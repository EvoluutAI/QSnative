-- Coin payments: let staff charge a sale to a customer's loyalty points ("coins")
-- instead of money. Points and money still never mix balances — a coin-paid sale
-- debits points_balance and writes a `spend` row in points_ledger, exactly like the
-- money leg debits balance_cents and writes a `charge` row in tag_ledger.
--
-- Additive + re-runnable (MariaDB `ADD COLUMN IF NOT EXISTS`). Apply AFTER
-- schema.sql / tag_accounts.sql / points.sql.
--
-- The feature ships OFF. Both switches seed with `k = k` (never `v = VALUES(v)`) so
-- re-running this file cannot silently re-flip a setting an operator changed.

SET NAMES utf8mb4;

-- ---------- Switches (admin Settings → "Coin payments") ----------
-- Master switch. '0' = off: api/accounts/spend_points returns 403 points_not_spendable,
-- which is exactly how the endpoint behaved before this feature existed.
INSERT INTO settings (k, v) VALUES ('points_tender_enabled', '0')
  ON DUPLICATE KEY UPDATE k = k;

-- Whether staff may split one sale between coins and the tag's money balance.
-- '0' = all-or-nothing: a sale is either fully covered by coins or not paid in coins.
INSERT INTO settings (k, v) VALUES ('points_partial_enabled', '0')
  ON DUPLICATE KEY UPDATE k = k;

-- `cents_per_point` (what one coin is worth) is already seeded by db/points.sql.

-- ---------- Sales paid in coins ----------
-- 'points' = the whole sale was covered by coins. A coins + money split stays 'split'.
ALTER TABLE transactions
  MODIFY payment_type ENUM('cash','split','other','rfid','points') NOT NULL;

-- How many coins went into this sale, and what they were worth at the rate in force
-- when it was rung up (frozen, so a later cents_per_point change can't reprice history).
ALTER TABLE transactions
  ADD COLUMN IF NOT EXISTS points_spent       INT UNSIGNED NULL AFTER cash_change_cents,
  ADD COLUMN IF NOT EXISTS points_value_cents INT UNSIGNED NULL AFTER points_spent;

-- ---------- Index the idempotency lookups ----------
-- accounts/charge and accounts/void both dedupe by transaction_id on an unindexed
-- column today; a coin-paid sale hits that path on both legs.
ALTER TABLE tag_ledger
  ADD KEY IF NOT EXISTS ix_ledger_tx (transaction_id);

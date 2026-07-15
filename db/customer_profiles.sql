-- Customer profiles: photo + wristband linkage.
-- Additive migration for databases created before profiles existed.
-- schema.sql and wristband_accounts.sql already carry these definitions for fresh installs.
-- Safe to re-run.

SET NAMES utf8mb4;

-- ---------- customers: photo + active + contact consent ----------
ALTER TABLE customers
  ADD COLUMN IF NOT EXISTS photo_url   VARCHAR(255) NULL AFTER phone,
  ADD COLUMN IF NOT EXISTS active      TINYINT(1) NOT NULL DEFAULT 1 AFTER photo_url,
  ADD COLUMN IF NOT EXISTS contactable TINYINT(1) NOT NULL DEFAULT 1 AFTER active,
  ADD KEY    IF NOT EXISTS ix_customers_active (active);

-- ---------- wristband_accounts: link to a profile ----------
ALTER TABLE wristband_accounts
  ADD COLUMN IF NOT EXISTS customer_id INT UNSIGNED NULL AFTER keyfob,
  ADD KEY    IF NOT EXISTS ix_wristband_customer (customer_id),
  ADD CONSTRAINT fk_wristband_customer FOREIGN KEY IF NOT EXISTS (customer_id)
      REFERENCES customers(id) ON DELETE SET NULL;

-- ---------- Backfill ----------
-- Every existing wristband with a holder_name becomes a (photo-less) profile.
-- Wristbands sharing a holder_name collapse into one profile, which is the intent:
-- before this migration holder_name was the only identity we had.
INSERT INTO customers (name, active)
SELECT DISTINCT ca.holder_name, 1
FROM wristband_accounts ca
WHERE ca.customer_id IS NULL
  AND ca.holder_name IS NOT NULL
  AND ca.holder_name <> ''
  AND NOT EXISTS (SELECT 1 FROM customers c WHERE c.name = ca.holder_name);

UPDATE wristband_accounts ca
JOIN customers c ON c.name = ca.holder_name
SET ca.customer_id = c.id
WHERE ca.customer_id IS NULL
  AND ca.holder_name IS NOT NULL
  AND ca.holder_name <> '';

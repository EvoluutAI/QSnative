-- Customer profiles: photo + tag linkage.
-- Additive migration for databases created before profiles existed.
-- schema.sql and tag_accounts.sql already carry these definitions for fresh installs.
-- Safe to re-run.

SET NAMES utf8mb4;

-- ---------- customers: photo + active + contact consent ----------
ALTER TABLE customers
  ADD COLUMN IF NOT EXISTS photo_url   VARCHAR(255) NULL AFTER phone,
  ADD COLUMN IF NOT EXISTS active      TINYINT(1) NOT NULL DEFAULT 1 AFTER photo_url,
  ADD COLUMN IF NOT EXISTS contactable TINYINT(1) NOT NULL DEFAULT 1 AFTER active,
  ADD KEY    IF NOT EXISTS ix_customers_active (active);

-- ---------- tag_accounts: link to a profile ----------
ALTER TABLE tag_accounts
  ADD COLUMN IF NOT EXISTS customer_id INT UNSIGNED NULL AFTER tag_uid,
  ADD KEY    IF NOT EXISTS ix_tag_customer (customer_id),
  ADD CONSTRAINT fk_tag_customer FOREIGN KEY IF NOT EXISTS (customer_id)
      REFERENCES customers(id) ON DELETE SET NULL;

-- ---------- Backfill ----------
-- Every existing tag with a holder_name becomes a (photo-less) profile.
-- Tags sharing a holder_name collapse into one profile, which is the intent:
-- before this migration holder_name was the only identity we had.
INSERT INTO customers (name, active)
SELECT DISTINCT ta.holder_name, 1
FROM tag_accounts ta
WHERE ta.customer_id IS NULL
  AND ta.holder_name IS NOT NULL
  AND ta.holder_name <> ''
  AND NOT EXISTS (SELECT 1 FROM customers c WHERE c.name = ta.holder_name);

UPDATE tag_accounts ta
JOIN customers c ON c.name = ta.holder_name
SET ta.customer_id = c.id
WHERE ta.customer_id IS NULL
  AND ta.holder_name IS NOT NULL
  AND ta.holder_name <> '';

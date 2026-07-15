-- Drag-to-reorder support for the remaining admin lists.
-- Adds a `sort_order` column to the tables that didn't already have one
-- (modifier_groups, users, customers, wristband_accounts) so staff can
-- rearrange every roster/catalog the same way categories & items already work.
--
-- Additive + re-runnable (MariaDB `ADD COLUMN IF NOT EXISTS`). Apply AFTER
-- schema.sql / wristband_accounts.sql. Existing rows keep sort_order = 0, so
-- lists stay in their current order until the first drag assigns real values.

SET NAMES utf8mb4;

ALTER TABLE modifier_groups
  ADD COLUMN IF NOT EXISTS sort_order INT NOT NULL DEFAULT 0 AFTER max_select;

ALTER TABLE users
  ADD COLUMN IF NOT EXISTS sort_order INT NOT NULL DEFAULT 0 AFTER active;

ALTER TABLE customers
  ADD COLUMN IF NOT EXISTS sort_order INT NOT NULL DEFAULT 0 AFTER contactable;

ALTER TABLE wristband_accounts
  ADD COLUMN IF NOT EXISTS sort_order INT NOT NULL DEFAULT 0 AFTER active;

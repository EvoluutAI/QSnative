-- Rename the stored-value tables card_* -> wristband_* on an existing database.
-- Re-runnable: every step is guarded against information_schema, so it no-ops once done
-- and is safe on a fresh install that already has the wristband_* names.
--
-- Written for MariaDB 10.4 (XAMPP): no RENAME TABLE IF EXISTS, no RENAME INDEX. Index
-- renames are done as guarded DROP + ADD. Back up first (mysqldump) — RENAME TABLE is
-- destructive if interrupted.

SET NAMES utf8mb4;

-- ---------- 1) card_accounts -> wristband_accounts ----------
SET @has_old := (SELECT COUNT(*) FROM information_schema.tables
                 WHERE table_schema=DATABASE() AND table_name='card_accounts');
SET @has_new := (SELECT COUNT(*) FROM information_schema.tables
                 WHERE table_schema=DATABASE() AND table_name='wristband_accounts');
SET @sql := IF(@has_old=1 AND @has_new=0,
               'RENAME TABLE card_accounts TO wristband_accounts', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- ---------- 2) card_ledger -> wristband_ledger ----------
SET @has_old := (SELECT COUNT(*) FROM information_schema.tables
                 WHERE table_schema=DATABASE() AND table_name='card_ledger');
SET @has_new := (SELECT COUNT(*) FROM information_schema.tables
                 WHERE table_schema=DATABASE() AND table_name='wristband_ledger');
SET @sql := IF(@has_old=1 AND @has_new=0,
               'RENAME TABLE card_ledger TO wristband_ledger', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- fk_ledger_account is not card-named and RENAME TABLE repoints it automatically, so it
-- needs no action. The remaining steps rename the cosmetic card-named keys on the account
-- table so migrated DBs match the fresh-install schema in wristband_accounts.sql.

-- ---------- 3) FK fk_card_customer -> fk_wristband_customer (drop first; needs its index) ----------
SET @f := (SELECT COUNT(*) FROM information_schema.table_constraints
           WHERE table_schema=DATABASE() AND table_name='wristband_accounts'
             AND constraint_name='fk_card_customer' AND constraint_type='FOREIGN KEY');
SET @sql := IF(@f=1, 'ALTER TABLE wristband_accounts DROP FOREIGN KEY fk_card_customer', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- ---------- 4) ix_card_customer -> ix_wristband_customer ----------
SET @i := (SELECT COUNT(*) FROM information_schema.statistics
           WHERE table_schema=DATABASE() AND table_name='wristband_accounts' AND index_name='ix_card_customer');
SET @sql := IF(@i>0, 'ALTER TABLE wristband_accounts DROP INDEX ix_card_customer', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;
SET @i := (SELECT COUNT(*) FROM information_schema.statistics
           WHERE table_schema=DATABASE() AND table_name='wristband_accounts' AND index_name='ix_wristband_customer');
SET @sql := IF(@i=0, 'ALTER TABLE wristband_accounts ADD KEY ix_wristband_customer (customer_id)', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- re-add the FK under its new name (uses ix_wristband_customer)
SET @f := (SELECT COUNT(*) FROM information_schema.table_constraints
           WHERE table_schema=DATABASE() AND table_name='wristband_accounts'
             AND constraint_name='fk_wristband_customer' AND constraint_type='FOREIGN KEY');
SET @sql := IF(@f=0,
  'ALTER TABLE wristband_accounts ADD CONSTRAINT fk_wristband_customer FOREIGN KEY (customer_id) REFERENCES customers(id) ON DELETE SET NULL',
  'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- ---------- 5) uq_card_keyfob -> uq_wristband_keyfob ----------
SET @i := (SELECT COUNT(*) FROM information_schema.statistics
           WHERE table_schema=DATABASE() AND table_name='wristband_accounts' AND index_name='uq_card_keyfob');
SET @sql := IF(@i>0, 'ALTER TABLE wristband_accounts DROP INDEX uq_card_keyfob', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;
SET @i := (SELECT COUNT(*) FROM information_schema.statistics
           WHERE table_schema=DATABASE() AND table_name='wristband_accounts' AND index_name='uq_wristband_keyfob');
SET @sql := IF(@i=0, 'ALTER TABLE wristband_accounts ADD UNIQUE KEY uq_wristband_keyfob (keyfob)', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- ---------- 6) ix_card_active -> ix_wristband_active ----------
SET @i := (SELECT COUNT(*) FROM information_schema.statistics
           WHERE table_schema=DATABASE() AND table_name='wristband_accounts' AND index_name='ix_card_active');
SET @sql := IF(@i>0, 'ALTER TABLE wristband_accounts DROP INDEX ix_card_active', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;
SET @i := (SELECT COUNT(*) FROM information_schema.statistics
           WHERE table_schema=DATABASE() AND table_name='wristband_accounts' AND index_name='ix_wristband_active');
SET @sql := IF(@i=0, 'ALTER TABLE wristband_accounts ADD KEY ix_wristband_active (active)', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

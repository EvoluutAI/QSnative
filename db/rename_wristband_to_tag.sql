-- Rename the stored-value tables wristband_* -> tag_* on an existing database, and the
-- keyfob column -> tag_uid, so a wristband-era DB matches the device-neutral tag schema.
-- Re-runnable: every step is guarded against information_schema, so it no-ops once done
-- and is safe on a fresh install that already has the tag_* names.
--
-- Written for MariaDB 10.4 (XAMPP): no RENAME TABLE IF EXISTS, no RENAME INDEX, no
-- ALTER TABLE ... RENAME COLUMN. Column renames use CHANGE; index renames are done as
-- guarded DROP + ADD. Back up first (mysqldump) — RENAME TABLE is destructive if
-- interrupted.

SET NAMES utf8mb4;

-- ---------- 1) wristband_accounts -> tag_accounts ----------
SET @has_old := (SELECT COUNT(*) FROM information_schema.tables
                 WHERE table_schema=DATABASE() AND table_name='wristband_accounts');
SET @has_new := (SELECT COUNT(*) FROM information_schema.tables
                 WHERE table_schema=DATABASE() AND table_name='tag_accounts');
SET @sql := IF(@has_old=1 AND @has_new=0,
               'RENAME TABLE wristband_accounts TO tag_accounts', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- ---------- 2) wristband_ledger -> tag_ledger ----------
SET @has_old := (SELECT COUNT(*) FROM information_schema.tables
                 WHERE table_schema=DATABASE() AND table_name='wristband_ledger');
SET @has_new := (SELECT COUNT(*) FROM information_schema.tables
                 WHERE table_schema=DATABASE() AND table_name='tag_ledger');
SET @sql := IF(@has_old=1 AND @has_new=0,
               'RENAME TABLE wristband_ledger TO tag_ledger', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- fk_ledger_account / fk_points_account are not wristband-named and RENAME TABLE repoints
-- them automatically, so they need no action. The remaining steps rename the keyfob column
-- and the wristband-named keys so migrated DBs match the fresh-install schema.

-- ---------- 3) tag_accounts.keyfob -> tag_uid ----------
SET @has_old := (SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema=DATABASE() AND table_name='tag_accounts' AND column_name='keyfob');
SET @has_new := (SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema=DATABASE() AND table_name='tag_accounts' AND column_name='tag_uid');
SET @sql := IF(@has_old=1 AND @has_new=0,
               'ALTER TABLE tag_accounts CHANGE keyfob tag_uid VARCHAR(32) NOT NULL', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- ---------- 4) tag_ledger.keyfob -> tag_uid ----------
SET @has_old := (SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema=DATABASE() AND table_name='tag_ledger' AND column_name='keyfob');
SET @has_new := (SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema=DATABASE() AND table_name='tag_ledger' AND column_name='tag_uid');
SET @sql := IF(@has_old=1 AND @has_new=0,
               'ALTER TABLE tag_ledger CHANGE keyfob tag_uid VARCHAR(32) NOT NULL', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- ---------- 5) points_ledger.keyfob -> tag_uid ----------
SET @has_old := (SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema=DATABASE() AND table_name='points_ledger' AND column_name='keyfob');
SET @has_new := (SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema=DATABASE() AND table_name='points_ledger' AND column_name='tag_uid');
SET @sql := IF(@has_old=1 AND @has_new=0,
               'ALTER TABLE points_ledger CHANGE keyfob tag_uid VARCHAR(32) NOT NULL', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- ---------- 6) FK fk_wristband_customer -> fk_tag_customer (drop first; needs its index) ----------
SET @f := (SELECT COUNT(*) FROM information_schema.table_constraints
           WHERE table_schema=DATABASE() AND table_name='tag_accounts'
             AND constraint_name='fk_wristband_customer' AND constraint_type='FOREIGN KEY');
SET @sql := IF(@f=1, 'ALTER TABLE tag_accounts DROP FOREIGN KEY fk_wristband_customer', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- ---------- 7) ix_wristband_customer -> ix_tag_customer ----------
SET @i := (SELECT COUNT(*) FROM information_schema.statistics
           WHERE table_schema=DATABASE() AND table_name='tag_accounts' AND index_name='ix_wristband_customer');
SET @sql := IF(@i>0, 'ALTER TABLE tag_accounts DROP INDEX ix_wristband_customer', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;
SET @i := (SELECT COUNT(*) FROM information_schema.statistics
           WHERE table_schema=DATABASE() AND table_name='tag_accounts' AND index_name='ix_tag_customer');
SET @sql := IF(@i=0, 'ALTER TABLE tag_accounts ADD KEY ix_tag_customer (customer_id)', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- re-add the FK under its new name (uses ix_tag_customer)
SET @f := (SELECT COUNT(*) FROM information_schema.table_constraints
           WHERE table_schema=DATABASE() AND table_name='tag_accounts'
             AND constraint_name='fk_tag_customer' AND constraint_type='FOREIGN KEY');
SET @sql := IF(@f=0,
  'ALTER TABLE tag_accounts ADD CONSTRAINT fk_tag_customer FOREIGN KEY (customer_id) REFERENCES customers(id) ON DELETE SET NULL',
  'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- ---------- 8) uq_wristband_keyfob -> uq_tag_uid ----------
SET @i := (SELECT COUNT(*) FROM information_schema.statistics
           WHERE table_schema=DATABASE() AND table_name='tag_accounts' AND index_name='uq_wristband_keyfob');
SET @sql := IF(@i>0, 'ALTER TABLE tag_accounts DROP INDEX uq_wristband_keyfob', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;
SET @i := (SELECT COUNT(*) FROM information_schema.statistics
           WHERE table_schema=DATABASE() AND table_name='tag_accounts' AND index_name='uq_tag_uid');
SET @sql := IF(@i=0, 'ALTER TABLE tag_accounts ADD UNIQUE KEY uq_tag_uid (tag_uid)', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- ---------- 9) ix_wristband_active -> ix_tag_active ----------
SET @i := (SELECT COUNT(*) FROM information_schema.statistics
           WHERE table_schema=DATABASE() AND table_name='tag_accounts' AND index_name='ix_wristband_active');
SET @sql := IF(@i>0, 'ALTER TABLE tag_accounts DROP INDEX ix_wristband_active', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;
SET @i := (SELECT COUNT(*) FROM information_schema.statistics
           WHERE table_schema=DATABASE() AND table_name='tag_accounts' AND index_name='ix_tag_active');
SET @sql := IF(@i=0, 'ALTER TABLE tag_accounts ADD KEY ix_tag_active (active)', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- ---------- 10) ix_ledger_keyfob -> ix_ledger_tag_uid (on tag_ledger) ----------
SET @i := (SELECT COUNT(*) FROM information_schema.statistics
           WHERE table_schema=DATABASE() AND table_name='tag_ledger' AND index_name='ix_ledger_keyfob');
SET @sql := IF(@i>0, 'ALTER TABLE tag_ledger DROP INDEX ix_ledger_keyfob', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;
SET @i := (SELECT COUNT(*) FROM information_schema.statistics
           WHERE table_schema=DATABASE() AND table_name='tag_ledger' AND index_name='ix_ledger_tag_uid');
SET @sql := IF(@i=0, 'ALTER TABLE tag_ledger ADD KEY ix_ledger_tag_uid (tag_uid)', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- ---------- 11) ix_points_keyfob -> ix_points_tag_uid (on points_ledger) ----------
SET @i := (SELECT COUNT(*) FROM information_schema.statistics
           WHERE table_schema=DATABASE() AND table_name='points_ledger' AND index_name='ix_points_keyfob');
SET @sql := IF(@i>0, 'ALTER TABLE points_ledger DROP INDEX ix_points_keyfob', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;
SET @i := (SELECT COUNT(*) FROM information_schema.statistics
           WHERE table_schema=DATABASE() AND table_name='points_ledger' AND index_name='ix_points_tag_uid');
SET @sql := IF(@i=0, 'ALTER TABLE points_ledger ADD KEY ix_points_tag_uid (tag_uid)', 'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

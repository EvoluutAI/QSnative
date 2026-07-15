-- Loyalty points: the points balance on each wristband, the activities/rewards catalogs,
-- and the append-only points ledger. Points are WHOLE INTEGERS (never cents).
-- Additive + re-runnable. Apply AFTER wristband_accounts.sql. Safe to re-run.

SET NAMES utf8mb4;

-- ---------- points balance on the wristband (mirrors balance_cents) ----------
ALTER TABLE wristband_accounts
  ADD COLUMN IF NOT EXISTS points_balance INT NOT NULL DEFAULT 0 AFTER balance_cents;

-- ---------- Activities catalog: things a customer does to earn points ----------
CREATE TABLE IF NOT EXISTS activities (
  id           INT UNSIGNED NOT NULL AUTO_INCREMENT,
  name         VARCHAR(120) NOT NULL,
  points_value INT          NOT NULL DEFAULT 0,   -- points awarded when this activity is done
  active       TINYINT(1)   NOT NULL DEFAULT 1,
  sort_order   INT          NOT NULL DEFAULT 0,
  updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY ix_activities_active (active)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Rewards catalog: things a customer redeems points for ----------
CREATE TABLE IF NOT EXISTS rewards (
  id          INT UNSIGNED NOT NULL AUTO_INCREMENT,
  name        VARCHAR(120) NOT NULL,
  points_cost INT          NOT NULL DEFAULT 0,    -- points spent to redeem this reward
  active      TINYINT(1)   NOT NULL DEFAULT 1,
  sort_order  INT          NOT NULL DEFAULT 0,
  updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY ix_rewards_active (active)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Points ledger (append-only, mirrors wristband_ledger) ----------
CREATE TABLE IF NOT EXISTS points_ledger (
  id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  account_id     INT UNSIGNED    NOT NULL,
  keyfob         VARCHAR(32)     NOT NULL,           -- denormalized for quick history lookups
  type           ENUM('earn','redeem','spend','adjustment') NOT NULL,
  points_delta   INT             NOT NULL,           -- signed: +earn, -redeem/-spend
  points_after   INT             NOT NULL,
  activity_id    INT UNSIGNED    NULL,               -- set for 'earn'
  reward_id      INT UNSIGNED    NULL,               -- set for 'redeem'
  transaction_id CHAR(36)        NULL,               -- links a 'spend' to a sale
  user_id        INT UNSIGNED    NULL,               -- staff who performed it
  device_id      CHAR(36)        NULL,
  note           VARCHAR(160)    NULL,
  created_at     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY ix_points_account (account_id),
  KEY ix_points_keyfob  (keyfob),
  KEY ix_points_type    (type),
  KEY ix_points_tx      (transaction_id),
  CONSTRAINT fk_points_account  FOREIGN KEY (account_id)  REFERENCES wristband_accounts(id) ON DELETE CASCADE,
  CONSTRAINT fk_points_activity FOREIGN KEY (activity_id) REFERENCES activities(id)          ON DELETE SET NULL,
  CONSTRAINT fk_points_reward   FOREIGN KEY (reward_id)   REFERENCES rewards(id)             ON DELETE SET NULL,
  CONSTRAINT fk_points_user     FOREIGN KEY (user_id)     REFERENCES users(id)               ON DELETE SET NULL,
  CONSTRAINT fk_points_device   FOREIGN KEY (device_id)   REFERENCES devices(id)             ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Config: what one point is worth at checkout, in integer cents ----------
-- Keeps the integer-cents invariant: money value = points * cents_per_point.
INSERT INTO settings (k, v) VALUES ('cents_per_point', '1')
  ON DUPLICATE KEY UPDATE k = k;

-- ---------- Starter catalog (re-runnable) ----------
INSERT INTO activities (id, name, points_value, active, sort_order) VALUES
  (1, 'Check-in',        10, 1, 1),
  (2, 'Bought a round',  25, 1, 2),
  (3, 'Live event entry',50, 1, 3)
  ON DUPLICATE KEY UPDATE name = VALUES(name), points_value = VALUES(points_value);

INSERT INTO rewards (id, name, points_cost, active, sort_order) VALUES
  (1, 'Free drink',   100, 1, 1),
  (2, 'Branded cup',  250, 1, 2),
  (3, 'T-shirt',      500, 1, 3)
  ON DUPLICATE KEY UPDATE name = VALUES(name), points_cost = VALUES(points_cost);

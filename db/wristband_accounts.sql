-- RFID/NFC stored-value wristbands (keyfob → balance).
-- Money in integer cents, UTC timestamps. Safe to re-run.

SET NAMES utf8mb4;

-- ---------- Wristband accounts ----------
CREATE TABLE IF NOT EXISTS wristband_accounts (
  id            INT UNSIGNED  NOT NULL AUTO_INCREMENT,
  keyfob        VARCHAR(32)   NOT NULL,               -- decimal keyfob id read from the tag
  customer_id   INT UNSIGNED  NULL,                   -- enrolled profile; NULL = unenrolled wristband
  holder_name   VARCHAR(120)  NULL,                   -- denormalized mirror of customers.name
  balance_cents INT           NOT NULL DEFAULT 0,     -- signed; stored value (money)
  points_balance INT          NOT NULL DEFAULT 0,     -- loyalty points; whole integers, never cents
  active        TINYINT(1)    NOT NULL DEFAULT 1,
  sort_order    INT           NOT NULL DEFAULT 0,     -- staff can drag-reorder the roster
  created_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_wristband_keyfob (keyfob),
  KEY ix_wristband_active (active),
  KEY ix_wristband_customer (customer_id),
  CONSTRAINT fk_wristband_customer FOREIGN KEY (customer_id) REFERENCES customers(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Wristband ledger (append-only: top-ups, charges, adjustments) ----------
CREATE TABLE IF NOT EXISTS wristband_ledger (
  id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  account_id          INT UNSIGNED    NOT NULL,
  keyfob              VARCHAR(32)     NOT NULL,        -- denormalized for quick history lookups
  type                ENUM('topup','charge','adjustment','refund') NOT NULL,
  amount_cents        INT             NOT NULL,        -- signed: +top-up, -charge
  balance_after_cents INT             NOT NULL,
  user_id             INT UNSIGNED    NULL,            -- staff who performed it
  device_id           CHAR(36)        NULL,
  transaction_id      CHAR(36)        NULL,            -- links a charge to a sale
  note                VARCHAR(160)    NULL,
  created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY ix_ledger_account (account_id),
  KEY ix_ledger_keyfob  (keyfob),
  KEY ix_ledger_type    (type),
  CONSTRAINT fk_ledger_account FOREIGN KEY (account_id) REFERENCES wristband_accounts(id) ON DELETE CASCADE,
  CONSTRAINT fk_ledger_user    FOREIGN KEY (user_id)    REFERENCES users(id)              ON DELETE SET NULL,
  CONSTRAINT fk_ledger_device  FOREIGN KEY (device_id)  REFERENCES devices(id)            ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

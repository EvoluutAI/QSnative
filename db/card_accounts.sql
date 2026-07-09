-- RFID/NFC stored-value cards (keyfob → balance).
-- Money in integer cents, UTC timestamps. Safe to re-run.

SET NAMES utf8mb4;

-- ---------- Card accounts ----------
CREATE TABLE IF NOT EXISTS card_accounts (
  id            INT UNSIGNED  NOT NULL AUTO_INCREMENT,
  keyfob        VARCHAR(32)   NOT NULL,               -- decimal keyfob id read from the tag
  holder_name   VARCHAR(120)  NULL,
  balance_cents INT           NOT NULL DEFAULT 0,     -- signed; stored value
  active        TINYINT(1)    NOT NULL DEFAULT 1,
  created_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_card_keyfob (keyfob),
  KEY ix_card_active (active)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Card ledger (append-only: top-ups, charges, adjustments) ----------
CREATE TABLE IF NOT EXISTS card_ledger (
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
  CONSTRAINT fk_ledger_account FOREIGN KEY (account_id) REFERENCES card_accounts(id) ON DELETE CASCADE,
  CONSTRAINT fk_ledger_user    FOREIGN KEY (user_id)    REFERENCES users(id)         ON DELETE SET NULL,
  CONSTRAINT fk_ledger_device  FOREIGN KEY (device_id)  REFERENCES devices(id)       ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- getquick_native — MVP schema
-- Money is stored in integer cents. All timestamps UTC.
-- Client-generated UUIDs are used for offline-safe sync.

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- ---------- Devices ----------
CREATE TABLE IF NOT EXISTS devices (
  id              CHAR(36)        NOT NULL,                 -- UUID, generated on device
  name            VARCHAR(80)     NOT NULL,
  platform        ENUM('android','ios') NOT NULL,
  app_version     VARCHAR(20)     NULL,
  last_seen_at    DATETIME        NULL,
  last_sync_at    DATETIME        NULL,
  created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Users (staff) ----------
CREATE TABLE IF NOT EXISTS users (
  id              INT UNSIGNED    NOT NULL AUTO_INCREMENT,
  name            VARCHAR(80)     NOT NULL,
  pin_hash        CHAR(60)        NOT NULL,                 -- bcrypt
  role            ENUM('cashier','manager','admin') NOT NULL DEFAULT 'cashier',
  active          TINYINT(1)      NOT NULL DEFAULT 1,
  sort_order      INT             NOT NULL DEFAULT 0,        -- staff can drag-reorder the roster
  created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY ix_users_active (active)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Auth tokens (per device session) ----------
CREATE TABLE IF NOT EXISTS auth_tokens (
  token           CHAR(64)        NOT NULL,                 -- random hex
  user_id         INT UNSIGNED    NOT NULL,
  device_id       CHAR(36)        NOT NULL,
  expires_at      DATETIME        NOT NULL,
  created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  revoked_at      DATETIME        NULL,
  PRIMARY KEY (token),
  KEY ix_auth_user (user_id),
  KEY ix_auth_device (device_id),
  CONSTRAINT fk_auth_user   FOREIGN KEY (user_id)   REFERENCES users(id)   ON DELETE CASCADE,
  CONSTRAINT fk_auth_device FOREIGN KEY (device_id) REFERENCES devices(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Tax rates ----------
CREATE TABLE IF NOT EXISTS tax_rates (
  id              INT UNSIGNED    NOT NULL AUTO_INCREMENT,
  name            VARCHAR(40)     NOT NULL,                 -- e.g. "GST 10%"
  rate_bp         INT UNSIGNED    NOT NULL,                 -- basis points: 1000 = 10%
  inclusive       TINYINT(1)      NOT NULL DEFAULT 0,
  active          TINYINT(1)      NOT NULL DEFAULT 1,
  updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Categories ----------
CREATE TABLE IF NOT EXISTS categories (
  id              INT UNSIGNED    NOT NULL AUTO_INCREMENT,
  name            VARCHAR(80)     NOT NULL,
  sort_order      INT             NOT NULL DEFAULT 0,
  active          TINYINT(1)      NOT NULL DEFAULT 1,
  updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Items ----------
CREATE TABLE IF NOT EXISTS items (
  id              INT UNSIGNED    NOT NULL AUTO_INCREMENT,
  sku             VARCHAR(60)     NULL,
  barcode         VARCHAR(60)     NULL,
  name            VARCHAR(160)    NOT NULL,
  price_cents     INT UNSIGNED    NOT NULL,
  tax_rate_id     INT UNSIGNED    NULL,
  category_id     INT UNSIGNED    NULL,
  image_url       VARCHAR(255)    NULL,
  quick_add       TINYINT(1)      NOT NULL DEFAULT 0,       -- show on tile grid
  sort_order      INT             NOT NULL DEFAULT 0,
  active          TINYINT(1)      NOT NULL DEFAULT 1,
  updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_items_sku     (sku),
  UNIQUE KEY uq_items_barcode (barcode),
  KEY ix_items_category   (category_id),
  KEY ix_items_active     (active),
  KEY ix_items_quick_add  (quick_add),
  CONSTRAINT fk_items_tax      FOREIGN KEY (tax_rate_id) REFERENCES tax_rates(id)  ON DELETE SET NULL,
  CONSTRAINT fk_items_category FOREIGN KEY (category_id) REFERENCES categories(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Modifier groups ----------
CREATE TABLE IF NOT EXISTS modifier_groups (
  id              INT UNSIGNED    NOT NULL AUTO_INCREMENT,
  name            VARCHAR(80)     NOT NULL,                 -- e.g. "Size"
  required        TINYINT(1)      NOT NULL DEFAULT 0,
  min_select      INT UNSIGNED    NOT NULL DEFAULT 0,
  max_select      INT UNSIGNED    NOT NULL DEFAULT 1,
  sort_order      INT             NOT NULL DEFAULT 0,        -- staff can drag-reorder the groups
  updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Modifier options ----------
CREATE TABLE IF NOT EXISTS modifier_options (
  id              INT UNSIGNED    NOT NULL AUTO_INCREMENT,
  group_id        INT UNSIGNED    NOT NULL,
  name            VARCHAR(80)     NOT NULL,                 -- e.g. "Large"
  price_delta_cents INT           NOT NULL DEFAULT 0,       -- can be negative
  sort_order      INT             NOT NULL DEFAULT 0,
  active          TINYINT(1)      NOT NULL DEFAULT 1,
  updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY ix_modopt_group (group_id),
  CONSTRAINT fk_modopt_group FOREIGN KEY (group_id) REFERENCES modifier_groups(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Item ↔ modifier groups (many-to-many) ----------
CREATE TABLE IF NOT EXISTS item_modifier_groups (
  item_id         INT UNSIGNED    NOT NULL,
  group_id        INT UNSIGNED    NOT NULL,
  sort_order      INT             NOT NULL DEFAULT 0,
  PRIMARY KEY (item_id, group_id),
  KEY ix_img_group (group_id),
  CONSTRAINT fk_img_item  FOREIGN KEY (item_id)  REFERENCES items(id)           ON DELETE CASCADE,
  CONSTRAINT fk_img_group FOREIGN KEY (group_id) REFERENCES modifier_groups(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Customers (profiles; linked to stored-value tags by tag_uid) ----------
CREATE TABLE IF NOT EXISTS customers (
  id              INT UNSIGNED    NOT NULL AUTO_INCREMENT,
  name            VARCHAR(120)    NULL,
  email           VARCHAR(160)    NULL,
  phone           VARCHAR(40)     NULL,
  photo_url       VARCHAR(255)    NULL,                  -- relative: uploads/customers/<file>
  active          TINYINT(1)      NOT NULL DEFAULT 1,
  contactable     TINYINT(1)      NOT NULL DEFAULT 1,    -- opted in to event updates / broadcasts
  sort_order      INT             NOT NULL DEFAULT 0,    -- staff can drag-reorder the roster
  created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY ix_customers_email (email),
  KEY ix_customers_phone (phone),
  KEY ix_customers_active (active)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Transactions (sales) ----------
CREATE TABLE IF NOT EXISTS transactions (
  id                  CHAR(36)        NOT NULL,             -- client UUID, idempotent
  device_id           CHAR(36)        NOT NULL,
  user_id             INT UNSIGNED    NOT NULL,
  customer_id         INT UNSIGNED    NULL,
  status              ENUM('paid','voided','refunded','partial_refund') NOT NULL DEFAULT 'paid',
  payment_type        ENUM('cash','split','other','rfid','points') NOT NULL,
  subtotal_cents      INT UNSIGNED    NOT NULL,
  discount_cents      INT UNSIGNED    NOT NULL DEFAULT 0,
  tax_cents           INT UNSIGNED    NOT NULL DEFAULT 0,
  tip_cents           INT UNSIGNED    NOT NULL DEFAULT 0,
  total_cents         INT UNSIGNED    NOT NULL,
  cash_received_cents INT UNSIGNED    NULL,
  cash_change_cents   INT UNSIGNED    NULL,
  points_spent        INT UNSIGNED    NULL,             -- coins spent on this sale
  points_value_cents  INT UNSIGNED    NULL,             -- what they were worth at the time
  receipt_email       VARCHAR(160)    NULL,
  receipt_phone       VARCHAR(40)     NULL,
  notes               VARCHAR(255)    NULL,
  client_created_at   DATETIME        NOT NULL,             -- when device made the sale
  synced_at           DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY ix_tx_device      (device_id),
  KEY ix_tx_user        (user_id),
  KEY ix_tx_status      (status),
  KEY ix_tx_client_date (client_created_at),
  CONSTRAINT fk_tx_device   FOREIGN KEY (device_id)   REFERENCES devices(id),
  CONSTRAINT fk_tx_user     FOREIGN KEY (user_id)     REFERENCES users(id),
  CONSTRAINT fk_tx_customer FOREIGN KEY (customer_id) REFERENCES customers(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Transaction line items ----------
CREATE TABLE IF NOT EXISTS transaction_items (
  id              CHAR(36)        NOT NULL,                 -- client UUID
  transaction_id  CHAR(36)        NOT NULL,
  item_id         INT UNSIGNED    NULL,                     -- null if item later deleted
  name_snapshot   VARCHAR(160)    NOT NULL,                 -- frozen at sale time
  qty             INT UNSIGNED    NOT NULL,
  unit_price_cents      INT UNSIGNED NOT NULL,              -- includes modifier deltas
  line_discount_cents   INT UNSIGNED NOT NULL DEFAULT 0,
  line_tax_cents        INT UNSIGNED NOT NULL DEFAULT 0,
  line_total_cents      INT UNSIGNED NOT NULL,
  modifiers_json  JSON            NULL,                     -- snapshot of chosen modifiers
  PRIMARY KEY (id),
  KEY ix_txi_tx   (transaction_id),
  KEY ix_txi_item (item_id),
  CONSTRAINT fk_txi_tx   FOREIGN KEY (transaction_id) REFERENCES transactions(id) ON DELETE CASCADE,
  CONSTRAINT fk_txi_item FOREIGN KEY (item_id)        REFERENCES items(id)        ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Refunds ----------
CREATE TABLE IF NOT EXISTS refunds (
  id              CHAR(36)        NOT NULL,
  transaction_id  CHAR(36)        NOT NULL,
  user_id         INT UNSIGNED    NOT NULL,                 -- who authorized
  amount_cents    INT UNSIGNED    NOT NULL,
  reason          VARCHAR(160)    NULL,
  client_created_at DATETIME      NOT NULL,
  synced_at       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY ix_refund_tx   (transaction_id),
  KEY ix_refund_user (user_id),
  CONSTRAINT fk_refund_tx   FOREIGN KEY (transaction_id) REFERENCES transactions(id) ON DELETE CASCADE,
  CONSTRAINT fk_refund_user FOREIGN KEY (user_id)        REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Audit log (voids, manager overrides, big discounts) ----------
CREATE TABLE IF NOT EXISTS audit_log (
  id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  user_id         INT UNSIGNED    NULL,
  device_id       CHAR(36)        NULL,
  action          VARCHAR(40)     NOT NULL,                 -- e.g. 'void','discount_override','refund'
  entity_type     VARCHAR(40)     NULL,                     -- e.g. 'transaction'
  entity_id       VARCHAR(40)     NULL,
  details_json    JSON            NULL,
  created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY ix_audit_user   (user_id),
  KEY ix_audit_device (device_id),
  KEY ix_audit_action (action),
  KEY ix_audit_entity (entity_type, entity_id),
  CONSTRAINT fk_audit_user   FOREIGN KEY (user_id)   REFERENCES users(id)   ON DELETE SET NULL,
  CONSTRAINT fk_audit_device FOREIGN KEY (device_id) REFERENCES devices(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Settings (key/value, single-tenant) ----------
CREATE TABLE IF NOT EXISTS settings (
  k               VARCHAR(60)     NOT NULL,
  v               TEXT            NOT NULL,
  updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (k)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

SET FOREIGN_KEY_CHECKS = 1;

-- ---------- Seed data (safe to re-run) ----------
INSERT IGNORE INTO settings (k, v) VALUES
  ('business_name',      'GetQuick Native'),
  ('currency',           'AUD'),
  ('receipt_header',     'Thanks for your purchase'),
  ('receipt_footer',     'GetQuick — see you next time'),
  ('manager_pin_required_above_discount_cents', '500');

INSERT IGNORE INTO tax_rates (id, name, rate_bp, inclusive, active) VALUES
  (1, 'No Tax',  0,    0, 1),
  (2, 'GST 10%', 1000, 1, 1);

INSERT IGNORE INTO categories (id, name, sort_order, active) VALUES
  (1, 'Drinks', 1, 1),
  (2, 'Food',   2, 1),
  (3, 'Other',  3, 1);

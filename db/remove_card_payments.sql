-- Remove credit/debit card payment infrastructure.
-- The stored-value keyfob WRISTBANDS (wristband_accounts / wristband_ledger) are untouched —
-- those are prepaid fobs, not credit cards. Safe to re-run.

SET NAMES utf8mb4;

-- Stripe / card-brand columns on sales (dropping the column also drops ix_tx_stripe_pi).
ALTER TABLE transactions
  DROP COLUMN IF EXISTS stripe_payment_intent,
  DROP COLUMN IF EXISTS stripe_charge_id,
  DROP COLUMN IF EXISTS card_brand,
  DROP COLUMN IF EXISTS card_last4;

ALTER TABLE refunds
  DROP COLUMN IF EXISTS stripe_refund_id;

-- Drop 'card' from the payment_type set. No rows use it (checkout only produces cash/rfid).
ALTER TABLE transactions
  MODIFY payment_type ENUM('cash','split','other','rfid') NOT NULL;

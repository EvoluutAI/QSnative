<?php
// POST /customers/assign — link an EXISTING customer to a wristband (by keyfob).
// Body (JSON): { keyfob, customer_id }
// Business-rule failures return HTTP 200 with {ok:false, error}. A customer may hold only
// ONE active wristband. Mirrors admin/customers.php link_fob + the one-band rule; unlike
// enroll.php it does NOT create a customer.
require __DIR__ . '/../_bootstrap.php';
require_method('POST');
$me = require_auth();   // any signed-in staff

$body       = json_in();
$keyfob     = trim((string)($body['keyfob'] ?? ''));
$customerId = (int)($body['customer_id'] ?? 0);

if (!preg_match('/^\d{1,32}$/', $keyfob)) json_err('invalid_keyfob', 400);
if ($customerId <= 0) json_err('invalid_customer_id', 400);

$cust = customer_by_id($customerId);
if (!$cust) json_out(['ok' => false, 'error' => 'customer_not_found']);

$pdo = db();
try {
    $pdo->beginTransaction();

    // Lock the target band (if a row exists yet).
    $sel = $pdo->prepare("SELECT id, customer_id FROM wristband_accounts WHERE keyfob = ? FOR UPDATE");
    $sel->execute([$keyfob]);
    $band = $sel->fetch();

    // Already owned by a DIFFERENT customer? (re-linking to the same one is a no-op success)
    if ($band && (int)$band['customer_id'] > 0 && (int)$band['customer_id'] !== $customerId) {
        $pdo->rollBack();
        json_out(['ok' => false, 'error' => 'band_taken', 'keyfob' => $keyfob]);
    }

    // One-band rule: does this customer already hold a DIFFERENT active band?
    $has = $pdo->prepare("SELECT keyfob FROM wristband_accounts
        WHERE customer_id = ? AND active = 1 AND keyfob <> ? LIMIT 1");
    $has->execute([$customerId, $keyfob]);
    if ($other = $has->fetch()) {
        $pdo->rollBack();
        json_out(['ok' => false, 'error' => 'customer_already_has_band',
            'keyfob' => $keyfob, 'existing_keyfob' => $other['keyfob']]);
    }

    // Adopt the existing unowned band, or create the row.
    if ($band) {
        $pdo->prepare("UPDATE wristband_accounts SET customer_id = ?, holder_name = ? WHERE id = ?")
            ->execute([$customerId, $cust['name'], (int)$band['id']]);
    } else {
        $pdo->prepare("INSERT INTO wristband_accounts (keyfob, customer_id, holder_name, balance_cents) VALUES (?, ?, ?, 0)")
            ->execute([$keyfob, $customerId, $cust['name']]);
    }
    $pdo->commit();

    audit((int)$me['user_id'], $me['device_id'], 'customer_assign_fob', 'customer', (string)$customerId,
        ['keyfob' => $keyfob]);

    $acct = $pdo->prepare("SELECT balance_cents, points_balance, active FROM wristband_accounts WHERE keyfob = ? LIMIT 1");
    $acct->execute([$keyfob]);
    $a = $acct->fetch();

    json_out([
        'ok'       => true,
        'customer' => customer_full($cust),
        'account'  => [
            'keyfob'         => $keyfob,
            'balance_cents'  => (int)$a['balance_cents'],
            'points_balance' => (int)$a['points_balance'],
            'active'         => (int)$a['active'] === 1,
        ],
    ]);
} catch (Throwable $e) {
    if ($pdo->inTransaction()) $pdo->rollBack();
    throw $e;
}

<?php
// POST /accounts/topup — add credit to a stored-value wristband (creates it if new).
// Body: { keyfob, amount_cents, holder_name?, note? }
require __DIR__ . '/../_bootstrap.php';
require_method('POST');
$me = require_auth();

$body   = json_in();
$keyfob = trim((string)($body['keyfob'] ?? ''));
$amount = (int)($body['amount_cents'] ?? 0);
$holder = isset($body['holder_name']) ? trim((string)$body['holder_name']) : null;
$note   = isset($body['note']) ? trim((string)$body['note']) : null;

if (!preg_match('/^\d{1,32}$/', $keyfob)) json_err('invalid_keyfob', 400);
if ($amount <= 0)         json_err('amount_must_be_positive', 400);
// Any positive amount is accepted (staff can top up a custom amount). The configured
// denominations are just the quick-tap buttons the app shows.
if ($amount > 1_000_000)  json_err('amount_too_large', 400); // $10,000 cap per top-up
if ($holder === '') $holder = null;

$pdo = db();
try {
    $pdo->beginTransaction();

    // Create the wristband row if it doesn't exist yet (balance starts at 0).
    $ins = $pdo->prepare("INSERT INTO wristband_accounts (keyfob, holder_name, balance_cents) VALUES (?, ?, 0)
        ON DUPLICATE KEY UPDATE id = id");
    $ins->execute([$keyfob, $holder]);

    // Lock the row and read the current balance.
    $sel = $pdo->prepare("SELECT id, balance_cents FROM wristband_accounts WHERE keyfob = ? FOR UPDATE");
    $sel->execute([$keyfob]);
    $acct = $sel->fetch();
    if (!$acct) throw new RuntimeException('account_missing');

    $accountId = (int)$acct['id'];
    $newBalance = (int)$acct['balance_cents'] + $amount;

    // Apply the credit (and set holder name if one was supplied and none stored yet).
    if ($holder !== null) {
        $pdo->prepare("UPDATE wristband_accounts
            SET balance_cents = ?, holder_name = COALESCE(holder_name, ?)
            WHERE id = ?")->execute([$newBalance, $holder, $accountId]);
    } else {
        $pdo->prepare("UPDATE wristband_accounts SET balance_cents = ? WHERE id = ?")
            ->execute([$newBalance, $accountId]);
    }

    // Ledger entry.
    $pdo->prepare("INSERT INTO wristband_ledger
        (account_id, keyfob, type, amount_cents, balance_after_cents, user_id, device_id, note)
        VALUES (?, ?, 'topup', ?, ?, ?, ?, ?)")
        ->execute([$accountId, $keyfob, $amount, $newBalance, (int)$me['user_id'], $me['device_id'], $note]);

    $pdo->commit();

    audit((int)$me['user_id'], $me['device_id'], 'wristband_topup', 'wristband_account', $keyfob,
        ['amount_cents' => $amount, 'balance_after_cents' => $newBalance]);

    // Re-read holder name for the response.
    $h = $pdo->prepare("SELECT holder_name FROM wristband_accounts WHERE id = ?");
    $h->execute([$accountId]);

    json_out([
        'ok'            => true,
        'keyfob'        => $keyfob,
        'holder_name'   => $h->fetchColumn() ?: null,
        'amount_cents'  => $amount,
        'balance_cents' => $newBalance,
    ]);
} catch (Throwable $e) {
    if ($pdo->inTransaction()) $pdo->rollBack();
    throw $e;
}

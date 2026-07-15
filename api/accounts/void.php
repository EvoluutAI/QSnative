<?php
// POST /accounts/void — reverse a band charge, crediting the amount back to the band.
// Body: { keyfob, ledger_id, reason? }  — ledger_id is the wristband_ledger id of the charge.
// Manager/admin only. Idempotent: voiding an already-voided charge is a no-op.
require __DIR__ . '/../_bootstrap.php';
require_method('POST');
$me = require_auth(['manager', 'admin']);

$body     = json_in();
$keyfob   = trim((string)($body['keyfob'] ?? ''));
$ledgerId = (int)($body['ledger_id'] ?? 0);
$reason   = isset($body['reason']) ? trim((string)$body['reason']) : null;

if (!preg_match('/^\d{1,32}$/', $keyfob)) json_err('invalid_keyfob', 400);
if ($ledgerId <= 0) json_err('invalid_ledger_id', 400);
if ($reason === '') $reason = null;

$pdo = db();
try {
    $pdo->beginTransaction();

    // Lock the account first so a concurrent charge/void serialises against us.
    $acctStmt = $pdo->prepare("SELECT id, balance_cents FROM wristband_accounts WHERE keyfob = ? FOR UPDATE");
    $acctStmt->execute([$keyfob]);
    $acct = $acctStmt->fetch();
    if (!$acct) { $pdo->rollBack(); json_err('wristband_not_found', 404); }
    $accountId = (int)$acct['id'];

    // The charge being voided must belong to this band.
    $chg = $pdo->prepare("SELECT id, type, amount_cents, transaction_id
        FROM wristband_ledger WHERE id = ? AND account_id = ? LIMIT 1");
    $chg->execute([$ledgerId, $accountId]);
    $charge = $chg->fetch();
    if (!$charge)                    { $pdo->rollBack(); json_err('charge_not_found', 404); }
    if ($charge['type'] !== 'charge'){ $pdo->rollBack(); json_err('not_a_charge', 400); }

    $txId   = $charge['transaction_id'];
    $amount = abs((int)$charge['amount_cents']);   // charges are stored negative

    // Idempotency: has this charge already been voided? (refund shares the transaction_id)
    if ($txId) {
        $dup = $pdo->prepare("SELECT balance_after_cents FROM wristband_ledger
            WHERE transaction_id = ? AND type = 'refund' LIMIT 1");
        $dup->execute([$txId]);
        if ($row = $dup->fetch()) {
            $pdo->commit();
            $bal = (int)$row['balance_after_cents'];
            json_out(['ok' => true, 'already' => true, 'keyfob' => $keyfob,
                'amount_cents' => $amount, 'balance_cents' => $bal, 'outstanding_cents' => max(0, -$bal)]);
        }
    }

    $newBalance = (int)$acct['balance_cents'] + $amount;

    $pdo->prepare("UPDATE wristband_accounts SET balance_cents = ? WHERE id = ?")
        ->execute([$newBalance, $accountId]);

    $pdo->prepare("INSERT INTO wristband_ledger
        (account_id, keyfob, type, amount_cents, balance_after_cents, user_id, device_id, transaction_id, note)
        VALUES (?, ?, 'refund', ?, ?, ?, ?, ?, ?)")
        ->execute([$accountId, $keyfob, $amount, $newBalance, (int)$me['user_id'], $me['device_id'], $txId,
            $reason ? "void: $reason" : 'void']);

    // Flag the underlying sale as voided, if it synced here.
    if ($txId) {
        $pdo->prepare("UPDATE transactions SET status = 'voided' WHERE id = ?")->execute([$txId]);
    }

    $pdo->commit();

    audit((int)$me['user_id'], $me['device_id'], 'wristband_void', 'wristband_account', $keyfob,
        ['ledger_id' => $ledgerId, 'amount_cents' => $amount, 'balance_after_cents' => $newBalance,
         'transaction_id' => $txId, 'reason' => $reason]);

    json_out([
        'ok'                => true,
        'keyfob'            => $keyfob,
        'amount_cents'      => $amount,
        'balance_cents'     => $newBalance,
        'outstanding_cents' => max(0, -$newBalance),
    ]);
} catch (Throwable $e) {
    if ($pdo->inTransaction()) $pdo->rollBack();
    throw $e;
}

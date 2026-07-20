<?php
// POST /accounts/void — reverse a tag charge, crediting the amount back to the tag.
// Body: { tag_uid, ledger_id, reason? }  — ledger_id is the tag_ledger id of the charge.
// Manager/admin only. Idempotent: voiding an already-voided charge is a no-op.
require __DIR__ . '/../_bootstrap.php';
require_method('POST');
$me = require_auth(['manager', 'admin']);

$body     = json_in();
$tagUid   = trim((string)($body['tag_uid'] ?? ''));
$ledgerId = (int)($body['ledger_id'] ?? 0);
$reason   = isset($body['reason']) ? trim((string)$body['reason']) : null;

if (!preg_match('/^\d{1,32}$/', $tagUid)) json_err('invalid_tag_uid', 400);
if ($ledgerId <= 0) json_err('invalid_ledger_id', 400);
if ($reason === '') $reason = null;

$pdo = db();
try {
    $pdo->beginTransaction();

    // Lock the account first so a concurrent charge/void serialises against us.
    $acctStmt = $pdo->prepare("SELECT id, balance_cents FROM tag_accounts WHERE tag_uid = ? FOR UPDATE");
    $acctStmt->execute([$tagUid]);
    $acct = $acctStmt->fetch();
    if (!$acct) { $pdo->rollBack(); json_err('tag_not_found', 404); }
    $accountId = (int)$acct['id'];

    // The charge being voided must belong to this tag.
    $chg = $pdo->prepare("SELECT id, type, amount_cents, transaction_id
        FROM tag_ledger WHERE id = ? AND account_id = ? LIMIT 1");
    $chg->execute([$ledgerId, $accountId]);
    $charge = $chg->fetch();
    if (!$charge)                    { $pdo->rollBack(); json_err('charge_not_found', 404); }
    if ($charge['type'] !== 'charge'){ $pdo->rollBack(); json_err('not_a_charge', 400); }

    $txId   = $charge['transaction_id'];
    $amount = abs((int)$charge['amount_cents']);   // charges are stored negative

    // Idempotency: has this charge already been voided? (refund shares the transaction_id)
    if ($txId) {
        $dup = $pdo->prepare("SELECT balance_after_cents FROM tag_ledger
            WHERE transaction_id = ? AND type = 'refund' LIMIT 1");
        $dup->execute([$txId]);
        if ($row = $dup->fetch()) {
            $pdo->commit();
            $bal = (int)$row['balance_after_cents'];
            json_out(['ok' => true, 'already' => true, 'tag_uid' => $tagUid,
                'amount_cents' => $amount, 'balance_cents' => $bal, 'outstanding_cents' => max(0, -$bal)]);
        }
    }

    $newBalance = (int)$acct['balance_cents'] + $amount;

    $pdo->prepare("UPDATE tag_accounts SET balance_cents = ? WHERE id = ?")
        ->execute([$newBalance, $accountId]);

    $pdo->prepare("INSERT INTO tag_ledger
        (account_id, tag_uid, type, amount_cents, balance_after_cents, user_id, device_id, transaction_id, note)
        VALUES (?, ?, 'refund', ?, ?, ?, ?, ?, ?)")
        ->execute([$accountId, $tagUid, $amount, $newBalance, (int)$me['user_id'], $me['device_id'], $txId,
            $reason ? "void: $reason" : 'void']);

    // Flag the underlying sale as voided, if it synced here.
    if ($txId) {
        $pdo->prepare("UPDATE transactions SET status = 'voided' WHERE id = ?")->execute([$txId]);
    }

    $pdo->commit();

    audit((int)$me['user_id'], $me['device_id'], 'tag_void', 'tag_account', $tagUid,
        ['ledger_id' => $ledgerId, 'amount_cents' => $amount, 'balance_after_cents' => $newBalance,
         'transaction_id' => $txId, 'reason' => $reason]);

    json_out([
        'ok'                => true,
        'tag_uid'           => $tagUid,
        'amount_cents'      => $amount,
        'balance_cents'     => $newBalance,
        'outstanding_cents' => max(0, -$newBalance),
    ]);
} catch (Throwable $e) {
    if ($pdo->inTransaction()) $pdo->rollBack();
    throw $e;
}

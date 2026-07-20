<?php
// POST /accounts/charge — debit a stored-value tag for a sale.
// Body: { tag_uid, amount_cents, transaction_id, note? }
// A tag may run a tab: the balance can go negative down to tab_limit_cents, and that
// negative amount is the customer's outstanding balance. Business-rule failures
// (no tag / inactive / over the tab limit) return HTTP 200 with {ok:false, error, ...}.
// Idempotent: a repeat with the same transaction_id returns the original result.
require __DIR__ . '/../_bootstrap.php';
require_method('POST');
$me = require_auth();

$body   = json_in();
$tagUid = trim((string)($body['tag_uid'] ?? ''));
$amount = (int)($body['amount_cents'] ?? 0);
$txId   = trim((string)($body['transaction_id'] ?? ''));
$note   = isset($body['note']) ? trim((string)$body['note']) : null;

if (!preg_match('/^\d{1,32}$/', $tagUid)) json_err('invalid_tag_uid', 400);
if ($amount <= 0)  json_err('amount_must_be_positive', 400);
if (!uuid_ok($txId)) json_err('invalid_transaction_id', 400);
if ($note === '') $note = null;

$pdo = db();
try {
    $pdo->beginTransaction();

    // Idempotency: was this exact sale already charged?
    $dup = $pdo->prepare("SELECT tag_uid, amount_cents, balance_after_cents
        FROM tag_ledger WHERE transaction_id = ? AND type = 'charge' LIMIT 1");
    $dup->execute([$txId]);
    if ($row = $dup->fetch()) {
        $pdo->commit();
        $bal = (int)$row['balance_after_cents'];
        json_out([
            'ok'                => true,
            'already'           => true,
            'tag_uid'           => $row['tag_uid'],
            'amount_cents'      => abs((int)$row['amount_cents']),
            'balance_cents'     => $bal,
            'outstanding_cents' => max(0, -$bal),
        ]);
    }

    // Lock the tag row.
    $sel = $pdo->prepare("SELECT id, balance_cents, active FROM tag_accounts WHERE tag_uid = ? FOR UPDATE");
    $sel->execute([$tagUid]);
    $acct = $sel->fetch();

    if (!$acct) {
        $pdo->rollBack();
        json_out(['ok' => false, 'error' => 'tag_not_found', 'tag_uid' => $tagUid, 'balance_cents' => 0]);
    }
    if ((int)$acct['active'] !== 1) {
        $pdo->rollBack();
        json_out(['ok' => false, 'error' => 'tag_inactive', 'tag_uid' => $tagUid,
            'balance_cents' => (int)$acct['balance_cents']]);
    }

    $balance    = (int)$acct['balance_cents'];
    $accountId  = (int)$acct['id'];
    $newBalance = $balance - $amount;

    // A tag may run a tab (go negative) up to the configured limit. Beyond it, decline.
    $limit = tab_limit_cents();
    if ($newBalance < -$limit) {
        $pdo->rollBack();
        json_out(['ok' => false, 'error' => 'tab_limit_reached', 'tag_uid' => $tagUid,
            'balance_cents' => $balance, 'amount_cents' => $amount, 'tab_limit_cents' => $limit]);
    }

    $pdo->prepare("UPDATE tag_accounts SET balance_cents = ? WHERE id = ?")
        ->execute([$newBalance, $accountId]);

    $pdo->prepare("INSERT INTO tag_ledger
        (account_id, tag_uid, type, amount_cents, balance_after_cents, user_id, device_id, transaction_id, note)
        VALUES (?, ?, 'charge', ?, ?, ?, ?, ?, ?)")
        ->execute([$accountId, $tagUid, -$amount, $newBalance, (int)$me['user_id'], $me['device_id'], $txId, $note]);

    $pdo->commit();

    audit((int)$me['user_id'], $me['device_id'], 'tag_charge', 'tag_account', $tagUid,
        ['amount_cents' => $amount, 'balance_after_cents' => $newBalance, 'transaction_id' => $txId]);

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

<?php
// POST /accounts/topup — add credit to a stored-value tag (creates it if new).
// Body: { tag_uid, amount_cents, holder_name?, note? }
require __DIR__ . '/../_bootstrap.php';
require_method('POST');
$me = require_auth();

$body   = json_in();
$tagUid = trim((string)($body['tag_uid'] ?? ''));
$amount = (int)($body['amount_cents'] ?? 0);
$holder = isset($body['holder_name']) ? trim((string)$body['holder_name']) : null;
$note   = isset($body['note']) ? trim((string)$body['note']) : null;

if (!preg_match('/^\d{1,32}$/', $tagUid)) json_err('invalid_tag_uid', 400);
if ($amount <= 0)         json_err('amount_must_be_positive', 400);
// Any positive amount is accepted (staff can top up a custom amount). The configured
// denominations are just the quick-tap buttons the app shows.
if ($amount > 1_000_000)  json_err('amount_too_large', 400); // $10,000 cap per top-up
if ($holder === '') $holder = null;

$pdo = db();
try {
    $pdo->beginTransaction();

    // Create the tag row if it doesn't exist yet (balance starts at 0).
    $ins = $pdo->prepare("INSERT INTO tag_accounts (tag_uid, holder_name, balance_cents) VALUES (?, ?, 0)
        ON DUPLICATE KEY UPDATE id = id");
    $ins->execute([$tagUid, $holder]);

    // Lock the row and read the current balance.
    $sel = $pdo->prepare("SELECT id, balance_cents FROM tag_accounts WHERE tag_uid = ? FOR UPDATE");
    $sel->execute([$tagUid]);
    $acct = $sel->fetch();
    if (!$acct) throw new RuntimeException('account_missing');

    $accountId = (int)$acct['id'];
    $newBalance = (int)$acct['balance_cents'] + $amount;

    // Apply the credit (and set holder name if one was supplied and none stored yet).
    if ($holder !== null) {
        $pdo->prepare("UPDATE tag_accounts
            SET balance_cents = ?, holder_name = COALESCE(holder_name, ?)
            WHERE id = ?")->execute([$newBalance, $holder, $accountId]);
    } else {
        $pdo->prepare("UPDATE tag_accounts SET balance_cents = ? WHERE id = ?")
            ->execute([$newBalance, $accountId]);
    }

    // Ledger entry.
    $pdo->prepare("INSERT INTO tag_ledger
        (account_id, tag_uid, type, amount_cents, balance_after_cents, user_id, device_id, note)
        VALUES (?, ?, 'topup', ?, ?, ?, ?, ?)")
        ->execute([$accountId, $tagUid, $amount, $newBalance, (int)$me['user_id'], $me['device_id'], $note]);

    $pdo->commit();

    audit((int)$me['user_id'], $me['device_id'], 'tag_topup', 'tag_account', $tagUid,
        ['amount_cents' => $amount, 'balance_after_cents' => $newBalance]);

    // Re-read holder name for the response.
    $h = $pdo->prepare("SELECT holder_name FROM tag_accounts WHERE id = ?");
    $h->execute([$accountId]);

    json_out([
        'ok'            => true,
        'tag_uid'       => $tagUid,
        'holder_name'   => $h->fetchColumn() ?: null,
        'amount_cents'  => $amount,
        'balance_cents' => $newBalance,
    ]);
} catch (Throwable $e) {
    if ($pdo->inTransaction()) $pdo->rollBack();
    throw $e;
}

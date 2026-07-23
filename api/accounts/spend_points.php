<?php
// POST /accounts/spend_points — pay for a sale with a tag's loyalty points ("coins").
// Body: { tag_uid, points, transaction_id, total_cents?, note? }
// Gated by points_tender_enabled: with the switch off this 403s, exactly as it did while
// coin payments did not exist, so no device can debit points unless the operator opened the
// gate. Points are a TENDER, not a discount: the sale keeps its full total, this records the
// coins applied and returns their cash value (points * cents_per_point). No transactions row
// is written here — the sale header arrives later via /sync/transactions under the same
// transaction_id, like accounts/charge. Idempotent by transaction_id, so a retried checkout
// never double-spends.
require __DIR__ . '/../_bootstrap.php';
require_method('POST');
$me = require_auth();

if (!points_tender_enabled()) {
    json_err('points_not_spendable', 403, [
        'detail' => 'Paying for items with points is disabled. Points can be redeemed for rewards only.',
    ]);
}

$body   = json_in();
$tagUid = trim((string)($body['tag_uid'] ?? ''));
$points = (int)($body['points'] ?? 0);
$txId   = trim((string)($body['transaction_id'] ?? ''));
$total  = isset($body['total_cents']) ? (int)$body['total_cents'] : null;
$note   = isset($body['note']) ? trim((string)$body['note']) : null;

if (!preg_match('/^\d{1,32}$/', $tagUid)) json_err('invalid_tag_uid', 400);
if ($points <= 0) json_err('points_must_be_positive', 400);
if (!uuid_ok($txId)) json_err('invalid_transaction_id', 400);
if ($total !== null && $total < 0) json_err('invalid_total_cents', 400);
// A spend row joins to neither catalog, so accounts/ledger labels it from the note.
if ($note === null || $note === '') $note = 'Paid with coins';

$rate = cents_per_point();
$pdo  = db();
try {
    $pdo->beginTransaction();

    // Idempotency: were coins already spent against this sale?
    $dup = $pdo->prepare("SELECT tag_uid, points_delta, points_after
        FROM points_ledger WHERE transaction_id = ? AND type = 'spend' LIMIT 1");
    $dup->execute([$txId]);
    if ($row = $dup->fetch()) {
        $pdo->commit();
        $spent = -(int)$row['points_delta'];
        json_out([
            'ok'              => true,
            'already'         => true,
            'tag_uid'         => $row['tag_uid'],
            'points_spent'    => $spent,
            'points_balance'  => (int)$row['points_after'],
            'value_cents'     => $spent * $rate,
            'cents_per_point' => $rate,
            'transaction_id'  => $txId,
        ]);
    }

    // Lock the tag row. Like redeem, spending never creates a tag.
    $sel = $pdo->prepare("SELECT id, points_balance, active FROM tag_accounts WHERE tag_uid = ? FOR UPDATE");
    $sel->execute([$tagUid]);
    $acct = $sel->fetch();
    if (!$acct) {
        $pdo->rollBack();
        json_out(['ok' => false, 'error' => 'tag_not_found', 'tag_uid' => $tagUid, 'points_balance' => 0]);
    }
    if ((int)$acct['active'] !== 1) {
        $pdo->rollBack();
        json_out(['ok' => false, 'error' => 'tag_inactive', 'tag_uid' => $tagUid,
            'points_balance' => (int)$acct['points_balance']]);
    }

    $accountId = (int)$acct['id'];
    $balance   = (int)$acct['points_balance'];
    if ($balance < $points) {
        $pdo->rollBack();
        json_out(['ok' => false, 'error' => 'insufficient_points', 'tag_uid' => $tagUid,
            'points_balance' => $balance, 'points_required' => $points]);
    }

    $valueCents = $points * $rate;

    if ($total !== null) {
        // Round up, so the coins cover the last cent instead of leaving it owed.
        $needed = intdiv($total + $rate - 1, $rate);
        if (!points_partial_enabled() && $valueCents < $total) {
            $pdo->rollBack();
            json_out(['ok' => false, 'error' => 'partial_not_allowed', 'tag_uid' => $tagUid,
                'points_balance' => $balance, 'points_required' => $needed]);
        }
        // One coin fewer would still cover the sale — a mistyped coin count, not a payment.
        if (($points - 1) * $rate >= $total) {
            $pdo->rollBack();
            json_out(['ok' => false, 'error' => 'points_exceed_total', 'tag_uid' => $tagUid,
                'points_required' => $needed]);
        }
    }

    $pointsAfter = $balance - $points;

    $pdo->prepare("UPDATE tag_accounts SET points_balance = ? WHERE id = ?")
        ->execute([$pointsAfter, $accountId]);

    $pdo->prepare("INSERT INTO points_ledger
        (account_id, tag_uid, type, points_delta, points_after, transaction_id, user_id, device_id, note)
        VALUES (?, ?, 'spend', ?, ?, ?, ?, ?, ?)")
        ->execute([$accountId, $tagUid, -$points, $pointsAfter, $txId,
                   (int)$me['user_id'], $me['device_id'], $note]);

    $pdo->commit();

    audit((int)$me['user_id'], $me['device_id'], 'tag_spend_points', 'tag_account', $tagUid,
        ['points' => $points, 'value_cents' => $valueCents, 'points_after' => $pointsAfter,
         'transaction_id' => $txId]);

    json_out([
        'ok'              => true,
        'already'         => false,
        'tag_uid'         => $tagUid,
        'points_spent'    => $points,
        'points_balance'  => $pointsAfter,
        'value_cents'     => $valueCents,
        'cents_per_point' => $rate,
        'transaction_id'  => $txId,
    ]);
} catch (Throwable $e) {
    if ($pdo->inTransaction()) $pdo->rollBack();
    throw $e;
}

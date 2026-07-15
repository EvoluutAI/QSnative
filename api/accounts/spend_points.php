<?php
// POST /accounts/spend_points — spend loyalty points like money toward a sale.
// Body: { keyfob, points, transaction_id, note? }
// Points are a TENDER, not a discount: the sale keeps its full total, this records the
// points applied and returns their cash value (points * cents_per_point). Idempotent by
// transaction_id, so a retried checkout never double-spends.
require __DIR__ . '/../_bootstrap.php';
require_method('POST');
$me = require_auth();

$body   = json_in();
$keyfob = trim((string)($body['keyfob'] ?? ''));
$points = (int)($body['points'] ?? 0);
$txId   = trim((string)($body['transaction_id'] ?? ''));
$note   = isset($body['note']) ? trim((string)$body['note']) : null;

if (!preg_match('/^\d{1,32}$/', $keyfob)) json_err('invalid_keyfob', 400);
if ($points <= 0) json_err('points_must_be_positive', 400);
if (!uuid_ok($txId)) json_err('invalid_transaction_id', 400);
if ($note === '') $note = null;

$rate = cents_per_point();
$pdo  = db();
try {
    $pdo->beginTransaction();

    // Idempotency: were points already spent against this sale?
    $dup = $pdo->prepare("SELECT keyfob, points_delta, points_after
        FROM points_ledger WHERE transaction_id = ? AND type = 'spend' LIMIT 1");
    $dup->execute([$txId]);
    if ($row = $dup->fetch()) {
        $pdo->commit();
        $spent = -(int)$row['points_delta'];
        json_out([
            'ok'             => true,
            'already'        => true,
            'keyfob'         => $row['keyfob'],
            'points_spent'   => $spent,
            'points_balance' => (int)$row['points_after'],
            'value_cents'    => $spent * $rate,
            'transaction_id' => $txId,
        ]);
    }

    // Lock the wristband row.
    $sel = $pdo->prepare("SELECT id, points_balance FROM wristband_accounts WHERE keyfob = ? FOR UPDATE");
    $sel->execute([$keyfob]);
    $acct = $sel->fetch();
    if (!$acct) {
        $pdo->rollBack();
        json_out(['ok' => false, 'error' => 'wristband_not_found', 'keyfob' => $keyfob, 'points_balance' => 0]);
    }

    $accountId = (int)$acct['id'];
    $balance   = (int)$acct['points_balance'];
    if ($balance < $points) {
        $pdo->rollBack();
        json_out(['ok' => false, 'error' => 'insufficient_points', 'keyfob' => $keyfob,
            'points_balance' => $balance]);
    }

    $pointsAfter = $balance - $points;
    $valueCents  = $points * $rate;

    $pdo->prepare("UPDATE wristband_accounts SET points_balance = ? WHERE id = ?")
        ->execute([$pointsAfter, $accountId]);

    $pdo->prepare("INSERT INTO points_ledger
        (account_id, keyfob, type, points_delta, points_after, transaction_id, user_id, device_id, note)
        VALUES (?, ?, 'spend', ?, ?, ?, ?, ?, ?)")
        ->execute([$accountId, $keyfob, -$points, $pointsAfter, $txId,
                   (int)$me['user_id'], $me['device_id'], $note]);

    $pdo->commit();

    audit((int)$me['user_id'], $me['device_id'], 'wristband_spend_points', 'wristband_account', $keyfob,
        ['points' => $points, 'value_cents' => $valueCents, 'transaction_id' => $txId]);

    json_out([
        'ok'             => true,
        'keyfob'         => $keyfob,
        'points_spent'   => $points,
        'points_balance' => $pointsAfter,
        'value_cents'    => $valueCents,
        'transaction_id' => $txId,
    ]);
} catch (Throwable $e) {
    if ($pdo->inTransaction()) $pdo->rollBack();
    throw $e;
}

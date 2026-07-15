<?php
// POST /accounts/earn — award an activity's loyalty points to a wristband (creates it if new).
// Body: { keyfob, activity_id, note? }
// Business-rule failures (unknown/inactive activity) return HTTP 200 with {ok:false, error, ...}.
// v1 is staff-awarded; the endpoint is generic so an unattended activity station can reuse it.
require __DIR__ . '/../_bootstrap.php';
require_method('POST');
$me = require_auth();

$body       = json_in();
$keyfob     = trim((string)($body['keyfob'] ?? ''));
$activityId = (int)($body['activity_id'] ?? 0);
$note       = isset($body['note']) ? trim((string)$body['note']) : null;

if (!preg_match('/^\d{1,32}$/', $keyfob)) json_err('invalid_keyfob', 400);
if ($activityId <= 0) json_err('invalid_activity_id', 400);
if ($note === '') $note = null;

$pdo = db();

// Resolve the activity and its point value.
$act = $pdo->prepare("SELECT id, name, points_value, active FROM activities WHERE id = ?");
$act->execute([$activityId]);
$activity = $act->fetch();
if (!$activity)                        json_out(['ok' => false, 'error' => 'activity_not_found', 'activity_id' => $activityId]);
if ((int)$activity['active'] !== 1)    json_out(['ok' => false, 'error' => 'activity_inactive', 'activity_id' => $activityId]);
$points = (int)$activity['points_value'];

try {
    $pdo->beginTransaction();

    // Create the wristband row if it doesn't exist yet (balances start at 0).
    $pdo->prepare("INSERT INTO wristband_accounts (keyfob) VALUES (?)
        ON DUPLICATE KEY UPDATE id = id")->execute([$keyfob]);

    // Lock the row and read the current points balance.
    $sel = $pdo->prepare("SELECT id, points_balance FROM wristband_accounts WHERE keyfob = ? FOR UPDATE");
    $sel->execute([$keyfob]);
    $acct = $sel->fetch();
    if (!$acct) throw new RuntimeException('account_missing');

    $accountId   = (int)$acct['id'];
    $pointsAfter = (int)$acct['points_balance'] + $points;

    $pdo->prepare("UPDATE wristband_accounts SET points_balance = ? WHERE id = ?")
        ->execute([$pointsAfter, $accountId]);

    $pdo->prepare("INSERT INTO points_ledger
        (account_id, keyfob, type, points_delta, points_after, activity_id, user_id, device_id, note)
        VALUES (?, ?, 'earn', ?, ?, ?, ?, ?, ?)")
        ->execute([$accountId, $keyfob, $points, $pointsAfter, $activityId,
                   (int)$me['user_id'], $me['device_id'], $note]);

    $pdo->commit();

    audit((int)$me['user_id'], $me['device_id'], 'wristband_earn', 'wristband_account', $keyfob,
        ['activity_id' => $activityId, 'points_awarded' => $points, 'points_after' => $pointsAfter]);

    json_out([
        'ok'             => true,
        'keyfob'         => $keyfob,
        'activity_id'    => $activityId,
        'activity_name'  => $activity['name'],
        'points_awarded' => $points,
        'points_balance' => $pointsAfter,
    ]);
} catch (Throwable $e) {
    if ($pdo->inTransaction()) $pdo->rollBack();
    throw $e;
}

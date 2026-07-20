<?php
// POST /accounts/redeem — redeem a reward against a tag's loyalty points.
// Body: { tag_uid, reward_id, note? }
// Business-rule failures (unknown/inactive reward, not enough points, no tag)
// return HTTP 200 with {ok:false, error, ...}. Fulfillment of the reward is manual/staff.
require __DIR__ . '/../_bootstrap.php';
require_method('POST');
$me = require_auth();

$body     = json_in();
$tagUid   = trim((string)($body['tag_uid'] ?? ''));
$rewardId = (int)($body['reward_id'] ?? 0);
$note     = isset($body['note']) ? trim((string)$body['note']) : null;

if (!preg_match('/^\d{1,32}$/', $tagUid)) json_err('invalid_tag_uid', 400);
if ($rewardId <= 0) json_err('invalid_reward_id', 400);
if ($note === '') $note = null;

$pdo = db();

// Resolve the reward and its point cost.
$rw = $pdo->prepare("SELECT id, name, points_cost, active FROM rewards WHERE id = ?");
$rw->execute([$rewardId]);
$reward = $rw->fetch();
if (!$reward)                        json_out(['ok' => false, 'error' => 'reward_not_found', 'reward_id' => $rewardId]);
if ((int)$reward['active'] !== 1)    json_out(['ok' => false, 'error' => 'reward_inactive', 'reward_id' => $rewardId]);
$cost = (int)$reward['points_cost'];

try {
    $pdo->beginTransaction();

    // Lock the tag row. Unlike earn/topup, redeem never creates a tag.
    $sel = $pdo->prepare("SELECT id, points_balance FROM tag_accounts WHERE tag_uid = ? FOR UPDATE");
    $sel->execute([$tagUid]);
    $acct = $sel->fetch();
    if (!$acct) {
        $pdo->rollBack();
        json_out(['ok' => false, 'error' => 'tag_not_found', 'tag_uid' => $tagUid, 'points_balance' => 0]);
    }

    $accountId = (int)$acct['id'];
    $balance   = (int)$acct['points_balance'];
    if ($balance < $cost) {
        $pdo->rollBack();
        json_out(['ok' => false, 'error' => 'insufficient_points', 'tag_uid' => $tagUid,
            'points_balance' => $balance, 'points_cost' => $cost]);
    }

    $pointsAfter = $balance - $cost;

    $pdo->prepare("UPDATE tag_accounts SET points_balance = ? WHERE id = ?")
        ->execute([$pointsAfter, $accountId]);

    $pdo->prepare("INSERT INTO points_ledger
        (account_id, tag_uid, type, points_delta, points_after, reward_id, user_id, device_id, note)
        VALUES (?, ?, 'redeem', ?, ?, ?, ?, ?, ?)")
        ->execute([$accountId, $tagUid, -$cost, $pointsAfter, $rewardId,
                   (int)$me['user_id'], $me['device_id'], $note]);

    $pdo->commit();

    audit((int)$me['user_id'], $me['device_id'], 'tag_redeem', 'tag_account', $tagUid,
        ['reward_id' => $rewardId, 'points_spent' => $cost, 'points_after' => $pointsAfter]);

    json_out([
        'ok'             => true,
        'tag_uid'        => $tagUid,
        'reward_id'      => $rewardId,
        'reward_name'    => $reward['name'],
        'points_spent'   => $cost,
        'points_balance' => $pointsAfter,
    ]);
} catch (Throwable $e) {
    if ($pdo->inTransaction()) $pdo->rollBack();
    throw $e;
}

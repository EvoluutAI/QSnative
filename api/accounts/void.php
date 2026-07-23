<?php
// POST /accounts/void — reverse a sale, crediting the tag back.
// Body: { tag_uid, ledger_id | points_ledger_id, reason? } — ledger_id is the tag_ledger id
// of the charge, points_ledger_id the points_ledger id of the coin spend; send either one
// (ledger_id wins). Both resolve to the sale's transaction_id, and a void reverses every leg
// of that sale — the money charge and any coins spent on it — because a sale paid in coins
// alone has no tag_ledger row to point at, and refunding only the money would burn the coins.
// Manager/admin only. Idempotent per leg: voiding an already-voided sale is a no-op.
require __DIR__ . '/../_bootstrap.php';
require_method('POST');
$me = require_auth(['manager', 'admin']);

$body           = json_in();
$tagUid         = trim((string)($body['tag_uid'] ?? ''));
$ledgerId       = (int)($body['ledger_id'] ?? 0);
$pointsLedgerId = (int)($body['points_ledger_id'] ?? 0);
$reason         = isset($body['reason']) ? trim((string)$body['reason']) : null;

if (!preg_match('/^\d{1,32}$/', $tagUid)) json_err('invalid_tag_uid', 400);
if ($ledgerId <= 0 && $pointsLedgerId <= 0) json_err('invalid_ledger_id', 400);
if ($reason === '') $reason = null;

$pdo = db();
try {
    $pdo->beginTransaction();

    // Lock the account first so a concurrent charge/void serialises against us.
    $acctStmt = $pdo->prepare("SELECT id, balance_cents, points_balance FROM tag_accounts WHERE tag_uid = ? FOR UPDATE");
    $acctStmt->execute([$tagUid]);
    $acct = $acctStmt->fetch();
    if (!$acct) { $pdo->rollBack(); json_err('tag_not_found', 404); }
    $accountId = (int)$acct['id'];

    $charge = null;
    $spend  = null;

    if ($ledgerId > 0) {
        // The charge being voided must belong to this tag.
        $chg = $pdo->prepare("SELECT id, type, amount_cents, transaction_id
            FROM tag_ledger WHERE id = ? AND account_id = ? LIMIT 1");
        $chg->execute([$ledgerId, $accountId]);
        $charge = $chg->fetch();
        if (!$charge)                    { $pdo->rollBack(); json_err('charge_not_found', 404); }
        if ($charge['type'] !== 'charge'){ $pdo->rollBack(); json_err('not_a_charge', 400); }
        $txId = $charge['transaction_id'];
    } else {
        $spd = $pdo->prepare("SELECT id, type, points_delta, transaction_id
            FROM points_ledger WHERE id = ? AND account_id = ? LIMIT 1");
        $spd->execute([$pointsLedgerId, $accountId]);
        $spend = $spd->fetch();
        if (!$spend)                    { $pdo->rollBack(); json_err('charge_not_found', 404); }
        if ($spend['type'] !== 'spend') { $pdo->rollBack(); json_err('not_a_charge', 400); }
        $txId = $spend['transaction_id'];
    }

    // Pick up the sale's other leg. A row with no transaction_id is a standalone adjustment,
    // so it stays single-leg.
    if ($txId && !$charge) {
        $other = $pdo->prepare("SELECT id, type, amount_cents, transaction_id FROM tag_ledger
            WHERE transaction_id = ? AND account_id = ? AND type = 'charge' LIMIT 1");
        $other->execute([$txId, $accountId]);
        $charge = $other->fetch() ?: null;
    }
    if ($txId && !$spend) {
        $other = $pdo->prepare("SELECT id, type, points_delta, transaction_id FROM points_ledger
            WHERE transaction_id = ? AND account_id = ? AND type = 'spend' LIMIT 1");
        $other->execute([$txId, $accountId]);
        $spend = $other->fetch() ?: null;
    }

    $balance  = (int)$acct['balance_cents'];
    $amount   = 0;
    $reversed = false;

    if ($charge) {
        $amount = abs((int)$charge['amount_cents']);   // charges are stored negative

        // Idempotency: has this charge already been voided? (refund shares the transaction_id)
        $done = false;
        if ($txId) {
            $dup = $pdo->prepare("SELECT balance_after_cents FROM tag_ledger
                WHERE transaction_id = ? AND type = 'refund' LIMIT 1");
            $dup->execute([$txId]);
            if ($row = $dup->fetch()) {
                $balance = (int)$row['balance_after_cents'];
                $done    = true;
            }
        }

        if (!$done) {
            $balance += $amount;

            $pdo->prepare("UPDATE tag_accounts SET balance_cents = ? WHERE id = ?")
                ->execute([$balance, $accountId]);

            $pdo->prepare("INSERT INTO tag_ledger
                (account_id, tag_uid, type, amount_cents, balance_after_cents, user_id, device_id, transaction_id, note)
                VALUES (?, ?, 'refund', ?, ?, ?, ?, ?, ?)")
                ->execute([$accountId, $tagUid, $amount, $balance, (int)$me['user_id'], $me['device_id'], $txId,
                    $reason ? "void: $reason" : 'void']);

            $reversed = true;
        }
    }

    $pointsBalance  = (int)$acct['points_balance'];
    $pointsRefunded = 0;

    if ($spend) {
        $pointsRefunded = abs((int)$spend['points_delta']);   // spends are stored negative

        // Same dup check as the money leg — the credit back shares the transaction_id.
        $done = false;
        if ($txId) {
            $dup = $pdo->prepare("SELECT points_after FROM points_ledger
                WHERE transaction_id = ? AND type = 'adjustment' LIMIT 1");
            $dup->execute([$txId]);
            if ($row = $dup->fetch()) {
                $pointsBalance = (int)$row['points_after'];
                $done          = true;
            }
        }

        if (!$done) {
            $pointsBalance += $pointsRefunded;

            $pdo->prepare("UPDATE tag_accounts SET points_balance = ? WHERE id = ?")
                ->execute([$pointsBalance, $accountId]);

            // The points_ledger enum has no 'refund' member, so the credit back rides as an
            // adjustment; the note is what accounts/ledger shows the holder.
            $pdo->prepare("INSERT INTO points_ledger
                (account_id, tag_uid, type, points_delta, points_after, transaction_id, user_id, device_id, note)
                VALUES (?, ?, 'adjustment', ?, ?, ?, ?, ?, ?)")
                ->execute([$accountId, $tagUid, $pointsRefunded, $pointsBalance, $txId,
                    (int)$me['user_id'], $me['device_id'],
                    $reason ? "Coins returned: $reason" : 'Coins returned']);

            $reversed = true;
        }
    }

    // Flag the underlying sale as voided, if it synced here.
    if ($txId) {
        $pdo->prepare("UPDATE transactions SET status = 'voided' WHERE id = ?")->execute([$txId]);
    }

    $pdo->commit();

    audit((int)$me['user_id'], $me['device_id'], 'tag_void', 'tag_account', $tagUid,
        ['ledger_id' => $ledgerId, 'points_ledger_id' => $pointsLedgerId,
         'amount_cents' => $amount, 'balance_after_cents' => $balance,
         'points_refunded' => $pointsRefunded, 'points_after' => $pointsBalance,
         'transaction_id' => $txId, 'reason' => $reason]);

    json_out([
        'ok'                => true,
        'already'           => !$reversed,
        'tag_uid'           => $tagUid,
        'amount_cents'      => $amount,
        'balance_cents'     => $balance,
        'outstanding_cents' => max(0, -$balance),
        'points_refunded'   => $pointsRefunded,
        'points_balance'    => $pointsBalance,
    ]);
} catch (Throwable $e) {
    if ($pdo->inTransaction()) $pdo->rollBack();
    throw $e;
}

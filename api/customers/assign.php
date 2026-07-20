<?php
// POST /customers/assign — link an EXISTING customer to a tag (by tag_uid).
// Body (JSON): { tag_uid, customer_id }
// Business-rule failures return HTTP 200 with {ok:false, error}. A customer may hold only
// ONE active tag. Mirrors admin/customers.php link_tag + the one-tag rule; unlike
// enroll.php it does NOT create a customer.
require __DIR__ . '/../_bootstrap.php';
require_method('POST');
$me = require_auth();   // any signed-in staff

$body       = json_in();
$tagUid     = trim((string)($body['tag_uid'] ?? ''));
$customerId = (int)($body['customer_id'] ?? 0);

if (!preg_match('/^\d{1,32}$/', $tagUid)) json_err('invalid_tag_uid', 400);
if ($customerId <= 0) json_err('invalid_customer_id', 400);

$cust = customer_by_id($customerId);
if (!$cust) json_out(['ok' => false, 'error' => 'customer_not_found']);

$pdo = db();
try {
    $pdo->beginTransaction();

    // Lock the target tag (if a row exists yet).
    $sel = $pdo->prepare("SELECT id, customer_id FROM tag_accounts WHERE tag_uid = ? FOR UPDATE");
    $sel->execute([$tagUid]);
    $tag = $sel->fetch();

    // Already owned by a DIFFERENT customer? (re-linking to the same one is a no-op success)
    if ($tag && (int)$tag['customer_id'] > 0 && (int)$tag['customer_id'] !== $customerId) {
        $pdo->rollBack();
        json_out(['ok' => false, 'error' => 'tag_taken', 'tag_uid' => $tagUid]);
    }

    // One-tag rule: does this customer already hold a DIFFERENT active tag?
    $has = $pdo->prepare("SELECT tag_uid FROM tag_accounts
        WHERE customer_id = ? AND active = 1 AND tag_uid <> ? LIMIT 1");
    $has->execute([$customerId, $tagUid]);
    if ($other = $has->fetch()) {
        $pdo->rollBack();
        json_out(['ok' => false, 'error' => 'customer_already_has_tag',
            'tag_uid' => $tagUid, 'existing_tag_uid' => $other['tag_uid']]);
    }

    // Adopt the existing unowned tag, or create the row.
    if ($tag) {
        $pdo->prepare("UPDATE tag_accounts SET customer_id = ?, holder_name = ? WHERE id = ?")
            ->execute([$customerId, $cust['name'], (int)$tag['id']]);
    } else {
        $pdo->prepare("INSERT INTO tag_accounts (tag_uid, customer_id, holder_name, balance_cents) VALUES (?, ?, ?, 0)")
            ->execute([$tagUid, $customerId, $cust['name']]);
    }
    $pdo->commit();

    audit((int)$me['user_id'], $me['device_id'], 'customer_assign_tag', 'customer', (string)$customerId,
        ['tag_uid' => $tagUid]);

    $acct = $pdo->prepare("SELECT balance_cents, points_balance, active FROM tag_accounts WHERE tag_uid = ? LIMIT 1");
    $acct->execute([$tagUid]);
    $a = $acct->fetch();

    json_out([
        'ok'       => true,
        'customer' => customer_full($cust),
        'account'  => [
            'tag_uid'        => $tagUid,
            'balance_cents'  => (int)$a['balance_cents'],
            'points_balance' => (int)$a['points_balance'],
            'active'         => (int)$a['active'] === 1,
        ],
    ]);
} catch (Throwable $e) {
    if ($pdo->inTransaction()) $pdo->rollBack();
    throw $e;
}

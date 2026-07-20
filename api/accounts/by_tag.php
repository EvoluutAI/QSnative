<?php
// GET /accounts/by_tag?tag_uid=123... — look up a stored-value tag by tag_uid.
require __DIR__ . '/../_bootstrap.php';
require_method('GET');
require_auth();

$tagUid = trim((string)($_GET['tag_uid'] ?? ''));
if (!preg_match('/^\d{1,32}$/', $tagUid)) json_err('invalid_tag_uid', 400);

$stmt = db()->prepare("
    SELECT ca.tag_uid, ca.holder_name, ca.balance_cents, ca.points_balance, ca.active,
           c.id AS c_id, c.name AS c_name, c.photo_url AS c_photo_url
    FROM tag_accounts ca
    LEFT JOIN customers c ON c.id = ca.customer_id
    WHERE ca.tag_uid = ?
    LIMIT 1
");
$stmt->execute([$tagUid]);
$row = $stmt->fetch();

if (!$row) {
    // Not an error — the tag just hasn't been enrolled/topped up yet.
    json_out(['found' => false, 'tag_uid' => $tagUid, 'balance_cents' => 0, 'points_balance' => 0, 'holder_name' => null, 'customer' => null]);
}

json_out([
    'found'         => true,
    'tag_uid'       => $row['tag_uid'],
    'holder_name'   => $row['holder_name'],
    'balance_cents' => (int)$row['balance_cents'],
    'points_balance' => (int)$row['points_balance'],  // loyalty points on the tag
    'outstanding_cents' => max(0, -(int)$row['balance_cents']),  // what the customer owes
    'active'        => (int)$row['active'] === 1,
    // null means the tag exists but nobody has been enrolled against it yet.
    'customer'      => customer_public(['id' => $row['c_id'], 'name' => $row['c_name'], 'photo_url' => $row['c_photo_url']]),
]);

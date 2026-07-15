<?php
// GET /accounts/by_keyfob?keyfob=123... — look up a stored-value wristband by keyfob id.
require __DIR__ . '/../_bootstrap.php';
require_method('GET');
require_auth();

$keyfob = trim((string)($_GET['keyfob'] ?? ''));
if (!preg_match('/^\d{1,32}$/', $keyfob)) json_err('invalid_keyfob', 400);

$stmt = db()->prepare("
    SELECT ca.keyfob, ca.holder_name, ca.balance_cents, ca.points_balance, ca.active,
           c.id AS c_id, c.name AS c_name, c.photo_url AS c_photo_url
    FROM wristband_accounts ca
    LEFT JOIN customers c ON c.id = ca.customer_id
    WHERE ca.keyfob = ?
    LIMIT 1
");
$stmt->execute([$keyfob]);
$row = $stmt->fetch();

if (!$row) {
    // Not an error — the wristband just hasn't been enrolled/topped up yet.
    json_out(['found' => false, 'keyfob' => $keyfob, 'balance_cents' => 0, 'points_balance' => 0, 'holder_name' => null, 'customer' => null]);
}

json_out([
    'found'         => true,
    'keyfob'        => $row['keyfob'],
    'holder_name'   => $row['holder_name'],
    'balance_cents' => (int)$row['balance_cents'],
    'points_balance' => (int)$row['points_balance'],  // loyalty points on the wristband
    'outstanding_cents' => max(0, -(int)$row['balance_cents']),  // what the customer owes
    'active'        => (int)$row['active'] === 1,
    // null means the wristband exists but nobody has been enrolled against it yet.
    'customer'      => customer_public(['id' => $row['c_id'], 'name' => $row['c_name'], 'photo_url' => $row['c_photo_url']]),
]);

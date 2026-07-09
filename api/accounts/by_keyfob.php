<?php
// GET /accounts/by_keyfob?keyfob=123... — look up a stored-value card by keyfob id.
require __DIR__ . '/../_bootstrap.php';
require_method('GET');
require_auth();

$keyfob = trim((string)($_GET['keyfob'] ?? ''));
if (!preg_match('/^\d{1,32}$/', $keyfob)) json_err('invalid_keyfob', 400);

$stmt = db()->prepare("
    SELECT keyfob, holder_name, balance_cents, active
    FROM card_accounts
    WHERE keyfob = ?
    LIMIT 1
");
$stmt->execute([$keyfob]);
$row = $stmt->fetch();

if (!$row) {
    // Not an error — the card just hasn't been enrolled/topped up yet.
    json_out(['found' => false, 'keyfob' => $keyfob, 'balance_cents' => 0, 'holder_name' => null]);
}

json_out([
    'found'         => true,
    'keyfob'        => $row['keyfob'],
    'holder_name'   => $row['holder_name'],
    'balance_cents' => (int)$row['balance_cents'],
    'active'        => (int)$row['active'] === 1,
]);

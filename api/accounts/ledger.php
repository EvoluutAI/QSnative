<?php
// GET /accounts/ledger?keyfob=123 — a wristband's activity statement.
// Returns top-ups, charges and adjustments newest-first. For charges linked to a
// sale, includes the purchased line items so the holder can see what they spent on.
require __DIR__ . '/../_bootstrap.php';
require_method('GET');
require_auth();

$keyfob = trim((string)($_GET['keyfob'] ?? ''));
if (!preg_match('/^\d{1,32}$/', $keyfob)) json_err('invalid_keyfob', 400);
// The app asks for 10 by default and a big batch on "See more". Cap generously.
$limit = min(1000, max(1, (int)($_GET['limit'] ?? 100)));

// Total activity count, so the client knows whether to offer "See more".
$totStmt = db()->prepare("SELECT COUNT(*) FROM wristband_ledger WHERE keyfob = ?");
$totStmt->execute([$keyfob]);
$totalEntries = (int)$totStmt->fetchColumn();

$acct = db()->prepare("
    SELECT ca.holder_name, ca.balance_cents, ca.points_balance,
           c.id AS c_id, c.name AS c_name, c.photo_url AS c_photo_url
    FROM wristband_accounts ca
    LEFT JOIN customers c ON c.id = ca.customer_id
    WHERE ca.keyfob = ?
    LIMIT 1
");
$acct->execute([$keyfob]);
$account = $acct->fetch();

$rows = db()->prepare("
    SELECT id, type, amount_cents, balance_after_cents, transaction_id, note, created_at
    FROM wristband_ledger
    WHERE keyfob = ?
    ORDER BY id DESC
    LIMIT $limit
");
$rows->execute([$keyfob]);
$entries = $rows->fetchAll();

// Pull line items for any charge that links to a sale (single query, grouped in PHP).
$txIds = [];
foreach ($entries as $e) {
    if (!empty($e['transaction_id'])) $txIds[$e['transaction_id']] = true;
}
$itemsByTx = [];
if ($txIds) {
    $ids = array_keys($txIds);
    $ph  = implode(',', array_fill(0, count($ids), '?'));
    $li  = db()->prepare("
        SELECT transaction_id, name_snapshot, qty, line_total_cents
        FROM transaction_items
        WHERE transaction_id IN ($ph)
        ORDER BY id
    ");
    $li->execute($ids);
    foreach ($li->fetchAll() as $row) {
        $itemsByTx[$row['transaction_id']][] = [
            'name'        => $row['name_snapshot'],
            'qty'         => (int)$row['qty'],
            'total_cents' => (int)$row['line_total_cents'],
        ];
    }
}

$out = array_map(function ($e) use ($itemsByTx) {
    return [
        'id'                  => (int)$e['id'],
        'type'                => $e['type'],
        'amount_cents'        => (int)$e['amount_cents'],
        'balance_after_cents' => (int)$e['balance_after_cents'],
        'created_at'          => gmdate('c', strtotime($e['created_at'])),
        'note'                => $e['note'],
        'items'               => $e['transaction_id'] ? ($itemsByTx[$e['transaction_id']] ?? []) : [],
    ];
}, $entries);

$balCents = $account ? (int)$account['balance_cents'] : 0;
json_out([
    'keyfob'        => $keyfob,
    'found'         => (bool)$account,
    'holder_name'   => $account['holder_name'] ?? null,
    'balance_cents' => $balCents,
    'points_balance' => $account ? (int)$account['points_balance'] : 0,  // loyalty points
    'outstanding_cents' => max(0, -$balCents),  // what the customer owes on their band tab
    'total_entries' => $totalEntries,           // full activity count (entries[] may be a slice)
    'customer'      => $account
        ? customer_public(['id' => $account['c_id'], 'name' => $account['c_name'], 'photo_url' => $account['c_photo_url']])
        : null,
    'entries'       => $out,
]);

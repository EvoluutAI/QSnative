<?php
// GET /accounts/ledger?keyfob=123 — a card's activity statement.
// Returns top-ups, charges and adjustments newest-first. For charges linked to a
// sale, includes the purchased line items so the holder can see what they spent on.
require __DIR__ . '/../_bootstrap.php';
require_method('GET');
require_auth();

$keyfob = trim((string)($_GET['keyfob'] ?? ''));
if (!preg_match('/^\d{1,32}$/', $keyfob)) json_err('invalid_keyfob', 400);
$limit = min(200, max(1, (int)($_GET['limit'] ?? 100)));

$acct = db()->prepare("SELECT holder_name, balance_cents FROM card_accounts WHERE keyfob = ? LIMIT 1");
$acct->execute([$keyfob]);
$account = $acct->fetch();

$rows = db()->prepare("
    SELECT id, type, amount_cents, balance_after_cents, transaction_id, note, created_at
    FROM card_ledger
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

json_out([
    'keyfob'        => $keyfob,
    'found'         => (bool)$account,
    'holder_name'   => $account['holder_name'] ?? null,
    'balance_cents' => $account ? (int)$account['balance_cents'] : 0,
    'entries'       => $out,
]);

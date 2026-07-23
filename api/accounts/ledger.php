<?php
// GET /accounts/ledger?tag_uid=123 — a tag's activity statement.
// Returns top-ups, charges and adjustments newest-first. For charges linked to a
// sale, includes the purchased line items so the holder can see what they spent on.
require __DIR__ . '/../_bootstrap.php';
require_method('GET');
require_auth();

$tagUid = trim((string)($_GET['tag_uid'] ?? ''));
if (!preg_match('/^\d{1,32}$/', $tagUid)) json_err('invalid_tag_uid', 400);
// The app asks for 10 by default and a big batch on "See more". Cap generously.
$limit = min(1000, max(1, (int)($_GET['limit'] ?? 100)));

// Total activity count, so the client knows whether to offer "See more".
$totStmt = db()->prepare("SELECT COUNT(*) FROM tag_ledger WHERE tag_uid = ?");
$totStmt->execute([$tagUid]);
$totalEntries = (int)$totStmt->fetchColumn();

$acct = db()->prepare("
    SELECT ca.holder_name, ca.balance_cents, ca.points_balance,
           c.id AS c_id, c.name AS c_name, c.photo_url AS c_photo_url
    FROM tag_accounts ca
    LEFT JOIN customers c ON c.id = ca.customer_id
    WHERE ca.tag_uid = ?
    LIMIT 1
");
$acct->execute([$tagUid]);
$account = $acct->fetch();

$rows = db()->prepare("
    SELECT id, type, amount_cents, balance_after_cents, transaction_id, note, created_at
    FROM tag_ledger
    WHERE tag_uid = ?
    ORDER BY id DESC
    LIMIT $limit
");
$rows->execute([$tagUid]);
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

// Points ledger — the tag's loyalty history (earn / redeem / adjustments), newest-first, with the
// reward/activity name so the app can label each row. Capped independently of the money $limit
// (points histories are short); the app shows these in a collapsible "Points history" list.
$POINTS_CAP = 200;
$pTotStmt = db()->prepare("SELECT COUNT(*) FROM points_ledger WHERE tag_uid = ?");
$pTotStmt->execute([$tagUid]);
$totalPointsEntries = (int)$pTotStmt->fetchColumn();

$pRows = db()->prepare("
    SELECT pl.id, pl.type, pl.points_delta, pl.points_after, pl.created_at, pl.note,
           a.name  AS activity_name,
           rw.name AS reward_name,
           u.name  AS staff
    FROM points_ledger pl
    LEFT JOIN activities a ON a.id  = pl.activity_id
    LEFT JOIN rewards rw   ON rw.id = pl.reward_id
    LEFT JOIN users u      ON u.id  = pl.user_id
    WHERE pl.tag_uid = ?
    ORDER BY pl.id DESC
    LIMIT $POINTS_CAP
");
$pRows->execute([$tagUid]);
$pointsOut = array_map(function ($p) {
    return [
        'id'           => (int)$p['id'],
        'type'         => $p['type'],                                    // earn | redeem | spend | adjustment
        'points_delta' => (int)$p['points_delta'],                      // signed: + earned, − redeemed
        'points_after' => (int)$p['points_after'],
        // A 'spend' row joins to neither catalog, so it labels itself from its note.
        'label'        => $p['activity_name'] ?? $p['reward_name'] ?? $p['note']
                          ?? ($p['type'] === 'spend' ? 'Paid with coins' : null),
        'staff'        => $p['staff'],
        'created_at'   => gmdate('c', strtotime($p['created_at'])),
    ];
}, $pRows->fetchAll());

$balCents = $account ? (int)$account['balance_cents'] : 0;
json_out([
    'tag_uid'       => $tagUid,
    'found'         => (bool)$account,
    'holder_name'   => $account['holder_name'] ?? null,
    'balance_cents' => $balCents,
    'points_balance' => $account ? (int)$account['points_balance'] : 0,  // loyalty points
    'outstanding_cents' => max(0, -$balCents),  // what the customer owes on their tag tab
    'total_entries' => $totalEntries,           // full activity count (entries[] may be a slice)
    'customer'      => $account
        ? customer_public(['id' => $account['c_id'], 'name' => $account['c_name'], 'photo_url' => $account['c_photo_url']])
        : null,
    'entries'       => $out,
    'points_entries'       => $pointsOut,           // loyalty history (earn/redeem/adjust), newest-first
    'total_points_entries' => $totalPointsEntries,  // full count (points_entries[] may be a slice, cap 200)
]);

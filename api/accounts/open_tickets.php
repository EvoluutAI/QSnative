<?php
// GET /accounts/open_tickets — every customer's open ticket (an unpaid, itemized tab).
// An open ticket is a tag whose stored-value balance is negative: outstanding_cents =
// -balance_cents is what the customer owes, capped by the open-ticket cap (tab_limit_cents).
// Mirrors the admin dashboard's outstanding query, newest-activity-first, so the POS
// "Open Tickets" screen and its badge read the same server-side truth as the admin.
// Line-item detail per ticket lives in GET /accounts/ledger (itemized charges).
require __DIR__ . '/../_bootstrap.php';
require_method('GET');
require_auth();   // any signed-in staff — the counter needs this

$rows = db()->query("
    SELECT ta.tag_uid, ta.holder_name, ta.balance_cents, ta.updated_at,
           c.id AS c_id, c.name AS c_name, c.photo_url AS c_photo_url
    FROM tag_accounts ta
    LEFT JOIN customers c ON c.id = ta.customer_id
    WHERE ta.balance_cents < 0
    ORDER BY ta.updated_at DESC
")->fetchAll();

$tickets = array_map(function ($r) {
    $balance = (int)$r['balance_cents'];
    return [
        'tag_uid'           => $r['tag_uid'],
        'customer'          => customer_public([
            'id' => $r['c_id'], 'name' => $r['c_name'], 'photo_url' => $r['c_photo_url'],
        ]),
        'holder_name'       => $r['holder_name'],
        'outstanding_cents' => max(0, -$balance),   // what the customer owes on their open ticket
        'updated_at'        => gmdate('c', strtotime($r['updated_at'])),
    ];
}, $rows);

$total = array_sum(array_column($tickets, 'outstanding_cents'));

json_out([
    'open_tickets'            => $tickets,
    'count'                   => count($tickets),
    'total_outstanding_cents' => (int)$total,
]);

<?php
require __DIR__ . '/../_bootstrap.php';
require_method('GET');
require_auth();

// Cheap change-signal aggregates. Each token is an OPAQUE md5 the client only
// compares for equality. Tables without updated_at use MAX(id) or COUNT as the
// monotonic signal. COALESCE(MAX(...),'') keeps empty tables from nulling a row.
$agg = db()->query("
    SELECT
        (SELECT COALESCE(MAX(updated_at),'') FROM items)               AS items_mx,
        (SELECT COUNT(*) FROM items)                                    AS items_ct,
        (SELECT COALESCE(MAX(updated_at),'') FROM categories)          AS cats_mx,
        (SELECT COUNT(*) FROM categories)                               AS cats_ct,
        (SELECT COALESCE(MAX(updated_at),'') FROM tax_rates)           AS tax_mx,
        (SELECT COUNT(*) FROM tax_rates)                                AS tax_ct,
        (SELECT COALESCE(MAX(updated_at),'') FROM modifier_groups)     AS mg_mx,
        (SELECT COUNT(*) FROM modifier_groups)                          AS mg_ct,
        (SELECT COALESCE(MAX(updated_at),'') FROM modifier_options)    AS mo_mx,
        (SELECT COUNT(*) FROM modifier_options)                         AS mo_ct,
        (SELECT COUNT(*) FROM item_modifier_groups)                     AS img_ct,
        (SELECT COALESCE(MAX(updated_at),'') FROM activities)          AS act_mx,
        (SELECT COUNT(*) FROM activities)                               AS act_ct,
        (SELECT COALESCE(MAX(updated_at),'') FROM rewards)            AS rew_mx,
        (SELECT COUNT(*) FROM rewards)                                  AS rew_ct,
        (SELECT COALESCE(MAX(updated_at),'') FROM settings)          AS set_mx,
        (SELECT COUNT(*) FROM settings)                                 AS set_ct,
        (SELECT COALESCE(MAX(updated_at),'') FROM customers)         AS cust_mx,
        (SELECT COUNT(*) FROM customers)                               AS cust_ct,
        (SELECT COALESCE(MAX(updated_at),'') FROM tag_accounts)       AS tacc_mx,
        (SELECT COUNT(*) FROM tag_accounts)                           AS tacc_ct,
        (SELECT COALESCE(MAX(id),'') FROM tag_ledger)              AS tled_mx,
        (SELECT COALESCE(MAX(id),'') FROM points_ledger)           AS pled_mx,
        (SELECT COALESCE(MAX(updated_at),'') FROM users)          AS usr_mx,
        (SELECT COUNT(*) FROM users)                                 AS usr_ct
")->fetch();

$catalog = md5(implode('|', [
    $agg['items_mx'], $agg['items_ct'],
    $agg['cats_mx'],  $agg['cats_ct'],
    $agg['tax_mx'],   $agg['tax_ct'],
    $agg['mg_mx'],    $agg['mg_ct'],
    $agg['mo_mx'],    $agg['mo_ct'],
    $agg['img_ct'],
    $agg['act_mx'],   $agg['act_ct'],
    $agg['rew_mx'],   $agg['rew_ct'],
    $agg['set_mx'],   $agg['set_ct'],
]));

$customers = md5(implode('|', [$agg['cust_mx'], $agg['cust_ct']]));

$accounts = md5(implode('|', [
    $agg['tacc_mx'], $agg['tacc_ct'],
    $agg['tled_mx'],
    $agg['pled_mx'],
]));

$staff = md5(implode('|', [$agg['usr_mx'], $agg['usr_ct']]));

json_out([
    'server_time' => gmdate('c'),
    'versions'    => [
        'catalog'   => $catalog,
        'customers' => $customers,
        'accounts'  => $accounts,
        'staff'     => $staff,
    ],
]);

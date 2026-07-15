<?php
require __DIR__ . '/../_bootstrap.php';
require_method('GET');

require_auth();

$since = $_GET['since'] ?? null;
$sinceClause = '';
$args = [];
if ($since) {
    $ts = strtotime($since);
    if ($ts === false) json_err('invalid_since', 400);
    $sinceClause = 'WHERE updated_at > ?';
    $args[] = gmdate('Y-m-d H:i:s', $ts);
}

$tax = db()->query("SELECT id, name, rate_bp, inclusive, active, updated_at FROM tax_rates")->fetchAll();
$cat = db()->query("SELECT id, name, sort_order, active, updated_at FROM categories")->fetchAll();

$items = db()->prepare("
    SELECT id, sku, barcode, name, price_cents, tax_rate_id, category_id, image_url,
           quick_add, sort_order, active, updated_at
    FROM items $sinceClause
    ORDER BY category_id, sort_order, name
");
$items->execute($args);
$items = $items->fetchAll();

$mg  = db()->query("SELECT id, name, required, min_select, max_select, updated_at FROM modifier_groups ORDER BY sort_order, name")->fetchAll();
$mo  = db()->query("SELECT id, group_id, name, price_delta_cents, sort_order, active, updated_at FROM modifier_options ORDER BY group_id, sort_order, name")->fetchAll();
$img = db()->query("SELECT item_id, group_id, sort_order FROM item_modifier_groups")->fetchAll();

// Loyalty catalogs: activities (earn) + rewards (redeem).
$activities = db()->query("SELECT id, name, points_value, active, sort_order, updated_at FROM activities ORDER BY sort_order, name")->fetchAll();
$rewards    = db()->query("SELECT id, name, points_cost, active, sort_order, updated_at FROM rewards ORDER BY sort_order, name")->fetchAll();

$settings = db()->query("SELECT k, v FROM settings")->fetchAll();
$flatSettings = [];
foreach ($settings as $s) $flatSettings[$s['k']] = $s['v'];

json_out([
    'server_time'      => gmdate('c'),
    'settings'         => $flatSettings,
    'tax_rates'        => $tax,
    'categories'       => $cat,
    'items'            => $items,
    'modifier_groups'  => $mg,
    'modifier_options' => $mo,
    'item_modifier_groups' => $img,
    'activities'       => $activities,
    'rewards'          => $rewards,
]);

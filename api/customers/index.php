<?php
// GET /customers?q= — list active customers for the "Assign to Customer" picker.
// Returns id, name, phone, and has_tag (whether they already hold an active tag,
// so the app can skip/disable customers who can't take another tag).
require __DIR__ . '/../_bootstrap.php';
require_method('GET');
require_auth();   // any signed-in staff — the counter needs this

$q = trim((string)($_GET['q'] ?? ''));

$sql = "
    SELECT c.id, c.name, c.phone,
           EXISTS(SELECT 1 FROM tag_accounts w WHERE w.customer_id = c.id AND w.active = 1) AS has_tag
    FROM customers c
    WHERE c.active = 1
";
$args = [];
if ($q !== '') {
    $sql .= " AND (c.name LIKE ? OR c.email LIKE ? OR c.phone LIKE ?)";
    $like = '%' . $q . '%';
    $args = [$like, $like, $like];
}
$sql .= " ORDER BY c.name LIMIT 500";

$stmt = db()->prepare($sql);
$stmt->execute($args);

$rows = array_map(function ($r) {
    return [
        'id'       => (int)$r['id'],
        'name'     => $r['name'],
        'phone'    => $r['phone'],
        'has_tag' => (int)$r['has_tag'] === 1,
    ];
}, $stmt->fetchAll());

json_out(['customers' => $rows]);

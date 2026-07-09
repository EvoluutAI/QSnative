<?php
require __DIR__ . '/_admin_bootstrap.php';
header('Content-Type: application/json');

if ($_SERVER['REQUEST_METHOD'] !== 'POST') {
    http_response_code(405);
    echo json_encode(['error' => 'method_not_allowed']);
    exit;
}

$me = admin_user();
if (!$me || !in_array($me['role'], ['manager','admin'], true)) {
    http_response_code(403);
    echo json_encode(['error' => 'forbidden']);
    exit;
}

require_csrf();

$catId = (int)($_POST['cat_id'] ?? 0);
if ($catId <= 0) {
    http_response_code(400);
    echo json_encode(['error' => 'missing_cat_id']);
    exit;
}

$order = $_POST['order'] ?? [];
if (!is_array($order) || empty($order)) {
    http_response_code(400);
    echo json_encode(['error' => 'no_order']);
    exit;
}

$ids = array_values(array_map('intval', $order));
$ids = array_filter($ids, fn($x) => $x > 0);

// Ensure all submitted IDs belong to the requested category — reject otherwise.
$placeholders = implode(',', array_fill(0, count($ids), '?'));
$check = db()->prepare("SELECT COUNT(*) FROM items WHERE id IN ($placeholders) AND category_id = ?");
$check->execute([...$ids, $catId]);
$matchCount = (int)$check->fetchColumn();
if ($matchCount !== count($ids)) {
    http_response_code(400);
    echo json_encode(['error' => 'cat_mismatch', 'expected' => count($ids), 'matched' => $matchCount]);
    exit;
}

try {
    $pdo = db();
    $pdo->beginTransaction();
    $stmt = $pdo->prepare("UPDATE items SET sort_order = ? WHERE id = ? AND category_id = ?");
    foreach ($ids as $i => $id) {
        $stmt->execute([($i + 1) * 10, $id, $catId]);
    }
    $pdo->commit();
    echo json_encode(['ok' => true, 'count' => count($ids)]);
} catch (Throwable $e) {
    if ($pdo->inTransaction()) $pdo->rollBack();
    http_response_code(500);
    echo json_encode(['error' => 'server_error', 'detail' => $e->getMessage()]);
}

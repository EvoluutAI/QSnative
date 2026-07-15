<?php
// Persist a drag-reordered Modifier Groups list. Mirrors categories_reorder.php.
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

$order = $_POST['order'] ?? [];
if (!is_array($order) || empty($order)) {
    http_response_code(400);
    echo json_encode(['error' => 'no_order']);
    exit;
}

try {
    $pdo = db();
    $pdo->beginTransaction();
    $stmt = $pdo->prepare("UPDATE modifier_groups SET sort_order = ? WHERE id = ?");
    foreach (array_values($order) as $i => $id) {
        $stmt->execute([($i + 1) * 10, (int)$id]);
    }
    $pdo->commit();
    echo json_encode(['ok' => true, 'count' => count($order)]);
} catch (Throwable $e) {
    if ($pdo->inTransaction()) $pdo->rollBack();
    http_response_code(500);
    echo json_encode(['error' => 'server_error', 'detail' => $e->getMessage()]);
}

<?php
// Persist a drag-reordered Modifier Options list within one group.
// Mirrors items_reorder.php (per-group ordering, context = group_id).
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

$groupId = (int)($_POST['group_id'] ?? 0);
if ($groupId <= 0) {
    http_response_code(400);
    echo json_encode(['error' => 'missing_group_id']);
    exit;
}

$order = $_POST['order'] ?? [];
if (!is_array($order) || empty($order)) {
    http_response_code(400);
    echo json_encode(['error' => 'no_order']);
    exit;
}

$ids = array_values(array_filter(array_map('intval', $order), fn($x) => $x > 0));
if (empty($ids)) {
    http_response_code(400);
    echo json_encode(['error' => 'no_order']);
    exit;
}

// Ensure every submitted option belongs to the requested group — reject otherwise.
$placeholders = implode(',', array_fill(0, count($ids), '?'));
$check = db()->prepare("SELECT COUNT(*) FROM modifier_options WHERE id IN ($placeholders) AND group_id = ?");
$check->execute([...$ids, $groupId]);
if ((int)$check->fetchColumn() !== count($ids)) {
    http_response_code(400);
    echo json_encode(['error' => 'group_mismatch']);
    exit;
}

try {
    $pdo = db();
    $pdo->beginTransaction();
    $stmt = $pdo->prepare("UPDATE modifier_options SET sort_order = ? WHERE id = ? AND group_id = ?");
    foreach ($ids as $i => $id) {
        $stmt->execute([($i + 1) * 10, $id, $groupId]);
    }
    $pdo->commit();
    echo json_encode(['ok' => true, 'count' => count($ids)]);
} catch (Throwable $e) {
    if ($pdo->inTransaction()) $pdo->rollBack();
    http_response_code(500);
    echo json_encode(['error' => 'server_error', 'detail' => $e->getMessage()]);
}

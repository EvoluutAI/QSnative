<?php
// Image upload handler for item_edit.php (multipart form posts route through here is optional —
// item_edit.php currently handles the upload directly. This endpoint is kept for AJAX uploads
// in future. For now, it's a thin helper exposed for completeness.)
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

$f = $_FILES['image'] ?? null;
if (!upload_present($f)) {
    http_response_code(400);
    echo json_encode(['error' => 'no_file']);
    exit;
}

try {
    $url = save_uploaded_image($f, 'items', (string)($_POST['slug'] ?? 'item'));
} catch (Throwable $e) {
    http_response_code(400);
    echo json_encode(['error' => 'upload_failed', 'detail' => $e->getMessage()]);
    exit;
}

echo json_encode(['ok' => true, 'url' => $url]);

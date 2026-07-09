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
if (!$f || ($f['error'] ?? UPLOAD_ERR_NO_FILE) !== UPLOAD_ERR_OK) {
    http_response_code(400);
    echo json_encode(['error' => 'no_file']);
    exit;
}

$max = 5 * 1024 * 1024;
if ($f['size'] > $max) {
    http_response_code(413);
    echo json_encode(['error' => 'too_large']);
    exit;
}

$allowed = ['image/jpeg' => 'jpg', 'image/png' => 'png', 'image/webp' => 'webp', 'image/gif' => 'gif'];
$mime = mime_content_type($f['tmp_name']) ?: $f['type'];
if (!isset($allowed[$mime])) {
    http_response_code(415);
    echo json_encode(['error' => 'bad_type', 'mime' => $mime]);
    exit;
}

$ext = $allowed[$mime];
$dir = __DIR__ . '/uploads/items';
if (!is_dir($dir)) {
    if (!@mkdir($dir, 0777, true) && !is_dir($dir)) {
        http_response_code(500);
        echo json_encode(['error' => 'mkdir_failed', 'dir' => $dir]);
        exit;
    }
    @chmod($dir, 0777);
}
if (!is_writable($dir)) {
    http_response_code(500);
    echo json_encode([
        'error' => 'not_writable',
        'dir'   => $dir,
        'hint'  => 'On macOS XAMPP, run: chmod 777 ' . $dir,
    ]);
    exit;
}

$slug  = strtolower(preg_replace('/[^a-z0-9]+/i', '-', (string)($_POST['slug'] ?? 'item')));
$slug  = trim($slug, '-') ?: 'item';
$name  = $slug . '-' . substr(bin2hex(random_bytes(6)), 0, 8) . '.' . $ext;
$dest  = $dir . '/' . $name;

if (!@move_uploaded_file($f['tmp_name'], $dest)) {
    $e = error_get_last();
    http_response_code(500);
    echo json_encode(['error' => 'move_failed', 'detail' => $e['message'] ?? null, 'dest' => $dest]);
    exit;
}
@chmod($dest, 0644);

$url = 'uploads/items/' . $name;
echo json_encode(['ok' => true, 'url' => $url]);

<?php
// Shared bootstrap: config, DB, JSON helpers, auth.
declare(strict_types=1);

mb_internal_encoding('UTF-8');
date_default_timezone_set('UTC');

$CFG = require __DIR__ . '/_config.php';
require_once __DIR__ . '/_uploads.php';
require_once __DIR__ . '/_customers.php';
require_once __DIR__ . '/_settings.php';

// ---------- CORS (dev) ----------
header('Access-Control-Allow-Origin: ' . $CFG['cors_allow_origin']);
header('Access-Control-Allow-Headers: Authorization, Content-Type');
header('Access-Control-Allow-Methods: GET, POST, OPTIONS');
header('Content-Type: application/json; charset=utf-8');
if (($_SERVER['REQUEST_METHOD'] ?? '') === 'OPTIONS') { http_response_code(204); exit; }

// ---------- DB ----------
function db(): PDO {
    static $pdo = null;
    if ($pdo) return $pdo;
    global $CFG;
    $d = $CFG['db'];
    $dsn = "mysql:host={$d['host']};port={$d['port']};dbname={$d['name']};charset={$d['charset']}";
    $pdo = new PDO($dsn, $d['user'], $d['pass'], [
        PDO::ATTR_ERRMODE            => PDO::ERRMODE_EXCEPTION,
        PDO::ATTR_DEFAULT_FETCH_MODE => PDO::FETCH_ASSOC,
        PDO::ATTR_EMULATE_PREPARES   => false,
    ]);
    return $pdo;
}

// ---------- JSON helpers ----------
function json_out($data, int $status = 200): void {
    http_response_code($status);
    echo json_encode($data, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
    exit;
}
function json_err(string $msg, int $status = 400, array $extra = []): void {
    json_out(['error' => $msg] + $extra, $status);
}
function json_in(): array {
    $raw = file_get_contents('php://input') ?: '';
    if ($raw === '') return [];
    $j = json_decode($raw, true);
    if (!is_array($j)) json_err('invalid_json', 400);
    return $j;
}
function require_method(string $method): void {
    if (($_SERVER['REQUEST_METHOD'] ?? '') !== strtoupper($method)) {
        json_err('method_not_allowed', 405);
    }
}

// ---------- Auth ----------
function bearer_token(): ?string {
    $h = $_SERVER['HTTP_AUTHORIZATION'] ?? $_SERVER['REDIRECT_HTTP_AUTHORIZATION'] ?? '';
    if (preg_match('/Bearer\s+([A-Za-z0-9]+)/', $h, $m)) return $m[1];
    return null;
}
function require_auth(array $roles = []): array {
    $tok = bearer_token();
    if (!$tok) json_err('unauthorized', 401);
    $row = db()->prepare("
        SELECT t.token, t.user_id, t.device_id, t.expires_at, u.role, u.name, u.active
        FROM auth_tokens t
        JOIN users u ON u.id = t.user_id
        WHERE t.token = ? AND t.revoked_at IS NULL AND t.expires_at > NOW()
        LIMIT 1
    ");
    $row->execute([$tok]);
    $r = $row->fetch();
    if (!$r || (int)$r['active'] !== 1) json_err('unauthorized', 401);
    if ($roles && !in_array($r['role'], $roles, true)) json_err('forbidden', 403);
    return $r;
}

// ---------- Misc ----------
function uuid_ok(string $s): bool {
    return (bool)preg_match('/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i', $s);
}
function audit(?int $userId, ?string $deviceId, string $action, ?string $entityType, ?string $entityId, array $details = []): void {
    $stmt = db()->prepare("
        INSERT INTO audit_log (user_id, device_id, action, entity_type, entity_id, details_json)
        VALUES (?, ?, ?, ?, ?, ?)
    ");
    $stmt->execute([$userId, $deviceId, $action, $entityType, $entityId, json_encode($details, JSON_UNESCAPED_UNICODE)]);
}

// ---------- Global error handler ----------
set_exception_handler(function (Throwable $e) {
    error_log('[api] ' . $e->getMessage() . ' @ ' . $e->getFile() . ':' . $e->getLine());
    json_err('server_error', 500, ['detail' => $e->getMessage()]);
});

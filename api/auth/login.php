<?php
require __DIR__ . '/../_bootstrap.php';
require_method('POST');

global $CFG;
$body = json_in();

$pin       = (string)($body['pin']        ?? '');
$deviceId  = (string)($body['device_id']  ?? '');
$deviceNm  = (string)($body['device_name']?? 'Unnamed');
$platform  = (string)($body['platform']   ?? 'android');
$appVer    = (string)($body['app_version']?? '');

if (!preg_match('/^\d{4,8}$/', $pin))   json_err('invalid_pin_format', 400);
if (!uuid_ok($deviceId))                json_err('invalid_device_id', 400);
if (!in_array($platform, ['android','ios'], true)) json_err('invalid_platform', 400);

// Find an active user whose PIN matches.
// (Small staff list; linear scan is fine.)
$users = db()->query("SELECT id, name, pin_hash, role FROM users WHERE active = 1")->fetchAll();
$user = null;
foreach ($users as $u) {
    if (password_verify($pin, $u['pin_hash'])) { $user = $u; break; }
}
if (!$user) {
    // Tiny throttle so brute force is annoying.
    usleep(500_000);
    json_err('invalid_pin', 401);
}

// Upsert device
$stmt = db()->prepare("
    INSERT INTO devices (id, name, platform, app_version, last_seen_at)
    VALUES (?, ?, ?, ?, NOW())
    ON DUPLICATE KEY UPDATE
        name = VALUES(name),
        platform = VALUES(platform),
        app_version = VALUES(app_version),
        last_seen_at = NOW()
");
$stmt->execute([$deviceId, $deviceNm, $platform, $appVer ?: null]);

// Issue token
$token   = bin2hex(random_bytes(32));
$expires = gmdate('Y-m-d H:i:s', time() + (int)$CFG['token_ttl_seconds']);
$stmt = db()->prepare("
    INSERT INTO auth_tokens (token, user_id, device_id, expires_at)
    VALUES (?, ?, ?, ?)
");
$stmt->execute([$token, $user['id'], $deviceId, $expires]);

audit((int)$user['id'], $deviceId, 'login', 'user', (string)$user['id'], ['platform' => $platform]);

json_out([
    'token'      => $token,
    'expires_at' => $expires . 'Z',
    'user'       => ['id' => (int)$user['id'], 'name' => $user['name'], 'role' => $user['role']],
]);

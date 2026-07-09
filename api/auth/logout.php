<?php
require __DIR__ . '/../_bootstrap.php';
require_method('POST');

$me = require_auth();
$stmt = db()->prepare("UPDATE auth_tokens SET revoked_at = NOW() WHERE token = ?");
$stmt->execute([$me['token']]);
audit((int)$me['user_id'], $me['device_id'], 'logout', 'user', (string)$me['user_id']);
json_out(['ok' => true]);

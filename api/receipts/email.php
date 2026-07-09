<?php
require __DIR__ . '/../_bootstrap.php';
require_method('POST');

$me = require_auth();
$body = json_in();
$txId  = (string)($body['transaction_id'] ?? '');
$email = (string)($body['email']          ?? '');

if (!uuid_ok($txId))                          json_err('invalid_transaction_id', 400);
if (!filter_var($email, FILTER_VALIDATE_EMAIL)) json_err('invalid_email', 400);

$row = db()->prepare("SELECT id, total_cents FROM transactions WHERE id = ?");
$row->execute([$txId]);
if (!$row->fetch()) json_err('not_found', 404);

$stmt = db()->prepare("UPDATE transactions SET receipt_email = ? WHERE id = ?");
$stmt->execute([$email, $txId]);

// TODO: actually send email (PHPMailer / Mailgun / SES) — stubbed for MVP.
audit((int)$me['user_id'], $me['device_id'], 'receipt_email', 'transaction', $txId, ['email' => $email]);

json_out(['ok' => true, 'queued' => true]);

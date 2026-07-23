<?php
require __DIR__ . '/../_bootstrap.php';

$method = $_SERVER['REQUEST_METHOD'] ?? 'GET';

// GET: pull transactions for this device since timestamp (for cross-device sync)
if ($method === 'GET') {
    $me = require_auth();
    $since = $_GET['since'] ?? null;
    $args = [];
    $where = '';
    if ($since) {
        $ts = strtotime($since);
        if ($ts === false) json_err('invalid_since', 400);
        $where = 'WHERE synced_at > ?';
        $args[] = gmdate('Y-m-d H:i:s', $ts);
    }
    $rows = db()->prepare("
        SELECT id, device_id, user_id, status, payment_type,
               subtotal_cents, discount_cents, tax_cents, tip_cents, total_cents,
               cash_received_cents, cash_change_cents,
               points_spent, points_value_cents,
               receipt_email, receipt_phone, notes,
               client_created_at, synced_at
        FROM transactions $where
        ORDER BY synced_at DESC
        LIMIT 500
    ");
    $rows->execute($args);
    json_out(['transactions' => $rows->fetchAll(), 'server_time' => gmdate('c')]);
}

// POST: upload offline-recorded transactions (idempotent upsert by client UUID)
require_method('POST');
$me = require_auth();
$body = json_in();
$txs = $body['transactions'] ?? null;
if (!is_array($txs)) json_err('missing_transactions', 400);
if (count($txs) > 200) json_err('batch_too_large', 413);

$accepted = [];
$rejected = [];

// payment_type is an enum, and MySQL outside strict mode stores an unknown member as ''
// rather than failing — a typo would sync as a sale with no tender at all.
$PAYMENT_TYPES = ['cash', 'split', 'other', 'rfid', 'points'];

$pdo = db();
foreach ($txs as $tx) {
    try {
        $id      = (string)($tx['id'] ?? '');
        $devId   = (string)($tx['device_id'] ?? $me['device_id']);
        $payType = (string)($tx['payment_type'] ?? 'cash');
        $items   = $tx['items'] ?? [];

        if (!uuid_ok($id))      throw new RuntimeException('invalid_id');
        if (!uuid_ok($devId))   throw new RuntimeException('invalid_device_id');
        if (!in_array($payType, $PAYMENT_TYPES, true)) throw new RuntimeException('invalid_payment_type');
        if (!is_array($items) || !$items) throw new RuntimeException('no_items');

        $clientCreated = $tx['client_created_at'] ?? null;
        $clientCreated = $clientCreated ? gmdate('Y-m-d H:i:s', strtotime($clientCreated)) : gmdate('Y-m-d H:i:s');

        $pdo->beginTransaction();

        // Upsert header. ON DUPLICATE preserves original synced_at semantics.
        $stmt = $pdo->prepare("
            INSERT INTO transactions (
                id, device_id, user_id, customer_id, status, payment_type,
                subtotal_cents, discount_cents, tax_cents, tip_cents, total_cents,
                cash_received_cents, cash_change_cents,
                points_spent, points_value_cents,
                receipt_email, receipt_phone, notes,
                client_created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON DUPLICATE KEY UPDATE id = id  -- no-op; row already exists
        ");
        $stmt->execute([
            $id,
            $devId,
            (int)($tx['user_id']            ?? $me['user_id']),
            isset($tx['customer_id']) ? (int)$tx['customer_id'] : null,
            (string)($tx['status']          ?? 'paid'),
            $payType,
            (int)   ($tx['subtotal_cents']  ?? 0),
            (int)   ($tx['discount_cents']  ?? 0),
            (int)   ($tx['tax_cents']       ?? 0),
            (int)   ($tx['tip_cents']       ?? 0),
            (int)   ($tx['total_cents']     ?? 0),
            isset($tx['cash_received_cents']) ? (int)$tx['cash_received_cents'] : null,
            isset($tx['cash_change_cents'])   ? (int)$tx['cash_change_cents']   : null,
            isset($tx['points_spent'])        ? (int)$tx['points_spent']        : null,
            isset($tx['points_value_cents'])  ? (int)$tx['points_value_cents']  : null,
            $tx['receipt_email']         ?? null,
            $tx['receipt_phone']         ?? null,
            $tx['notes']                 ?? null,
            $clientCreated,
        ]);

        // Insert items only if header was newly inserted (rowCount = 1).
        // If duplicate (rowCount = 2 because of upsert no-op), skip — already synced.
        if ($stmt->rowCount() === 1) {
            $li = $pdo->prepare("
                INSERT INTO transaction_items (
                    id, transaction_id, item_id, name_snapshot, qty,
                    unit_price_cents, line_discount_cents, line_tax_cents, line_total_cents,
                    modifiers_json
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ");
            foreach ($items as $row) {
                $rid = (string)($row['id'] ?? '');
                if (!uuid_ok($rid)) throw new RuntimeException('invalid_item_id');
                $li->execute([
                    $rid,
                    $id,
                    isset($row['item_id']) ? (int)$row['item_id'] : null,
                    (string)($row['name_snapshot'] ?? ''),
                    (int)   ($row['qty']           ?? 1),
                    (int)   ($row['unit_price_cents']    ?? 0),
                    (int)   ($row['line_discount_cents'] ?? 0),
                    (int)   ($row['line_tax_cents']      ?? 0),
                    (int)   ($row['line_total_cents']    ?? 0),
                    isset($row['modifiers']) ? json_encode($row['modifiers'], JSON_UNESCAPED_UNICODE) : null,
                ]);
            }
        }

        $pdo->commit();
        $accepted[] = $id;
    } catch (Throwable $e) {
        if ($pdo->inTransaction()) $pdo->rollBack();
        $rejected[] = ['id' => $tx['id'] ?? null, 'reason' => $e->getMessage()];
    }
}

// Touch device sync time
$stmt = $pdo->prepare("UPDATE devices SET last_sync_at = NOW(), last_seen_at = NOW() WHERE id = ?");
$stmt->execute([$me['device_id']]);

json_out(['accepted' => $accepted, 'rejected' => $rejected, 'server_time' => gmdate('c')]);

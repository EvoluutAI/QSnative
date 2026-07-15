<?php
// POST /customers/update — edit a profile. Managers and admins only.
// multipart/form-data: { customer_id, name, email?, phone?, photo? }
// Omitting `photo` keeps the current one.
require __DIR__ . '/../_bootstrap.php';
require_method('POST');
$me = require_auth(['manager', 'admin']);

$customerId = (int)($_POST['customer_id'] ?? 0);
if ($customerId <= 0) json_err('invalid_customer_id', 400);

[$name, $email, $phone] = customer_fields_in($_POST);

$current = customer_by_id($customerId);
if (!$current) json_err('customer_not_found', 404);

$contactable = bool_flag($_POST['contactable'] ?? null, (int)$current['contactable'] === 1);

$photo    = $_FILES['photo'] ?? null;
$photoUrl = $current['photo_url'];
$oldPhoto = null;

if (upload_present($photo)) {
    try {
        $photoUrl = save_uploaded_image($photo, 'customers', $name);
    } catch (Throwable $e) {
        json_err('photo_rejected', 400, ['detail' => $e->getMessage()]);
    }
    $oldPhoto = $current['photo_url'];
}

$pdo = db();
try {
    $pdo->beginTransaction();

    $pdo->prepare("UPDATE customers SET name = ?, email = ?, phone = ?, photo_url = ?, contactable = ? WHERE id = ?")
        ->execute([$name, $email, $phone, $photoUrl, $contactable, $customerId]);

    // holder_name is a denormalized mirror — keep every linked fob in step.
    $pdo->prepare("UPDATE wristband_accounts SET holder_name = ? WHERE customer_id = ?")
        ->execute([$name, $customerId]);

    $pdo->commit();
} catch (Throwable $e) {
    if ($pdo->inTransaction()) $pdo->rollBack();
    if ($oldPhoto !== null) delete_uploaded_image($photoUrl); // drop the photo we just wrote
    throw $e;
}

// Only now is the old file genuinely superseded.
if ($oldPhoto !== null) delete_uploaded_image($oldPhoto);

audit((int)$me['user_id'], $me['device_id'], 'customer_update', 'customer', (string)$customerId,
    ['name' => $name, 'photo_replaced' => $oldPhoto !== null]);

json_out([
    'ok'       => true,
    'customer' => customer_full([
        'id' => $customerId, 'name' => $name, 'email' => $email,
        'phone' => $phone, 'photo_url' => $photoUrl, 'active' => $current['active'],
        'contactable' => $contactable,
    ]),
]);

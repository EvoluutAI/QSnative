<?php
// POST /customers/enroll — create a customer profile and bind it to a keyfob.
// multipart/form-data: { keyfob, name, email?, phone?, photo }
//
// A wristband row may already exist for this keyfob (created by an older top-up)
// with no profile attached; that row is adopted and its balance preserved.
require __DIR__ . '/../_bootstrap.php';
require_method('POST');
$me = require_auth();

$keyfob = trim((string)($_POST['keyfob'] ?? ''));
if (!preg_match('/^\d{1,32}$/', $keyfob)) json_err('invalid_keyfob', 400);

[$name, $email, $phone] = customer_fields_in($_POST);
$contactable = bool_flag($_POST['contactable'] ?? null, true);  // opt-in, defaults on at the counter

$photo = $_FILES['photo'] ?? null;
if (!upload_present($photo)) json_err('photo_required', 400);

// Cheap pre-check so the common "already enrolled" case never writes a file.
$pre = db()->prepare("
    SELECT c.id, c.name, c.email, c.phone, c.photo_url, c.active
    FROM wristband_accounts ca
    JOIN customers c ON c.id = ca.customer_id
    WHERE ca.keyfob = ?
    LIMIT 1
");
$pre->execute([$keyfob]);
if ($existing = $pre->fetch()) {
    json_err('already_enrolled', 409, ['customer' => customer_full($existing)]);
}

// The filesystem isn't transactional — write the photo first, roll it back by hand.
try {
    $photoUrl = save_uploaded_image($photo, 'customers', $name);
} catch (Throwable $e) {
    json_err('photo_rejected', 400, ['detail' => $e->getMessage()]);
}

$pdo = db();
try {
    $pdo->beginTransaction();

    // Lock the wristband row if it exists, so a concurrent enroll can't slip past the pre-check.
    $sel = $pdo->prepare("SELECT id, customer_id FROM wristband_accounts WHERE keyfob = ? FOR UPDATE");
    $sel->execute([$keyfob]);
    $wristband = $sel->fetch();

    if ($wristband && $wristband['customer_id'] !== null) {
        $pdo->rollBack();
        delete_uploaded_image($photoUrl);
        $c = customer_by_id((int)$wristband['customer_id']);
        json_err('already_enrolled', 409, ['customer' => $c ? customer_full($c) : null]);
    }

    $pdo->prepare("INSERT INTO customers (name, email, phone, photo_url, active, contactable) VALUES (?, ?, ?, ?, 1, ?)")
        ->execute([$name, $email, $phone, $photoUrl, $contactable]);
    $customerId = (int)$pdo->lastInsertId();

    if ($wristband) {
        // Adopt the existing wristband — balance and ledger history stay put.
        $pdo->prepare("UPDATE wristband_accounts SET customer_id = ?, holder_name = ? WHERE id = ?")
            ->execute([$customerId, $name, (int)$wristband['id']]);
    } else {
        $pdo->prepare("INSERT INTO wristband_accounts (keyfob, customer_id, holder_name, balance_cents) VALUES (?, ?, ?, 0)")
            ->execute([$keyfob, $customerId, $name]);
    }

    $pdo->commit();
} catch (Throwable $e) {
    if ($pdo->inTransaction()) $pdo->rollBack();
    delete_uploaded_image($photoUrl);
    // Two devices enrolling the same fob at once: the unique key on keyfob wins the race.
    if ($e instanceof PDOException && $e->getCode() === '23000') json_err('already_enrolled', 409);
    throw $e;
}

audit((int)$me['user_id'], $me['device_id'], 'customer_enroll', 'customer', (string)$customerId,
    ['keyfob' => $keyfob, 'name' => $name]);

$acct = $pdo->prepare("SELECT balance_cents, active FROM wristband_accounts WHERE keyfob = ? LIMIT 1");
$acct->execute([$keyfob]);
$a = $acct->fetch();

json_out([
    'ok'       => true,
    'customer' => customer_full([
        'id' => $customerId, 'name' => $name, 'email' => $email,
        'phone' => $phone, 'photo_url' => $photoUrl, 'active' => 1, 'contactable' => $contactable,
    ]),
    'account'  => [
        'keyfob'        => $keyfob,
        'balance_cents' => (int)$a['balance_cents'],
        'active'        => (int)$a['active'] === 1,
    ],
]);

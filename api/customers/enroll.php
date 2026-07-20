<?php
// POST /customers/enroll — create a customer profile and bind it to a tag.
// multipart/form-data: { tag_uid, name, email?, phone?, photo }
//
// A tag row may already exist for this tag_uid (created by an older top-up)
// with no profile attached; that row is adopted and its balance preserved.
require __DIR__ . '/../_bootstrap.php';
require_method('POST');
$me = require_auth();

$tagUid = trim((string)($_POST['tag_uid'] ?? ''));
if (!preg_match('/^\d{1,32}$/', $tagUid)) json_err('invalid_tag_uid', 400);

[$name, $email, $phone] = customer_fields_in($_POST);
$contactable = bool_flag($_POST['contactable'] ?? null, true);  // opt-in, defaults on at the counter

$photo = $_FILES['photo'] ?? null;
if (!upload_present($photo)) json_err('photo_required', 400);

// Cheap pre-check so the common "already enrolled" case never writes a file.
$pre = db()->prepare("
    SELECT c.id, c.name, c.email, c.phone, c.photo_url, c.active
    FROM tag_accounts ca
    JOIN customers c ON c.id = ca.customer_id
    WHERE ca.tag_uid = ?
    LIMIT 1
");
$pre->execute([$tagUid]);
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

    // Lock the tag row if it exists, so a concurrent enroll can't slip past the pre-check.
    $sel = $pdo->prepare("SELECT id, customer_id FROM tag_accounts WHERE tag_uid = ? FOR UPDATE");
    $sel->execute([$tagUid]);
    $tag = $sel->fetch();

    if ($tag && $tag['customer_id'] !== null) {
        $pdo->rollBack();
        delete_uploaded_image($photoUrl);
        $c = customer_by_id((int)$tag['customer_id']);
        json_err('already_enrolled', 409, ['customer' => $c ? customer_full($c) : null]);
    }

    $pdo->prepare("INSERT INTO customers (name, email, phone, photo_url, active, contactable) VALUES (?, ?, ?, ?, 1, ?)")
        ->execute([$name, $email, $phone, $photoUrl, $contactable]);
    $customerId = (int)$pdo->lastInsertId();

    if ($tag) {
        // Adopt the existing tag — balance and ledger history stay put.
        $pdo->prepare("UPDATE tag_accounts SET customer_id = ?, holder_name = ? WHERE id = ?")
            ->execute([$customerId, $name, (int)$tag['id']]);
    } else {
        $pdo->prepare("INSERT INTO tag_accounts (tag_uid, customer_id, holder_name, balance_cents) VALUES (?, ?, ?, 0)")
            ->execute([$tagUid, $customerId, $name]);
    }

    $pdo->commit();
} catch (Throwable $e) {
    if ($pdo->inTransaction()) $pdo->rollBack();
    delete_uploaded_image($photoUrl);
    // Two devices enrolling the same tag at once: the unique key on tag_uid wins the race.
    if ($e instanceof PDOException && $e->getCode() === '23000') json_err('already_enrolled', 409);
    throw $e;
}

audit((int)$me['user_id'], $me['device_id'], 'customer_enroll', 'customer', (string)$customerId,
    ['tag_uid' => $tagUid, 'name' => $name]);

$acct = $pdo->prepare("SELECT balance_cents, active FROM tag_accounts WHERE tag_uid = ? LIMIT 1");
$acct->execute([$tagUid]);
$a = $acct->fetch();

json_out([
    'ok'       => true,
    'customer' => customer_full([
        'id' => $customerId, 'name' => $name, 'email' => $email,
        'phone' => $phone, 'photo_url' => $photoUrl, 'active' => 1, 'contactable' => $contactable,
    ]),
    'account'  => [
        'tag_uid'       => $tagUid,
        'balance_cents' => (int)$a['balance_cents'],
        'active'        => (int)$a['active'] === 1,
    ],
]);

<?php
// Customer profile helpers shared by the enroll/update endpoints and the
// account reads that embed a profile.
declare(strict_types=1);

/** The trimmed profile embedded in account responses. */
function customer_public(?array $row): ?array {
    if (!$row || $row['id'] === null) return null;
    return [
        'id'        => (int)$row['id'],
        'name'      => $row['name'],
        'photo_url' => $row['photo_url'],
    ];
}

/** The full profile returned by enroll/update. */
function customer_full(array $row): array {
    return [
        'id'          => (int)$row['id'],
        'name'        => $row['name'],
        'email'       => $row['email'],
        'phone'       => $row['phone'],
        'photo_url'   => $row['photo_url'],
        'active'      => (int)$row['active'] === 1,
        'contactable' => (int)($row['contactable'] ?? 1) === 1,
    ];
}

function customer_by_id(int $id): ?array {
    $stmt = db()->prepare("SELECT id, name, email, phone, photo_url, active, contactable FROM customers WHERE id = ? LIMIT 1");
    $stmt->execute([$id]);
    return $stmt->fetch() ?: null;
}

/** Parse a truthy/absent form flag. Absent => $default (enrollment defaults to opted-in). */
function bool_flag($v, bool $default = true): int {
    if ($v === null || $v === '') return $default ? 1 : 0;
    return in_array(strtolower((string)$v), ['1', 'true', 'on', 'yes'], true) ? 1 : 0;
}

/**
 * Validate the name/email/phone triple posted by enroll and update.
 * Emits a json_err and exits on failure; returns [name, email|null, phone|null].
 */
function customer_fields_in(array $src): array {
    $name  = trim((string)($src['name'] ?? ''));
    $email = trim((string)($src['email'] ?? ''));
    $phone = trim((string)($src['phone'] ?? ''));

    if ($name === '')            json_err('name_required', 400);
    if (mb_strlen($name) > 120)  json_err('name_too_long', 400);
    if ($email !== '' && !filter_var($email, FILTER_VALIDATE_EMAIL)) json_err('invalid_email', 400);
    if (mb_strlen($phone) > 40)  json_err('phone_too_long', 400);

    return [$name, $email !== '' ? $email : null, $phone !== '' ? $phone : null];
}

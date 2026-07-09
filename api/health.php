<?php
require __DIR__ . '/_bootstrap.php';
require_method('GET');

try {
    $row = db()->query("SELECT 1 AS ok")->fetch();
    json_out([
        'ok'        => true,
        'db'        => $row['ok'] === 1 || $row['ok'] === '1',
        'time_utc'  => gmdate('c'),
        'currency'  => db()->query("SELECT v FROM settings WHERE k='currency'")->fetchColumn(),
        'business'  => db()->query("SELECT v FROM settings WHERE k='business_name'")->fetchColumn(),
    ]);
} catch (Throwable $e) {
    json_err('db_unavailable', 503, ['detail' => $e->getMessage()]);
}

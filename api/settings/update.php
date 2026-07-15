<?php
// POST /settings/update — change operating settings. Managers and admins only.
// Body: { topup_denominations_cents: [500, 1000, 2500, 5000, 10000] }
require __DIR__ . '/../_bootstrap.php';
require_method('POST');
$me = require_auth(['manager', 'admin']);

$body = json_in();

if (!array_key_exists('topup_denominations_cents', $body)) {
    json_err('nothing_to_update', 400);
}
$in = $body['topup_denominations_cents'];
if (!is_array($in)) json_err('invalid_denominations', 400);

try {
    $saved = set_topup_denominations($in);
} catch (InvalidArgumentException $e) {
    json_err('invalid_denominations', 400, ['detail' => $e->getMessage()]);
}

audit((int)$me['user_id'], $me['device_id'], 'settings_update', 'settings', TOPUP_DENOMS_KEY,
    ['topup_denominations_cents' => $saved]);

json_out(['ok' => true, 'topup_denominations_cents' => $saved]);

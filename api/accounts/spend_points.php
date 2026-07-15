<?php
// POST /accounts/spend_points — DISABLED.
//
// Loyalty points are no longer a payment tender: customers cannot pay for an
// item with points. Points can only be REDEEMED for a reward (accounts/redeem).
// This endpoint is kept (rather than deleted) so any stale POS client that still
// tries to spend points gets a clean, explicit 403 instead of a 404 — and so no
// device can debit points toward a sale. Historical 'spend' rows in points_ledger
// are untouched.
require __DIR__ . '/../_bootstrap.php';
require_method('POST');
require_auth();

json_err('points_not_spendable', 403, [
    'detail' => 'Paying for items with points is disabled. Points can be redeemed for rewards only.',
]);

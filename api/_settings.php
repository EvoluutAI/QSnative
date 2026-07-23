<?php
// Shared settings helpers for api/ and admin/. The `settings` table is a flat k/v store;
// the whole thing is already dumped into GET /catalog, so anything written here reaches
// the Android client with no extra endpoint.
declare(strict_types=1);

const TOPUP_DENOMS_KEY     = 'topup_denominations_cents';
const TOPUP_DENOMS_DEFAULT = [500, 1000, 2500, 5000, 10000];   // $5 / $10 / $25 / $50 / $100
const TOPUP_DENOM_MIN      = 100;         // $1
const TOPUP_DENOM_MAX      = 1_000_000;   // $10,000
const TOPUP_DENOM_MAX_N    = 8;

// How far a tag may go negative — i.e. the biggest outstanding tab a customer may run.
// 0 disables tabs (charges decline on insufficient funds, the old behaviour).
const TAB_LIMIT_KEY     = 'tab_limit_cents';
const TAB_LIMIT_DEFAULT = 20000;          // $200

// What one loyalty point ("coin") is worth when spent at checkout, in integer cents.
// Keeps the integer-cents invariant: money value = points * cents_per_point.
const CENTS_PER_POINT_KEY     = 'cents_per_point';
const CENTS_PER_POINT_DEFAULT = 1;

// Coin payments: may a sale be charged to the customer's points instead of their money?
// Both default to FALSE — unlike the settings above, a missing row must never open the
// gate. These are the only server-side thing stopping a device from debiting points.
const POINTS_TENDER_KEY      = 'points_tender_enabled';
const POINTS_TENDER_DEFAULT  = false;

// May staff split one sale between coins and the tag's money balance?
// Off = all-or-nothing: the coins have to cover the whole sale.
const POINTS_PARTIAL_KEY     = 'points_partial_enabled';
const POINTS_PARTIAL_DEFAULT = false;

// The strings a truthy flag may be stored as. Session.kt parses the same set — keep
// them identical, or the app shows the button for a server that refuses the call.
const FLAG_TRUE = ['1', 'true', 'on', 'yes'];

/** Read one setting, cached for the request. */
function setting(string $k, ?string $default = null): ?string {
    static $cache = null;
    if ($cache === null) {
        $cache = [];
        foreach (db()->query("SELECT k, v FROM settings")->fetchAll() as $r) $cache[$r['k']] = $r['v'];
    }
    return $cache[$k] ?? $default;
}

/** Max outstanding a tag may carry (cents, ≥ 0). 0 = tabs disabled. */
function tab_limit_cents(): int {
    $v = setting(TAB_LIMIT_KEY);
    return $v === null ? TAB_LIMIT_DEFAULT : max(0, (int)$v);
}

/** Cents one point is worth at checkout (≥ 1). */
function cents_per_point(): int {
    $v = setting(CENTS_PER_POINT_KEY);
    return $v === null ? CENTS_PER_POINT_DEFAULT : max(1, (int)$v);
}

/** Read a boolean setting. Anything unrecognised — including a missing row — is false. */
function setting_flag(string $k, bool $default = false): bool {
    $v = setting($k);
    return $v === null ? $default : in_array(strtolower(trim($v)), FLAG_TRUE, true);
}

/** May a sale be paid with the customer's points? */
function points_tender_enabled(): bool {
    return setting_flag(POINTS_TENDER_KEY, POINTS_TENDER_DEFAULT);
}

/** May a coin payment cover only part of a sale, with the rest charged to the tag? */
function points_partial_enabled(): bool {
    return setting_flag(POINTS_PARTIAL_KEY, POINTS_PARTIAL_DEFAULT);
}

/**
 * The allowed top-up amounts, in cents, sorted ascending. Falls back to the default set
 * if the row is missing or unparseable, so a bad value can never brick top-ups.
 */
function topup_denominations(): array {
    $raw = setting(TOPUP_DENOMS_KEY);
    if ($raw === null || trim($raw) === '') return TOPUP_DENOMS_DEFAULT;

    $out = [];
    foreach (explode(',', $raw) as $part) {
        $n = (int)trim($part);
        if ($n >= TOPUP_DENOM_MIN && $n <= TOPUP_DENOM_MAX) $out[] = $n;
    }
    $out = array_values(array_unique($out));
    sort($out);
    return $out ?: TOPUP_DENOMS_DEFAULT;
}

/**
 * Validate and persist a new denomination set. Throws InvalidArgumentException on bad input;
 * the caller maps that to a 4xx. Stored as a sorted, de-duped CSV of cents.
 */
function set_topup_denominations(array $cents): array {
    $clean = [];
    foreach ($cents as $c) {
        $n = (int)$c;
        if ($n < TOPUP_DENOM_MIN || $n > TOPUP_DENOM_MAX) {
            throw new InvalidArgumentException("Each amount must be between \$1 and \$10,000.");
        }
        $clean[$n] = true;
    }
    $clean = array_keys($clean);
    sort($clean);
    if (count($clean) < 1 || count($clean) > TOPUP_DENOM_MAX_N) {
        throw new InvalidArgumentException("Provide between 1 and " . TOPUP_DENOM_MAX_N . " amounts.");
    }

    db()->prepare("INSERT INTO settings (k, v) VALUES (?, ?) ON DUPLICATE KEY UPDATE v = VALUES(v)")
        ->execute([TOPUP_DENOMS_KEY, implode(',', $clean)]);

    // Callers use the returned list; nothing re-reads setting() after this in the same request.
    return $clean;
}

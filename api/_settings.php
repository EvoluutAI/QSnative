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

// How far a band may go negative — i.e. the biggest outstanding tab a customer may run.
// 0 disables tabs (charges decline on insufficient funds, the old behaviour).
const TAB_LIMIT_KEY     = 'tab_limit_cents';
const TAB_LIMIT_DEFAULT = 20000;          // $200

// What one loyalty point is worth when spent like money at checkout, in integer cents.
// Keeps the integer-cents invariant: money value = points * cents_per_point.
const CENTS_PER_POINT_KEY     = 'cents_per_point';
const CENTS_PER_POINT_DEFAULT = 1;

/** Read one setting, cached for the request. */
function setting(string $k, ?string $default = null): ?string {
    static $cache = null;
    if ($cache === null) {
        $cache = [];
        foreach (db()->query("SELECT k, v FROM settings")->fetchAll() as $r) $cache[$r['k']] = $r['v'];
    }
    return $cache[$k] ?? $default;
}

/** Max outstanding a band may carry (cents, ≥ 0). 0 = tabs disabled. */
function tab_limit_cents(): int {
    $v = setting(TAB_LIMIT_KEY);
    return $v === null ? TAB_LIMIT_DEFAULT : max(0, (int)$v);
}

/** Cents one point is worth at checkout (≥ 1). */
function cents_per_point(): int {
    $v = setting(CENTS_PER_POINT_KEY);
    return $v === null ? CENTS_PER_POINT_DEFAULT : max(1, (int)$v);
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

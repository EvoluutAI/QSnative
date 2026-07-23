<?php
/**
 * Report export — streams a CSV download. Reached from Settings ("Export report").
 * Pure download endpoint: emits CSV headers before any output, never any HTML.
 *
 * Query params:
 *   type = transactions | summary          (what to export)
 *   tp   = day | week | month | year | all (period window, mirrors the dashboard filter)
 *   st   = all | paid | owed               (transactions only — paid vs open-ticket sales)
 *
 * GET-only + require_admin(): read-only, so no CSRF needed.
 */
require __DIR__ . '/_admin_bootstrap.php';
require_admin();   // managers + admins

$type   = $_GET['type'] ?? 'transactions';
$period = $_GET['tp']   ?? 'day';
$status = $_GET['st']   ?? 'all';
if (!in_array($type,   ['transactions', 'summary'], true))            $type   = 'transactions';
if (!in_array($period, ['day', 'week', 'month', 'year', 'all'], true)) $period = 'day';
if (!in_array($status, ['all', 'paid', 'owed'], true))                $status = 'all';

// Period → window start (UTC), identical to the dashboard's Transactions window.
$nowTs = time();
$start = match ($period) {
    'week'  => gmdate('Y-m-d 00:00:00', $nowTs - 6   * 86400),
    'month' => gmdate('Y-m-d 00:00:00', $nowTs - 29  * 86400),
    'year'  => gmdate('Y-m-d 00:00:00', $nowTs - 364 * 86400),
    'all'   => '1970-01-01 00:00:00',
    default => gmdate('Y-m-d 00:00:00', $nowTs),           // day = today
};

$stamp = gmdate('Ymd_His');
$money = fn($c) => number_format((int)$c / 100, 2, '.', '');

function csv_download(string $filename): void {
    header('Content-Type: text/csv; charset=utf-8');
    header('Content-Disposition: attachment; filename="' . $filename . '"');
}

// ---------- Transactions ----------
if ($type === 'transactions') {
    $statusCond =
        $status === 'paid' ? " AND (tl.balance_after_cents IS NULL OR tl.balance_after_cents >= 0)"
      : ($status === 'owed' ? " AND tl.balance_after_cents < 0" : "");

    // The coin leg joins in on the same sale row — a sale paid entirely in coins has no money
    // charge, so its tag (and customer) can only be reached through the points ledger. With no
    // money charge there is no negative balance either, so such a sale reads as Paid.
    $rows = db()->prepare("
        SELECT t.client_created_at, u.name AS cashier, c.name AS customer_name,
               COALESCE(tl.tag_uid, pl.tag_uid) AS tag_uid,
               COALESCE(t.points_spent, -pl.points_delta) AS points_spent,
               t.payment_type, t.total_cents, tl.balance_after_cents AS bal_after, t.id
        FROM transactions t
        LEFT JOIN users u          ON u.id = t.user_id
        LEFT JOIN tag_ledger tl    ON tl.transaction_id = t.id AND tl.type = 'charge'
        LEFT JOIN points_ledger pl ON pl.transaction_id = t.id AND pl.type = 'spend'
        LEFT JOIN tag_accounts ta  ON ta.tag_uid = COALESCE(tl.tag_uid, pl.tag_uid)
        LEFT JOIN customers c      ON c.id = ta.customer_id
        WHERE t.client_created_at >= ?" . $statusCond . "
        ORDER BY t.client_created_at DESC
        LIMIT 10000");
    $rows->execute([$start]);

    csv_download("transactions_{$period}_{$status}_{$stamp}.csv");
    $out = fopen('php://output', 'w');
    fputcsv($out, ['Date (UTC)', 'Cashier', 'Customer', 'Tag UID', 'Method', 'Status', 'Total', 'Owed', 'Reference', 'Coins']);
    foreach ($rows->fetchAll() as $r) {
        $bal   = $r['bal_after'];
        $owed  = ($bal !== null && (int)$bal < 0) ? -(int)$bal : 0;
        $coins = (int)$r['points_spent'];
        fputcsv($out, [
            gmdate('Y-m-d H:i:s', strtotime($r['client_created_at'])),
            $r['cashier'] ?? '',
            $r['customer_name'] ?? '',
            $r['tag_uid'] ?? '',
            $r['payment_type'],
            $owed > 0 ? 'Owed' : 'Paid',
            $money($r['total_cents']),
            $owed > 0 ? $money($owed) : '',
            $r['id'],
            $coins > 0 ? $coins : '',
        ]);
    }
    fclose($out);
    exit;
}

// ---------- Sales summary (over the selected period) ----------
$tot = db()->prepare("
    SELECT COUNT(*)                        AS tx_count,
           COALESCE(SUM(total_cents),0)    AS gross_cents,
           COALESCE(SUM(tax_cents),0)      AS tax_cents,
           COALESCE(SUM(tip_cents),0)      AS tip_cents,
           COALESCE(SUM(discount_cents),0) AS discount_cents,
           COALESCE(SUM(CASE WHEN payment_type='cash' THEN total_cents ELSE 0 END),0) AS cash_cents,
           -- Split by what actually paid: a part-coin sale ('split') put only the balance of
           -- its total on the tag, so cash + tag + coins still adds up to gross.
           COALESCE(SUM(CASE WHEN payment_type IN ('rfid','split')
                             THEN total_cents - COALESCE(points_value_cents,0) ELSE 0 END),0) AS tag_cents,
           COALESCE(SUM(COALESCE(points_value_cents,0)),0) AS points_value_cents
    FROM transactions WHERE client_created_at >= ?");
$tot->execute([$start]);
$t = $tot->fetch();

$byCashier = db()->prepare("
    SELECT u.name, COUNT(tr.id) AS tx_count, COALESCE(SUM(tr.total_cents),0) AS gross_cents
    FROM transactions tr LEFT JOIN users u ON u.id = tr.user_id
    WHERE tr.client_created_at >= ?
    GROUP BY u.id, u.name ORDER BY gross_cents DESC");
$byCashier->execute([$start]);

$byItem = db()->prepare("
    SELECT ti.name_snapshot AS name, SUM(ti.qty) AS qty, SUM(ti.line_total_cents) AS gross_cents
    FROM transaction_items ti JOIN transactions tr ON tr.id = ti.transaction_id
    WHERE tr.client_created_at >= ?
    GROUP BY ti.name_snapshot ORDER BY gross_cents DESC");
$byItem->execute([$start]);

csv_download("sales_summary_{$period}_{$stamp}.csv");
$out = fopen('php://output', 'w');
fputcsv($out, ['Sales summary', 'Period: ' . $period, 'From (UTC): ' . $start, 'Generated (UTC): ' . gmdate('Y-m-d H:i:s')]);
fputcsv($out, []);
fputcsv($out, ['Totals', '']);
fputcsv($out, ['Transactions', (int)$t['tx_count']]);
fputcsv($out, ['Gross',    $money($t['gross_cents'])]);
fputcsv($out, ['Cash',     $money($t['cash_cents'])]);
fputcsv($out, ['Tag (RFID)', $money($t['tag_cents'])]);
fputcsv($out, ['Coins (value)', $money($t['points_value_cents'])]);
fputcsv($out, ['Tax',      $money($t['tax_cents'])]);
fputcsv($out, ['Tips',     $money($t['tip_cents'])]);
fputcsv($out, ['Discounts', $money($t['discount_cents'])]);
fputcsv($out, []);
fputcsv($out, ['By cashier', 'Transactions', 'Gross']);
foreach ($byCashier->fetchAll() as $r) fputcsv($out, [$r['name'] ?? '—', (int)$r['tx_count'], $money($r['gross_cents'])]);
fputcsv($out, []);
fputcsv($out, ['By item', 'Qty', 'Gross']);
foreach ($byItem->fetchAll() as $r) fputcsv($out, [$r['name'], (int)$r['qty'], $money($r['gross_cents'])]);
fclose($out);
exit;

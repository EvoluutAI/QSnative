<?php
require __DIR__ . '/../_bootstrap.php';
require_method('GET');

require_auth(['cashier','manager','admin']);

$date = $_GET['date'] ?? gmdate('Y-m-d');
if (!preg_match('/^\d{4}-\d{2}-\d{2}$/', $date)) json_err('invalid_date', 400);

$start = $date . ' 00:00:00';
$end   = $date . ' 23:59:59';

$tot = db()->prepare("
    SELECT
      COUNT(*)                              AS tx_count,
      COALESCE(SUM(total_cents),0)          AS gross_cents,
      COALESCE(SUM(tax_cents),0)            AS tax_cents,
      COALESCE(SUM(tip_cents),0)            AS tip_cents,
      COALESCE(SUM(discount_cents),0)       AS discount_cents,
      COALESCE(SUM(CASE WHEN payment_type='cash' THEN total_cents ELSE 0 END),0) AS cash_cents,
      -- Split by what actually paid, not by the sale's label: a part-coin sale ('split') put
      -- only the balance of its total on the tag. Keeps cash + tag + coins = gross.
      COALESCE(SUM(CASE WHEN payment_type IN ('rfid','split')
                        THEN total_cents - COALESCE(points_value_cents,0) ELSE 0 END),0) AS tag_cents,
      COALESCE(SUM(COALESCE(points_value_cents,0)),0) AS points_cents
    FROM transactions
    WHERE status IN ('paid','partial_refund') AND client_created_at BETWEEN ? AND ?
");
$tot->execute([$start, $end]);
$totals = $tot->fetch();

$byUser = db()->prepare("
    SELECT u.id, u.name,
           COUNT(t.id)                  AS tx_count,
           COALESCE(SUM(t.total_cents),0) AS gross_cents
    FROM transactions t
    JOIN users u ON u.id = t.user_id
    WHERE t.status IN ('paid','partial_refund') AND t.client_created_at BETWEEN ? AND ?
    GROUP BY u.id, u.name
    ORDER BY gross_cents DESC
");
$byUser->execute([$start, $end]);

$topItems = db()->prepare("
    SELECT ti.name_snapshot AS name,
           SUM(ti.qty)              AS qty,
           SUM(ti.line_total_cents) AS gross_cents
    FROM transaction_items ti
    JOIN transactions t ON t.id = ti.transaction_id
    WHERE t.status IN ('paid','partial_refund') AND t.client_created_at BETWEEN ? AND ?
    GROUP BY ti.name_snapshot
    ORDER BY qty DESC
    LIMIT 10
");
$topItems->execute([$start, $end]);

json_out([
    'date'     => $date,
    'totals'   => $totals,
    'by_user'  => $byUser->fetchAll(),
    'top_items'=> $topItems->fetchAll(),
]);

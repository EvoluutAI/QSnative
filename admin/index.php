<?php
require __DIR__ . '/_admin_bootstrap.php';
require_admin();

$today = gmdate('Y-m-d');
$start = $today . ' 00:00:00';
$end   = $today . ' 23:59:59';

$counts = [
    'items'       => (int)db()->query("SELECT COUNT(*) FROM items WHERE active=1")->fetchColumn(),
    'categories'  => (int)db()->query("SELECT COUNT(*) FROM categories WHERE active=1")->fetchColumn(),
];

$today_stmt = db()->prepare("
    SELECT COUNT(*) AS n, COALESCE(SUM(total_cents),0) AS gross,
           COALESCE(SUM(tip_cents),0) AS tips
    FROM transactions
    WHERE status IN ('paid','partial_refund') AND client_created_at BETWEEN ? AND ?
");
$today_stmt->execute([$start, $end]);
$today_stats = $today_stmt->fetch();

$cashier_q = db()->prepare("SELECT COUNT(DISTINCT user_id) FROM transactions WHERE client_created_at BETWEEN ? AND ?");
$cashier_q->execute([$start, $end]);
$cashier_count = (int)$cashier_q->fetchColumn();

// ---- Transactions window: paid + owed together, filterable by time and status. ----
// "Owed" = the tag charge this sale created left the balance negative (it ran an open ticket);
// "Paid" = cash, or the tag covered it. So outstanding activity and normal sales share one window.
$tx_period = $_GET['tp'] ?? 'day';                       // day | week | month | year | all
$tx_status = $_GET['st'] ?? 'all';                       // all | paid | owed
if (!in_array($tx_period, ['day','week','month','year','all'], true)) $tx_period = 'day';
if (!in_array($tx_status, ['all','paid','owed'], true))               $tx_status = 'all';
$tx_expanded = (($_GET['all'] ?? '') === '1');   // "See more" reveals the full list
$tx_limit    = $tx_expanded ? 1000 : 10;         // collapsed = first 10 rows

$nowTs = time();
$tx_start = match ($tx_period) {
    'week'  => gmdate('Y-m-d 00:00:00', $nowTs - 6 * 86400),
    'month' => gmdate('Y-m-d 00:00:00', $nowTs - 29 * 86400),
    'year'  => gmdate('Y-m-d 00:00:00', $nowTs - 364 * 86400),
    'all'   => '1970-01-01 00:00:00',
    default => gmdate('Y-m-d 00:00:00', $nowTs),          // day = today (UTC)
};
$tx_status_cond =
    $tx_status === 'paid' ? " AND (tl.balance_after_cents IS NULL OR tl.balance_after_cents >= 0)"
  : ($tx_status === 'owed' ? " AND tl.balance_after_cents < 0" : "");

// CSV export of the currently-filtered transactions (the far-right "Export CSV" button).
// Runs before any HTML output so the download headers are clean. Honours the same tp/st filters.
if (($_GET['export'] ?? '') === 'csv') {
    $exp = db()->prepare("
        SELECT t.client_created_at, u.name AS cashier, c.name AS customer_name, tl.tag_uid,
               t.payment_type, t.total_cents, tl.balance_after_cents AS bal_after, t.id
        FROM transactions t
        LEFT JOIN users u         ON u.id = t.user_id
        LEFT JOIN tag_ledger tl   ON tl.transaction_id = t.id AND tl.type = 'charge'
        LEFT JOIN tag_accounts ta ON ta.tag_uid = tl.tag_uid
        LEFT JOIN customers c     ON c.id = ta.customer_id
        WHERE t.client_created_at >= ?" . $tx_status_cond . "
        ORDER BY t.client_created_at DESC
        LIMIT 10000");
    $exp->execute([$tx_start]);

    $fname = 'transactions_' . $tx_period . '_' . $tx_status . '_' . gmdate('Ymd_His') . '.csv';
    header('Content-Type: text/csv; charset=utf-8');
    header('Content-Disposition: attachment; filename="' . $fname . '"');
    $out = fopen('php://output', 'w');
    fputcsv($out, ['Date (UTC)', 'Cashier', 'Customer', 'Tag UID', 'Method', 'Status', 'Total', 'Owed', 'Reference']);
    foreach ($exp->fetchAll() as $r) {
        $bal  = $r['bal_after'];
        $owed = ($bal !== null && (int)$bal < 0) ? -(int)$bal : 0;
        fputcsv($out, [
            gmdate('Y-m-d H:i:s', strtotime($r['client_created_at'])),
            $r['cashier'] ?? '',
            $r['customer_name'] ?? '',
            $r['tag_uid'] ?? '',
            $r['payment_type'],
            $owed > 0 ? 'Owed' : 'Paid',
            number_format((int)$r['total_cents'] / 100, 2, '.', ''),
            $owed > 0 ? number_format($owed / 100, 2, '.', '') : '',
            $r['id'],
        ]);
    }
    fclose($out);
    exit;
}

$txStmt = db()->prepare("
    SELECT t.id, t.total_cents, t.payment_type, t.status, t.client_created_at,
           u.name AS cashier, tl.balance_after_cents AS bal_after,
           c.id AS customer_id, c.name AS customer_name
    FROM transactions t
    LEFT JOIN users u         ON u.id = t.user_id
    LEFT JOIN tag_ledger tl   ON tl.transaction_id = t.id AND tl.type = 'charge'
    LEFT JOIN tag_accounts ta ON ta.tag_uid = tl.tag_uid
    LEFT JOIN customers c     ON c.id = ta.customer_id
    WHERE t.client_created_at >= ?" . $tx_status_cond . "
    ORDER BY t.client_created_at DESC
    LIMIT " . (int)$tx_limit);
$txStmt->execute([$tx_start]);
$txns = $txStmt->fetchAll();

$txSumStmt = db()->prepare("
    SELECT COUNT(*) AS n, COALESCE(SUM(t.total_cents),0) AS gross,
           COALESCE(SUM(CASE WHEN tl.balance_after_cents < 0 THEN -tl.balance_after_cents ELSE 0 END),0) AS owed
    FROM transactions t
    LEFT JOIN tag_ledger tl ON tl.transaction_id = t.id AND tl.type = 'charge'
    WHERE t.client_created_at >= ?" . $tx_status_cond . "
");
$txSumStmt->execute([$tx_start]);
$tx_totals = $txSumStmt->fetch();

// Filter chip renderer (each link preserves the other filter param).
$tx_chip = function (string $param, string $value, string $label, string $current, array $keep): string {
    $href = '?' . http_build_query(array_merge($keep, [$param => $value]));
    $on = ($current === $value);
    $style = $on
        ? 'background:var(--ink,#0f172a);color:#fff;border-color:var(--ink,#0f172a)'
        : 'background:#fff;color:var(--ink-3,#475569);border-color:#e2e8f0';
    return '<a href="' . h($href) . '" style="display:inline-block;padding:6px 13px;border:1px solid;'
        . 'border-radius:999px;font-size:12.5px;font-weight:600;text-decoration:none;' . $style . '">'
        . h($label) . '</a>';
};

// Outstanding balances — tags running a tab (a negative stored-value balance = money owed).
$os_sum = db()->query("
    SELECT COUNT(*) AS n, COALESCE(SUM(-balance_cents), 0) AS owed
    FROM tag_accounts
    WHERE balance_cents < 0
")->fetch();
$outstanding_count = (int)$os_sum['n'];
$outstanding_total = (int)$os_sum['owed'];

$ot_expanded = (($_GET['ot_all'] ?? '') === '1');   // Open Tickets "See more" toggle
$ot_limit    = $ot_expanded ? 500 : 10;
$outstanding_list = db()->query("
    SELECT ta.tag_uid, ta.balance_cents, ta.updated_at,
           c.id AS customer_id, c.name AS customer_name, c.phone AS customer_phone
    FROM tag_accounts ta
    LEFT JOIN customers c ON c.id = ta.customer_id
    WHERE ta.balance_cents < 0
    ORDER BY ta.balance_cents ASC
    LIMIT " . (int)$ot_limit)->fetchAll();

$gross_today  = (int)$today_stats['gross'];
[$gross_w, $gross_f] = fmt_money_parts($gross_today);
$tx_count     = (int)$today_stats['n'];
$tips_today   = (int)$today_stats['tips'];

$weekday = gmdate('l');
$daynum  = gmdate('j');
$month   = gmdate('F');

layout_head('Dashboard');
?>

<section class="hero reveal">
  <div class="hero__main">
    <div class="hero__label">
      <span class="hero__label__dot"></span>
      <span>Live · <?= h(business_name()) ?></span>
      <span style="color:var(--mute)">Tap-to-Pay ready</span>
    </div>
    <h1 class="hero__big">
      <sup><?= h(currency_code()) ?> <?= h(currency_symbol()) ?></sup><span data-count="<?= $gross_today / 100 ?>" data-format="money"><?= $gross_w ?>.<?= $gross_f ?></span>
    </h1>
    <p class="hero__sub">
      Gross sales today, <?= h($weekday) ?>, <?= h($month) ?> <?= $daynum ?>.
      <?= $tx_count ?> transaction<?= $tx_count === 1 ? '' : 's' ?> ·
      <?= $cashier_count ?: 'no' ?> cashier<?= $cashier_count === 1 ? '' : 's' ?> on shift ·
      <?= fmt_money($tips_today) ?> in tips.
    </p>
  </div>
  <div class="hero__date">
    <div class="hero__date__top">Today</div>
    <div>
      <div class="hero__date__day"><?= h($weekday) ?></div>
      <div class="hero__date__num"><?= $daynum ?></div>
    </div>
  </div>
</section>

<section class="stats reveal reveal--1" aria-label="At a glance">
  <div class="stat">
    <div class="stat__k"><span class="stat__icon">M</span> Active Items</div>
    <div class="stat__v" data-count="<?= $counts['items'] ?>"><?= $counts['items'] ?></div>
  </div>
  <div class="stat">
    <div class="stat__k"><span class="stat__icon">C</span> Categories</div>
    <div class="stat__v" data-count="<?= $counts['categories'] ?>"><?= $counts['categories'] ?></div>
  </div>
  <div class="stat">
    <div class="stat__k"><span class="stat__icon">$</span> Sales Today</div>
    <div class="stat__v" data-count="<?= $tx_count ?>"><?= $tx_count ?></div>
  </div>
  <div class="stat">
    <div class="stat__k"><span class="stat__icon">!</span> Open Tickets</div>
    <div class="stat__v"><?= fmt_money($outstanding_total) ?></div>
    <div style="font-size:12px;color:var(--mute);margin-top:2px;font-weight:500">
      <?= $outstanding_count > 0
            ? $outstanding_count . ' open ticket' . ($outstanding_count === 1 ? '' : 's')
            : 'All settled' ?>
    </div>
  </div>
</section>

<section class="section reveal reveal--2">
  <div class="section__head">
    <h2 class="section__title">
      Transactions
      <span class="section__title__count"><?= (int)$tx_totals['n'] ?></span>
    </h2>
    <span class="section__no"><?= fmt_money((int)$tx_totals['gross']) ?> gross · <?= fmt_money((int)$tx_totals['owed']) ?> owed</span>
  </div>
  <div class="section__body">
    <div style="display:flex;flex-wrap:wrap;gap:14px;align-items:center">
      <div style="display:flex;gap:6px;flex-wrap:wrap">
        <?= $tx_chip('tp','day','Day',$tx_period,['st'=>$tx_status]) ?>
        <?= $tx_chip('tp','week','Week',$tx_period,['st'=>$tx_status]) ?>
        <?= $tx_chip('tp','month','Month',$tx_period,['st'=>$tx_status]) ?>
        <?= $tx_chip('tp','year','Year',$tx_period,['st'=>$tx_status]) ?>
        <?= $tx_chip('tp','all','All',$tx_period,['st'=>$tx_status]) ?>
      </div>
      <div style="width:1px;align-self:stretch;min-height:22px;background:#e2e8f0"></div>
      <div style="display:flex;gap:6px;flex-wrap:wrap">
        <?= $tx_chip('st','all','All',$tx_status,['tp'=>$tx_period]) ?>
        <?= $tx_chip('st','paid','Paid',$tx_status,['tp'=>$tx_period]) ?>
        <?= $tx_chip('st','owed','Owed',$tx_status,['tp'=>$tx_period]) ?>
      </div>
      <a href="?<?= h(http_build_query(['tp'=>$tx_period,'st'=>$tx_status,'export'=>'csv'])) ?>"
         style="margin-left:auto;display:inline-block;padding:7px 15px;border-radius:999px;background:var(--good,#16a34a);color:#fff;font-size:12.5px;font-weight:700;text-decoration:none">Export CSV</a>
    </div>
  </div>
  <?php if (!$txns): ?>
    <div class="empty">
      <div class="empty__title">No transactions</div>
      <p>Nothing matches this filter. Try a wider period, or a different status.</p>
    </div>
  <?php else: ?>
  <div class="section__body section__body--flush">
    <table class="t">
      <thead><tr>
        <th>When · UTC</th>
        <th>Cashier</th>
        <th>Customer</th>
        <th>Method</th>
        <th>Status</th>
        <th class="right">Total</th>
        <th>Reference</th>
      </tr></thead>
      <tbody>
      <?php foreach ($txns as $r):
        $bal  = $r['bal_after'];
        $owed = ($bal !== null && (int)$bal < 0) ? -(int)$bal : 0;
        $href = $r['customer_id'] ? 'customer.php?id=' . (int)$r['customer_id'] : null; ?>
        <tr<?= $href ? ' data-href="' . h($href) . '"' : '' ?>>
          <td class="num"><?= h(date('M j, H:i', strtotime($r['client_created_at']))) ?></td>
          <td><?= h($r['cashier'] ?? '—') ?></td>
          <td><?= h($r['customer_name'] ?? '—') ?></td>
          <td><span class="tag tag--<?= $r['payment_type']==='rfid'?'blue':'cyan' ?>"><?= h($r['payment_type']) ?></span></td>
          <td>
            <?php if ($owed > 0): ?>
              <span class="tag tag--bad">Owed <?= fmt_money($owed) ?></span>
            <?php else: ?>
              <span class="tag <?= $r['status']==='paid'?'tag--good':'tag--warn' ?>"><?= h($r['status']) ?></span>
            <?php endif; ?>
          </td>
          <td class="right price"><?= fmt_money((int)$r['total_cents']) ?></td>
          <td class="code"><?= h(substr($r['id'], 0, 8)) ?>…</td>
        </tr>
      <?php endforeach; ?>
      </tbody>
    </table>
  </div>
    <?php if (!$tx_expanded && (int)$tx_totals['n'] > 10): ?>
      <div style="padding:14px 16px;text-align:center;border-top:1px solid #eef2f6">
        <a href="?<?= h(http_build_query(['tp'=>$tx_period,'st'=>$tx_status,'all'=>'1'])) ?>"
           style="display:inline-block;padding:9px 20px;border-radius:10px;background:var(--ink,#0f172a);color:#fff;font-size:13px;font-weight:600;text-decoration:none">
          See all <?= (int)$tx_totals['n'] ?> transactions
        </a>
      </div>
    <?php elseif ($tx_expanded && (int)$tx_totals['n'] > 10): ?>
      <div style="padding:14px 16px;text-align:center;border-top:1px solid #eef2f6">
        <a href="?<?= h(http_build_query(['tp'=>$tx_period,'st'=>$tx_status])) ?>"
           style="display:inline-block;padding:9px 20px;border-radius:10px;background:#fff;border:1px solid #e2e8f0;color:var(--ink-3,#475569);font-size:13px;font-weight:600;text-decoration:none">
          Show less
        </a>
      </div>
    <?php endif; ?>
  <?php endif; ?>
</section>

<section class="section reveal reveal--3">
  <div class="section__head">
    <h2 class="section__title">
      Open Tickets
      <span class="section__title__count"><?= $outstanding_count ?></span>
    </h2>
    <span class="section__no"><?= fmt_money($outstanding_total) ?> owed total</span>
  </div>
  <?php if (!$outstanding_list): ?>
    <div class="empty">
      <div class="empty__title">No open tickets</div>
      <p>A customer's open ticket — their unpaid, itemized balance — appears here once a short tag is charged.</p>
    </div>
  <?php else: ?>
  <div class="section__body section__body--flush">
    <table class="t">
      <thead><tr>
        <th>Customer</th>
        <th>Phone</th>
        <th>Tag UID</th>
        <th class="right">Owed</th>
        <th>Last activity · UTC</th>
      </tr></thead>
      <tbody>
      <?php foreach ($outstanding_list as $o): ?>
        <?php $os_href = $o['customer_id']
            ? 'customer.php?id=' . (int)$o['customer_id']
            : 'customers.php?tag=' . urlencode($o['tag_uid']); ?>
        <tr data-href="<?= h($os_href) ?>">
          <td><?= h($o['customer_name'] ?? '—') ?></td>
          <td><?= h($o['customer_phone'] ?? '—') ?></td>
          <td class="code"><?= h($o['tag_uid']) ?></td>
          <td class="right"><span class="tag tag--bad"><?= fmt_money(-(int)$o['balance_cents']) ?></span></td>
          <td class="num"><?= h(date('M j, H:i', strtotime($o['updated_at']))) ?></td>
        </tr>
      <?php endforeach; ?>
      </tbody>
    </table>
  </div>
    <?php if (!$ot_expanded && $outstanding_count > 10): ?>
      <div style="padding:14px 16px;text-align:center;border-top:1px solid #eef2f6">
        <a href="?<?= h(http_build_query(array_merge($_GET, ['ot_all'=>'1']))) ?>"
           style="display:inline-block;padding:9px 20px;border-radius:10px;background:var(--ink,#0f172a);color:#fff;font-size:13px;font-weight:600;text-decoration:none">
          See all <?= $outstanding_count ?> open tickets
        </a>
      </div>
    <?php elseif ($ot_expanded && $outstanding_count > 10): ?>
      <div style="padding:14px 16px;text-align:center;border-top:1px solid #eef2f6">
        <a href="?<?= h(http_build_query(array_diff_key($_GET, ['ot_all'=>1]))) ?>"
           style="display:inline-block;padding:9px 20px;border-radius:10px;background:#fff;border:1px solid #e2e8f0;color:var(--ink-3,#475569);font-size:13px;font-weight:600;text-decoration:none">
          Show less
        </a>
      </div>
    <?php endif; ?>
  <?php endif; ?>
</section>

<?php include __DIR__ . '/_redeemed_points.php'; ?>

<section class="reveal reveal--4" style="margin-top:32px">
  <div style="display:flex;justify-content:space-between;align-items:baseline;margin-bottom:14px">
    <h2 style="font-size:18px;font-weight:600;letter-spacing:-0.012em;color:var(--ink)">Quick Actions</h2>
    <span class="section__no">Common operations</span>
  </div>
  <div class="quickgrid">
    <a class="quickaction" href="item_edit.php">
      <div class="quickaction__icon">+</div>
      <span class="quickaction__arrow">→</span>
      <div class="quickaction__title">New Item</div>
      <div class="quickaction__sub">Add a dish to the menu</div>
    </a>
    <a class="quickaction" href="categories.php">
      <div class="quickaction__icon">≡</div>
      <span class="quickaction__arrow">→</span>
      <div class="quickaction__title">Categories</div>
      <div class="quickaction__sub">Organize your menu</div>
    </a>
    <a class="quickaction" href="modifiers.php">
      <div class="quickaction__icon">±</div>
      <span class="quickaction__arrow">→</span>
      <div class="quickaction__title">Modifiers</div>
      <div class="quickaction__sub">Add-ons & options</div>
    </a>
    <a class="quickaction" href="users.php">
      <div class="quickaction__icon">▢</div>
      <span class="quickaction__arrow">→</span>
      <div class="quickaction__title">Staff</div>
      <div class="quickaction__sub">Manage staff & PINs</div>
    </a>
  </div>
</section>

<?php layout_foot();

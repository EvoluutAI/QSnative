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

// ---- Activity feed: sales + point redemptions, merged newest-first, filterable by period + type. ----
// A "sale" that ran the tag negative shows an "Owed" badge (that's an open ticket, still visible here);
// a redemption is a loyalty reward spend. Open Tickets as a live list is folded into this feed.
$tx_period = $_GET['tp']  ?? 'day';                      // day | week | month | year | all
$act       = $_GET['act'] ?? 'all';                      // all | sales | redeem  (activity type)
if (!in_array($tx_period, ['day','week','month','year','all'], true)) $tx_period = 'day';
if (!in_array($act, ['all','sales','redeem'], true))                  $act = 'all';
$act_expanded = (($_GET['all'] ?? '') === '1');   // "See more" reveals the full list
$act_limit    = $act_expanded ? 500 : 10;         // collapsed = first 10 rows

$nowTs = time();
$tx_start = match ($tx_period) {
    'week'  => gmdate('Y-m-d 00:00:00', $nowTs - 6 * 86400),
    'month' => gmdate('Y-m-d 00:00:00', $nowTs - 29 * 86400),
    'year'  => gmdate('Y-m-d 00:00:00', $nowTs - 364 * 86400),
    'all'   => '1970-01-01 00:00:00',
    default => gmdate('Y-m-d 00:00:00', $nowTs),          // day = today (UTC)
};

// Transaction CSV / sales-summary export lives in Settings → "Export report" (admin/export.php).

// Build the merged feed. Sales and redemptions have different shapes, so we normalise each into a
// common activity row, then sort by time. Each source is capped at $act_limit, so the merged
// top-$act_limit is the true newest set. $act narrows to one type; the counts drive "See more".
$activity = [];
$sales_count = 0;
$redeem_count = 0;

if ($act !== 'redeem') {
    $sc = db()->prepare("SELECT COUNT(*) FROM transactions WHERE client_created_at >= ?");
    $sc->execute([$tx_start]);
    $sales_count = (int)$sc->fetchColumn();

    // The coin leg joins in on the same sale row — a sale paid entirely in coins has no money
    // charge, so its tag (and customer) can only be reached through the points ledger.
    $ss = db()->prepare("
        SELECT t.id, t.total_cents, t.payment_type, t.client_created_at AS ts,
               tl.balance_after_cents AS bal_after,
               COALESCE(tl.tag_uid, pl.tag_uid) AS tag_uid,
               COALESCE(t.points_spent, -pl.points_delta) AS points_spent,
               c.id AS customer_id, c.name AS customer_name
        FROM transactions t
        LEFT JOIN tag_ledger tl    ON tl.transaction_id = t.id AND tl.type = 'charge'
        LEFT JOIN points_ledger pl ON pl.transaction_id = t.id AND pl.type = 'spend'
        LEFT JOIN tag_accounts ta  ON ta.tag_uid = COALESCE(tl.tag_uid, pl.tag_uid)
        LEFT JOIN customers c      ON c.id = ta.customer_id
        WHERE t.client_created_at >= ?
        ORDER BY t.client_created_at DESC
        LIMIT " . (int)$act_limit);
    $ss->execute([$tx_start]);
    foreach ($ss->fetchAll() as $r) {
        $bal   = $r['bal_after'];
        $owed  = ($bal !== null && (int)$bal < 0) ? -(int)$bal : 0;
        $coins = (int)$r['points_spent'];
        $activity[] = [
            'ts'          => $r['ts'],
            'kind'        => 'sale',
            'owed'        => $owed,
            'customer'    => $r['customer_name'],
            'customer_id' => $r['customer_id'] ? (int)$r['customer_id'] : null,
            'tag_uid'     => $r['tag_uid'],
            'detail'      => $coins > 0
                    ? ($r['payment_type'] === 'points' ? 'Coins' : 'Coins + Tag')
                    : ($r['payment_type'] === 'rfid' ? 'Tag' : ucfirst((string)$r['payment_type'])),
            'money_cents' => (int)$r['total_cents'],
            'coins'       => $coins,
            'points'      => null,
        ];
    }
}

if ($act !== 'sales') {
    $rc = db()->prepare("SELECT COUNT(*) FROM points_ledger WHERE type = 'redeem' AND created_at >= ?");
    $rc->execute([$tx_start]);
    $redeem_count = (int)$rc->fetchColumn();

    $rs = db()->prepare("
        SELECT pl.created_at AS ts, pl.points_delta, pl.tag_uid,
               rw.name AS reward_name, c.id AS customer_id, c.name AS customer_name
        FROM points_ledger pl
        LEFT JOIN rewards rw      ON rw.id = pl.reward_id
        LEFT JOIN tag_accounts ta ON ta.tag_uid = pl.tag_uid
        LEFT JOIN customers c     ON c.id = ta.customer_id
        WHERE pl.type = 'redeem' AND pl.created_at >= ?
        ORDER BY pl.id DESC
        LIMIT " . (int)$act_limit);
    $rs->execute([$tx_start]);
    foreach ($rs->fetchAll() as $r) {
        $activity[] = [
            'ts'          => $r['ts'],
            'kind'        => 'redeem',
            'owed'        => 0,
            'customer'    => $r['customer_name'],
            'customer_id' => $r['customer_id'] ? (int)$r['customer_id'] : null,
            'tag_uid'     => $r['tag_uid'],
            'detail'      => $r['reward_name'] ?? '—',
            'money_cents' => null,
            'coins'       => 0,
            'points'      => (int)$r['points_delta'],
        ];
    }
}

// Newest first, then slice to the display limit (timestamps are fixed-width UTC strings).
usort($activity, fn($a, $b) => strcmp((string)$b['ts'], (string)$a['ts']));
$act_total = $sales_count + $redeem_count;
$activity  = array_slice($activity, 0, $act_limit);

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

// Outstanding balances — the all-time total owed (a snapshot). Shown only as the "Open Tickets"
// stat in the top row now that open tickets are folded into the feed as "Owed" sales.
$os_sum = db()->query("
    SELECT COUNT(*) AS n, COALESCE(SUM(-balance_cents), 0) AS owed
    FROM tag_accounts
    WHERE balance_cents < 0
")->fetch();
$outstanding_count = (int)$os_sum['n'];
$outstanding_total = (int)$os_sum['owed'];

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

<!-- Page-level period filter — scopes the Activity feed below. -->
<div class="reveal reveal--2" style="display:flex;flex-wrap:wrap;gap:12px;align-items:center;margin:26px 0 10px">
  <span style="font-size:11px;font-weight:600;color:var(--mute);text-transform:uppercase;letter-spacing:0.06em">Period</span>
  <div style="display:flex;gap:6px;flex-wrap:wrap">
    <?= $tx_chip('tp','day','Day',$tx_period,['act'=>$act]) ?>
    <?= $tx_chip('tp','week','Week',$tx_period,['act'=>$act]) ?>
    <?= $tx_chip('tp','month','Month',$tx_period,['act'=>$act]) ?>
    <?= $tx_chip('tp','year','Year',$tx_period,['act'=>$act]) ?>
    <?= $tx_chip('tp','all','All',$tx_period,['act'=>$act]) ?>
  </div>
</div>

<section class="section reveal reveal--2">
  <div class="section__head">
    <h2 class="section__title">
      Transactions
      <span class="section__title__count"><?= $act_total ?></span>
    </h2>
    <span class="section__no">Sales &amp; point redemptions</span>
  </div>
  <div class="section__body">
    <div style="display:flex;flex-wrap:wrap;gap:10px;align-items:center">
      <span style="font-size:11px;font-weight:600;color:var(--mute);text-transform:uppercase;letter-spacing:0.06em">Show</span>
      <div style="display:flex;gap:6px;flex-wrap:wrap">
        <?= $tx_chip('act','all','All',$act,['tp'=>$tx_period]) ?>
        <?= $tx_chip('act','sales','Sales',$act,['tp'=>$tx_period]) ?>
        <?= $tx_chip('act','redeem','Redemptions',$act,['tp'=>$tx_period]) ?>
      </div>
    </div>
  </div>
  <?php if (!$activity): ?>
    <div class="empty">
      <div class="empty__title">No activity</div>
      <p>Nothing in this period. Try a wider period, or a different type.</p>
    </div>
  <?php else: ?>
  <div class="section__body section__body--flush">
    <div style="overflow-x:auto">
      <table class="t">
        <thead><tr>
          <th>When · UTC</th>
          <th>Type</th>
          <th>Customer</th>
          <th>Tag UID</th>
          <th>Detail</th>
          <th class="right">Amount</th>
        </tr></thead>
        <tbody>
        <?php foreach ($activity as $a):
          $href = $a['customer_id'] ? 'customer.php?id=' . $a['customer_id']
                : ($a['tag_uid'] ? 'customers.php?tag=' . urlencode($a['tag_uid']) : null); ?>
          <tr<?= $href ? ' data-href="' . h($href) . '"' : '' ?>>
            <td class="num"><?= h(date('M j, H:i', strtotime($a['ts']))) ?></td>
            <td>
              <?php if ($a['kind'] === 'redeem'): ?>
                <span class="tag tag--blue">Redeemed</span>
              <?php elseif ($a['owed'] > 0): ?>
                <span class="tag tag--bad">Owed</span>
              <?php else: ?>
                <span class="tag tag--good">Paid</span>
              <?php endif; ?>
              <?php if ($a['coins'] > 0): ?>
                <span class="tag tag--blue">Coins</span>
              <?php endif; ?>
            </td>
            <td><?= h($a['customer'] ?? '—') ?></td>
            <td class="code"><?= h($a['tag_uid'] ?? '—') ?></td>
            <td><?= h($a['detail']) ?></td>
            <td class="right price">
              <?php if ($a['kind'] === 'redeem'): ?>
                <span style="color:var(--primary)"><?= (int)$a['points'] ?> pts</span>
              <?php else: ?>
                <span style="color:<?= $a['owed'] > 0 ? 'var(--bad)' : 'var(--ink)' ?>"><?= fmt_money((int)$a['money_cents']) ?></span>
                <?php if ($a['coins'] > 0): ?>
                  <div style="font-size:11.5px;color:var(--mute);font-weight:500">
                    <?= $a['coins'] ?> coin<?= $a['coins'] === 1 ? '' : 's' ?>
                  </div>
                <?php endif; ?>
              <?php endif; ?>
            </td>
          </tr>
        <?php endforeach; ?>
        </tbody>
      </table>
    </div>
  </div>
    <?php if (!$act_expanded && $act_total > 10): ?>
      <div style="padding:14px 16px;text-align:center;border-top:1px solid #eef2f6">
        <a href="?<?= h(http_build_query(['tp'=>$tx_period,'act'=>$act,'all'=>'1'])) ?>"
           style="display:inline-block;padding:9px 20px;border-radius:10px;background:var(--ink,#0f172a);color:#fff;font-size:13px;font-weight:600;text-decoration:none">
          See all <?= $act_total ?> events
        </a>
      </div>
    <?php elseif ($act_expanded && $act_total > 10): ?>
      <div style="padding:14px 16px;text-align:center;border-top:1px solid #eef2f6">
        <a href="?<?= h(http_build_query(['tp'=>$tx_period,'act'=>$act])) ?>"
           style="display:inline-block;padding:9px 20px;border-radius:10px;background:#fff;border:1px solid #e2e8f0;color:var(--ink-3,#475569);font-size:13px;font-weight:600;text-decoration:none">
          Show less
        </a>
      </div>
    <?php endif; ?>
  <?php endif; ?>
</section>

<!-- Open Tickets + Redeemed Points windows are folded into the Activity feed above.
     (Open Tickets' all-time total still shows as the "Open Tickets" stat in the top row.) -->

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

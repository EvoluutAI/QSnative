<?php
require __DIR__ . '/_admin_bootstrap.php';
require_admin();

$today = gmdate('Y-m-d');
$start = $today . ' 00:00:00';
$end   = $today . ' 23:59:59';

$counts = [
    'items'       => (int)db()->query("SELECT COUNT(*) FROM items WHERE active=1")->fetchColumn(),
    'categories'  => (int)db()->query("SELECT COUNT(*) FROM categories WHERE active=1")->fetchColumn(),
    'users'       => (int)db()->query("SELECT COUNT(*) FROM users WHERE active=1")->fetchColumn(),
    'devices'     => (int)db()->query("SELECT COUNT(*) FROM devices")->fetchColumn(),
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

$recent = db()->query("
    SELECT t.id, t.total_cents, t.payment_type, t.status, t.client_created_at, u.name AS cashier
    FROM transactions t
    LEFT JOIN users u ON u.id = t.user_id
    ORDER BY t.client_created_at DESC LIMIT 8
")->fetchAll();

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
    <div class="stat__k"><span class="stat__icon">S</span> Staff</div>
    <div class="stat__v" data-count="<?= $counts['users'] ?>"><?= $counts['users'] ?></div>
  </div>
  <div class="stat">
    <div class="stat__k"><span class="stat__icon">D</span> Devices</div>
    <div class="stat__v" data-count="<?= $counts['devices'] ?>"><?= $counts['devices'] ?></div>
  </div>
</section>

<section class="section reveal reveal--2">
  <div class="section__head">
    <h2 class="section__title">
      Recent Transactions
      <span class="section__title__count"><?= count($recent) ?></span>
    </h2>
    <span class="section__no">As of <?= gmdate('H:i') ?> UTC</span>
  </div>
  <?php if (!$recent): ?>
    <div class="empty">
      <div class="empty__title">No transactions yet today</div>
      <p>Transactions will appear here when the Android app starts syncing.</p>
    </div>
  <?php else: ?>
  <div class="section__body section__body--flush">
    <table class="t">
      <thead><tr>
        <th>Time · UTC</th>
        <th>Cashier</th>
        <th>Method</th>
        <th>Status</th>
        <th class="right">Total</th>
        <th>Reference</th>
      </tr></thead>
      <tbody>
      <?php foreach ($recent as $r): ?>
        <tr>
          <td class="num"><?= h(date('H:i', strtotime($r['client_created_at']))) ?></td>
          <td><?= h($r['cashier'] ?? '—') ?></td>
          <td><span class="tag tag--<?= $r['payment_type']==='card'?'blue':'cyan' ?>"><?= h($r['payment_type']) ?></span></td>
          <td><span class="tag <?= $r['status']==='paid'?'tag--good':'tag--warn' ?>"><?= h($r['status']) ?></span></td>
          <td class="right price"><?= fmt_money((int)$r['total_cents']) ?></td>
          <td class="code"><?= h(substr($r['id'], 0, 8)) ?>…</td>
        </tr>
      <?php endforeach; ?>
      </tbody>
    </table>
  </div>
  <?php endif; ?>
</section>

<section class="reveal reveal--3" style="margin-top:32px">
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

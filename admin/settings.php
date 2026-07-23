<?php
require __DIR__ . '/_admin_bootstrap.php';
$me = require_admin();

if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    require_csrf();

    // Top-up amounts get a dedicated dollars editor; validate + store via the shared helper.
    if (isset($_POST['topup_denoms'])) {
        $cents = [];
        foreach (explode(',', (string)$_POST['topup_denoms']) as $d) {
            $d = trim($d);
            if ($d === '') continue;
            $cents[] = (int)round((float)str_replace([',', '$'], '', $d) * 100);
        }
        try {
            set_topup_denominations($cents);
        } catch (InvalidArgumentException $e) {
            flash($e->getMessage());
            header('Location: settings.php'); exit;
        }
    }

    // Open-ticket cap gets a dedicated dollars editor → stored as tab_limit_cents.
    if (isset($_POST['outstanding_cap'])) {
        $capRaw = trim(str_replace([',', '$'], '', (string)$_POST['outstanding_cap']));
        if ($capRaw === '' || !is_numeric($capRaw) || (float)$capRaw < 0) {
            flash('Open-ticket cap must be a dollar amount of $0 or more.');
            header('Location: settings.php'); exit;
        }
        db()->prepare("INSERT INTO settings (k, v) VALUES (?, ?) ON DUPLICATE KEY UPDATE v = VALUES(v)")
            ->execute([TAB_LIMIT_KEY, (string)(int)round((float)$capRaw * 100)]);
    }

    // Coin payments: two switches plus the coin rate, saved together.
    // Each switch posts a hidden '0' ahead of the checkbox — an unchecked box posts nothing at
    // all, so without it a switch could be turned on here but never off again. The part-coin
    // switch omits its hidden input while it is disabled, leaving the stored value alone.
    if (isset($_POST[POINTS_TENDER_KEY])) {
        $coinRaw = trim(str_replace([',', '$'], '', (string)($_POST['coin_value'] ?? '')));
        $coinCents = (int)round((float)$coinRaw * 100);
        if ($coinRaw === '' || !is_numeric($coinRaw) || $coinCents < 1) {
            flash('One coin must be worth at least $0.01.');
            header('Location: settings.php'); exit;
        }
        $before = [
            POINTS_TENDER_KEY   => points_tender_enabled(),
            POINTS_PARTIAL_KEY  => points_partial_enabled(),
            CENTS_PER_POINT_KEY => cents_per_point(),
        ];
        $after = [
            POINTS_TENDER_KEY   => in_array(strtolower((string)$_POST[POINTS_TENDER_KEY]), FLAG_TRUE, true),
            POINTS_PARTIAL_KEY  => array_key_exists(POINTS_PARTIAL_KEY, $_POST)
                ? in_array(strtolower((string)$_POST[POINTS_PARTIAL_KEY]), FLAG_TRUE, true)
                : $before[POINTS_PARTIAL_KEY],
            CENTS_PER_POINT_KEY => $coinCents,
        ];
        $coin = db()->prepare("INSERT INTO settings (k, v) VALUES (?, ?) ON DUPLICATE KEY UPDATE v = VALUES(v)");
        $coin->execute([POINTS_TENDER_KEY,   $after[POINTS_TENDER_KEY]  ? '1' : '0']);
        $coin->execute([POINTS_PARTIAL_KEY,  $after[POINTS_PARTIAL_KEY] ? '1' : '0']);
        $coin->execute([CENTS_PER_POINT_KEY, (string)$after[CENTS_PER_POINT_KEY]]);

        // Same shape as api/_bootstrap.php's audit(), which the admin doesn't include. These
        // switches decide whether customer value can move, so a change needs a name against it.
        if ($after !== $before) {
            db()->prepare("
                INSERT INTO audit_log (user_id, device_id, action, entity_type, entity_id, details_json)
                VALUES (?, NULL, 'settings_update', 'settings', ?, ?)")
                ->execute([(int)$me['id'], POINTS_TENDER_KEY,
                           json_encode(['before' => $before, 'after' => $after], JSON_UNESCAPED_UNICODE)]);
        }
    }

    $upd = db()->prepare("INSERT INTO settings (k, v) VALUES (?, ?) ON DUPLICATE KEY UPDATE v = VALUES(v)");
    foreach ($_POST as $k => $v) {
        if ($k === 'csrf' || $k === 'topup_denoms' || $k === 'outstanding_cap' || $k === 'coin_value') continue;
        if ($k === TOPUP_DENOMS_KEY || $k === TAB_LIMIT_KEY) continue;   // owned by the dedicated editors above
        if ($k === POINTS_TENDER_KEY || $k === POINTS_PARTIAL_KEY || $k === CENTS_PER_POINT_KEY) continue;
        if (!preg_match('/^[a-z0-9_]+$/', $k)) continue;
        $upd->execute([$k, (string)$v]);
    }
    flash('Settings saved.');
    header('Location: settings.php'); exit;
}

// Keys with their own editor below are kept out of the generic list, so nothing is
// editable in two places.
$owned = [TOPUP_DENOMS_KEY, TAB_LIMIT_KEY, POINTS_TENDER_KEY, POINTS_PARTIAL_KEY, CENTS_PER_POINT_KEY];
$rows = array_filter(
    db()->query("SELECT k, v FROM settings ORDER BY k")->fetchAll(),
    fn($r) => !in_array($r['k'], $owned, true)
);
$denomDollars = implode(', ', array_map(fn($c) => rtrim(rtrim(number_format($c / 100, 2), '0'), '.'), topup_denominations()));
// Always show money with two decimals (no trailing-zero stripping, no thousands comma).
$tabLimitDollars = number_format(tab_limit_cents() / 100, 2, '.', '');
$coinDollars     = number_format(cents_per_point() / 100, 2, '.', '');
$coinsOn         = points_tender_enabled();
$partialOn       = points_partial_enabled();

$labels = [
  'business_name'  => 'Business Name',
  'currency'       => 'Currency Code',
  'receipt_header' => 'Receipt Header',
  'receipt_footer' => 'Receipt Footer',
  'manager_pin_required_above_discount_cents' => 'Manager PIN Required Above (¢)',
];

layout_head('Settings');
?>

<div class="pagehead reveal">
  <div>
    <h1 class="pagehead__title">Settings</h1>
    <p class="pagehead__sub">Business information and operating preferences</p>
  </div>
</div>

<form method="post" class="reveal reveal--1">
  <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">

  <div class="section" style="margin-bottom:20px">
    <div class="section__head">
      <h2 class="section__title">Top-up amounts</h2>
      <span class="section__no">Fixed choices staff tap when adding credit</span>
    </div>
    <div class="section__body">
      <label class="lbl" for="topup_denoms" style="margin:0 0 6px">Amounts in dollars, comma-separated</label>
      <div style="display:flex;align-items:center;gap:8px;max-width:420px">
        <span style="font-size:20px;font-weight:700;color:var(--ink)"><?= h(currency_symbol()) ?></span>
        <input type="text" id="topup_denoms" name="topup_denoms" value="<?= h($denomDollars) ?>"
               placeholder="5, 10, 25, 50, 100" style="flex:1">
      </div>
      <p class="muted" style="font-size:12px;margin:8px 0 0">
        1–8 amounts, each between $1 and $10,000. These are the only top-up values the POS app will accept.
      </p>
    </div>
  </div>

  <div class="specsheet">
    <?php foreach ($rows as $r): ?>
      <div class="specrow">
        <div class="specrow__k">
          <?= h($labels[$r['k']] ?? str_replace('_', ' ', $r['k'])) ?>
        </div>
        <div class="specrow__v">
          <input type="text" name="<?= h($r['k']) ?>" value="<?= h($r['v']) ?>">
        </div>
      </div>
    <?php endforeach; ?>
  </div>

  <div class="section" style="margin-top:20px">
    <div class="section__head">
      <h2 class="section__title">Open-ticket cap</h2>
    </div>
    <div class="section__body">
      <label class="lbl" for="outstanding_cap" style="margin:0 0 6px">Maximum a customer's open ticket can reach</label>
      <div style="display:flex;align-items:center;gap:8px;max-width:420px">
        <span style="font-size:20px;font-weight:700;color:var(--ink)"><?= h(currency_symbol()) ?></span>
        <input type="text" id="outstanding_cap" name="outstanding_cap" value="<?= h($tabLimitDollars) ?>"
               placeholder="200" inputmode="decimal" style="flex:1">
      </div>
      <p class="muted" style="font-size:12px;margin:8px 0 0">
        A customer's open ticket (the running balance they owe) can grow up to this amount; beyond it, charges are declined until it's settled. Set to <strong>0</strong> to disable open tickets entirely.
      </p>
    </div>
  </div>

  <div class="section" style="margin-top:20px">
    <div class="section__head">
      <h2 class="section__title">Coin payments</h2>
      <span class="section__no">Let customers pay with the coins they have earned</span>
    </div>
    <div class="section__body">
      <div>
        <input type="hidden" name="<?= POINTS_TENDER_KEY ?>" value="0">
        <label class="switch">
          <input type="checkbox" name="<?= POINTS_TENDER_KEY ?>" value="1" class="switch__input" <?= $coinsOn ? 'checked' : '' ?>>
          <span class="switch__track"></span>
          <span class="switch__label">
            Enable coin payments
            <small>Staff can put a sale on a customer's coins instead of their money</small>
          </span>
        </label>
      </div>

      <div<?= $coinsOn ? '' : ' style="opacity:0.5"' ?>>
        <?php if ($coinsOn): /* while the master switch is off this control posts nothing at all,
                                so the stored choice survives untouched until coins are on again. */ ?>
          <input type="hidden" name="<?= POINTS_PARTIAL_KEY ?>" value="0">
        <?php endif; ?>
        <label class="switch">
          <input type="checkbox" name="<?= POINTS_PARTIAL_KEY ?>" value="1" class="switch__input"
                 <?= $partialOn ? 'checked' : '' ?> <?= $coinsOn ? '' : 'disabled' ?>>
          <span class="switch__track"></span>
          <span class="switch__label">
            Allow part-coin, part-money
            <small>Put some of the sale on coins and the rest on the tag's balance. Off means the coins have to cover the whole sale.</small>
          </span>
        </label>
        <?php if (!$coinsOn): ?>
          <p class="muted" style="font-size:12px;margin:0">Turn on coin payments to choose this.</p>
        <?php endif; ?>
      </div>

      <label class="lbl" for="coin_value" style="margin:14px 0 6px">What one coin is worth</label>
      <div style="display:flex;align-items:center;gap:8px;max-width:420px">
        <span style="font-size:20px;font-weight:700;color:var(--ink)"><?= h(currency_symbol()) ?></span>
        <input type="text" id="coin_value" name="coin_value" value="<?= h($coinDollars) ?>"
               placeholder="0.01" inputmode="decimal" style="flex:1">
      </div>
      <p class="muted" style="font-size:12px;margin:8px 0 0">
        At least <strong>$0.01</strong>. Every sale keeps the rate it was rung up at, so changing this never re-prices past sales.
      </p>
    </div>
  </div>

  <div class="btn-row" style="justify-content:flex-end;margin-top:24px">
    <button class="btn" type="submit">Save Settings</button>
  </div>
</form>

<div class="divider reveal reveal--2"></div>

<section class="reveal reveal--2">
  <div class="section">
    <div class="section__head">
      <h2 class="section__title">Export report</h2>
      <span class="section__no">Download a CSV for a chosen period</span>
    </div>
    <div class="section__body">
      <form method="get" action="export.php" style="display:flex;flex-wrap:wrap;align-items:flex-end;gap:14px">
        <label style="display:flex;flex-direction:column;gap:4px">
          <span class="lbl" style="margin:0">Period</span>
          <select name="tp">
            <option value="day">Today</option>
            <option value="week">Last 7 days</option>
            <option value="month">Last 30 days</option>
            <option value="year">Last 12 months</option>
            <option value="all">All time</option>
          </select>
        </label>
        <label style="display:flex;flex-direction:column;gap:4px">
          <span class="lbl" style="margin:0">Transactions status</span>
          <select name="st">
            <option value="all">All</option>
            <option value="paid">Paid only</option>
            <option value="owed">Owed only</option>
          </select>
        </label>
        <button class="btn" type="submit" name="type" value="transactions">Download transactions</button>
        <button class="btn btn--ghost" type="submit" name="type" value="summary">Download sales summary</button>
      </form>
      <p class="muted" style="font-size:12px;margin:12px 0 0">
        <strong>Transactions</strong> = one row per sale (date, cashier, customer, tag, total, owed).
        <strong>Sales summary</strong> = period totals plus breakdowns by cashier and item. The status
        filter applies to the transactions export only.
      </p>
    </div>
  </div>
</section>

<div class="divider reveal reveal--2"></div>

<section class="reveal reveal--3">
  <div class="section">
    <div class="section__head">
      <h2 class="section__title">A note on the system</h2>
      <span class="section__no">For reference</span>
    </div>
    <div class="section__body">
      <p style="font-size:14px;color:var(--ink-3);max-width:680px;margin:0;line-height:1.6">
        All prices are stored in <strong style="color:var(--ink)">integer cents</strong>, never floats — the way every credible POS in the world stores money. Anguilla applies no general sales tax, so the default rate is <strong style="color:var(--ink)">zero</strong>. Tax can still be configured per item should the need arise.
      </p>
      <p class="mono" style="font-size:11.5px;color:var(--mute);margin:14px 0 0">GetQuick POS · Built <?= gmdate('Y') ?></p>
    </div>
  </div>
</section>

<?php layout_foot();

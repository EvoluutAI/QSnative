<?php
require __DIR__ . '/_admin_bootstrap.php';
require_admin();

if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    require_csrf();
    $upd = db()->prepare("INSERT INTO settings (k, v) VALUES (?, ?) ON DUPLICATE KEY UPDATE v = VALUES(v)");
    foreach ($_POST as $k => $v) {
        if ($k === 'csrf') continue;
        if (!preg_match('/^[a-z0-9_]+$/', $k)) continue;
        $upd->execute([$k, (string)$v]);
    }
    flash('Settings saved.');
    header('Location: settings.php'); exit;
}

$rows = db()->query("SELECT k, v FROM settings ORDER BY k")->fetchAll();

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

  <div class="btn-row" style="justify-content:flex-end;margin-top:24px">
    <button class="btn" type="submit">Save Settings</button>
  </div>
</form>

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

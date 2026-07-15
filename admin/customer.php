<?php
require __DIR__ . '/_admin_bootstrap.php';
require_admin();  // managers + admins

// All mutations POST to customers.php (shared handlers) with back_id → they return here.
$id   = (int)($_GET['id'] ?? 0);
$cust = $id > 0 ? customer_by_id($id) : null;
if (!$cust) {
    flash('Customer not found.');
    header('Location: customers.php'); exit;
}

// The customer's active wristband (one-band rule → at most one).
$bandStmt = db()->prepare("SELECT keyfob, balance_cents, points_balance, active
    FROM wristband_accounts WHERE customer_id = ? AND active = 1 ORDER BY keyfob LIMIT 1");
$bandStmt->execute([$id]);
$band = $bandStmt->fetch();

// Spare bands to link (unassigned + active) — only needed when they hold none.
$spares = $band ? [] : db()->query("SELECT keyfob, balance_cents FROM wristband_accounts
    WHERE customer_id IS NULL AND active = 1 ORDER BY keyfob")->fetchAll();

$reach = array_filter([$cust['email'] ? 'email' : null, $cust['phone'] ? 'SMS' : null]);

layout_head('Customer · ' . $cust['name']);
?>

<div class="pagehead reveal">
  <div>
    <h1 class="pagehead__title"><?= h($cust['name']) ?></h1>
    <p class="pagehead__sub">Customer profile · #<?= $id ?></p>
  </div>
  <a class="btn btn--ghost" href="customers.php">&larr; All customers</a>
</div>

<div style="display:grid;grid-template-columns:minmax(0,1.3fr) minmax(0,1fr);gap:22px;align-items:start">

  <!-- ===== Details (editable — highlight + confirm) ===== -->
  <section class="section reveal reveal--1">
    <div class="section__head">
      <h2 class="section__title">Details</h2>
      <span class="section__no">Edit a field, then Save — you'll be asked to confirm</span>
    </div>
    <div class="section__body">
      <form method="post" action="customers.php" enctype="multipart/form-data" class="js-edit js-confirm"
            data-confirm-msg="Save changes to <?= h($cust['name']) ?>?">
        <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
        <input type="hidden" name="action" value="update">
        <input type="hidden" name="id" value="<?= $id ?>">
        <input type="hidden" name="back_id" value="<?= $id ?>">

        <label style="display:block;margin-bottom:14px">
          <span class="lbl">Name</span>
          <input type="text" name="name" value="<?= h($cust['name']) ?>" placeholder="Full name" required style="width:100%">
        </label>
        <label style="display:block;margin-bottom:14px">
          <span class="lbl">Email <span class="muted">(optional)</span></span>
          <input type="email" name="email" value="<?= h($cust['email']) ?>" placeholder="name@example.com" style="width:100%">
        </label>
        <label style="display:block;margin-bottom:14px">
          <span class="lbl">Phone <span class="muted">(optional)</span></span>
          <input type="text" name="phone" value="<?= h($cust['phone']) ?>" placeholder="+1 264 555 0123" style="width:100%">
        </label>
        <label style="display:block;margin-bottom:16px">
          <span class="lbl">Photo <span class="muted">(optional — replaces current)</span></span>
          <input type="file" name="photo" accept="image/*">
        </label>
        <button class="btn" type="submit">Save changes</button>
      </form>
    </div>
  </section>

  <!-- ===== Status + Wristband ===== -->
  <div style="display:flex;flex-direction:column;gap:22px">

    <section class="section reveal reveal--2">
      <div class="section__head"><h2 class="section__title">Status</h2></div>
      <div class="section__body">
        <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:16px">
          <div>
            <div class="lbl" style="margin:0">Active</div>
            <div class="muted" style="font-size:12px"><?= $cust['active'] ? 'Can transact' : 'Disabled' ?></div>
          </div>
          <form method="post" action="customers.php" class="js-confirm" data-confirm-msg="<?= $cust['active'] ? 'Deactivate' : 'Activate' ?> <?= h($cust['name']) ?>?">
            <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
            <input type="hidden" name="action" value="toggle_active">
            <input type="hidden" name="id" value="<?= $id ?>">
            <input type="hidden" name="back_id" value="<?= $id ?>">
            <button type="submit" class="toggle-btn <?= $cust['active'] ? 'is-on' : '' ?>" aria-label="Toggle active"></button>
          </form>
        </div>
        <div style="display:flex;align-items:center;justify-content:space-between">
          <div>
            <div class="lbl" style="margin:0">OK to contact</div>
            <div class="muted" style="font-size:12px"><?= $reach ? h(implode(' · ', $reach)) : 'no email or phone' ?></div>
          </div>
          <form method="post" action="customers.php" class="js-confirm" data-confirm-msg="Change contact preference for <?= h($cust['name']) ?>?">
            <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
            <input type="hidden" name="action" value="toggle_contactable">
            <input type="hidden" name="id" value="<?= $id ?>">
            <input type="hidden" name="back_id" value="<?= $id ?>">
            <button type="submit" class="toggle-btn <?= $cust['contactable'] ? 'is-on' : '' ?>" aria-label="Toggle contact opt-in"></button>
          </form>
        </div>
      </div>
    </section>

    <section class="section reveal reveal--3">
      <div class="section__head">
        <h2 class="section__title">Wristband</h2>
        <span class="section__no">One per customer</span>
      </div>
      <div class="section__body">
        <?php if ($band): ?>
          <div style="display:flex;align-items:center;gap:10px;margin-bottom:6px">
            <span class="mono" style="font-size:15px;font-weight:600"><?= h($band['keyfob']) ?></span>
            <span class="tag <?= (int)$band['active'] === 1 ? 'tag--good' : '' ?>"><?= (int)$band['active'] === 1 ? 'active' : 'inactive' ?></span>
          </div>
          <div class="muted" style="font-size:13px;margin-bottom:16px">
            Balance <?= fmt_money((int)$band['balance_cents']) ?> · <?= (int)$band['points_balance'] ?> pts
            · <a href="wristbands.php?keyfob=<?= h($band['keyfob']) ?>">view history</a>
          </div>
          <form method="post" action="customers.php" class="js-confirm"
                data-confirm-msg="Remove wristband <?= h($band['keyfob']) ?> from <?= h($cust['name']) ?>? Its balance and points are kept.">
            <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
            <input type="hidden" name="action" value="unlink_fob">
            <input type="hidden" name="keyfob" value="<?= h($band['keyfob']) ?>">
            <input type="hidden" name="back_id" value="<?= $id ?>">
            <button type="submit" class="btn btn--danger btn--small">Remove wristband</button>
          </form>
        <?php elseif ($spares): ?>
          <p class="muted" style="font-size:13px;margin:0 0 12px">
            Link a spare band below, or issue a new one by tapping a blank band on the Android device.
          </p>
          <form method="post" action="customers.php" class="js-confirm" data-confirm-msg="Link the selected wristband to <?= h($cust['name']) ?>?"
                style="display:flex;gap:8px;flex-wrap:wrap;align-items:flex-end">
            <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
            <input type="hidden" name="action" value="link_fob">
            <input type="hidden" name="id" value="<?= $id ?>">
            <input type="hidden" name="back_id" value="<?= $id ?>">
            <label style="display:flex;flex-direction:column;gap:4px;flex:1;min-width:180px">
              <span class="lbl" style="margin:0">Spare wristband</span>
              <select name="keyfob" required>
                <option value="" disabled selected>Choose a band…</option>
                <?php foreach ($spares as $s): ?>
                  <option value="<?= h($s['keyfob']) ?>"><?= h($s['keyfob']) ?> — <?= fmt_money((int)$s['balance_cents']) ?></option>
                <?php endforeach; ?>
              </select>
            </label>
            <button class="btn" type="submit">Link wristband</button>
          </form>
        <?php else: ?>
          <p class="muted" style="font-size:13px;margin:0">
            No wristband yet. Issue one by tapping a blank band on the Android device &rarr;
            <strong>Assign to Customer</strong>. (No spare bands are in the pool right now.)
          </p>
        <?php endif; ?>
      </div>
    </section>

  </div>
</div>

<?php layout_foot();

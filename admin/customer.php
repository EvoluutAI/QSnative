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

// All of the customer's tags (active first). The one-tag rule caps ACTIVE
// tags at one, but deactivated tags can linger — show them all so none get
// stranded now that the standalone Tags page is gone.
$tagStmt = db()->prepare("SELECT id, tag_uid, customer_id, holder_name, balance_cents, points_balance, active
    FROM tag_accounts WHERE customer_id = ? ORDER BY active DESC, tag_uid");
$tagStmt->execute([$id]);
$tags = $tagStmt->fetchAll();
$tag  = null;
foreach ($tags as $b) { if ((int)$b['active'] === 1) { $tag = $b; break; } }

// Spare tags to link (unassigned + active) — only needed when they hold none active.
$spares = $tag ? [] : db()->query("SELECT tag_uid, balance_cents FROM tag_accounts
    WHERE customer_id IS NULL AND active = 1 ORDER BY tag_uid")->fetchAll();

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

  <!-- ===== Status + Tag ===== -->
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
        <h2 class="section__title">Tag</h2>
        <span class="section__no">One per customer</span>
      </div>
      <div class="section__body">
        <?php if ($tag): ?>
          <div style="display:flex;align-items:center;gap:10px;margin-bottom:6px">
            <span class="mono" style="font-size:15px;font-weight:600"><?= h($tag['tag_uid']) ?></span>
            <span class="tag <?= (int)$tag['active'] === 1 ? 'tag--good' : '' ?>"><?= (int)$tag['active'] === 1 ? 'active' : 'inactive' ?></span>
          </div>
          <div class="muted" style="font-size:13px;margin-bottom:16px">
            Balance <?= fmt_money((int)$tag['balance_cents']) ?> · <?= (int)$tag['points_balance'] ?> pts
            · <a href="#tag-history">history &darr;</a>
            <?php if ((int)$tag['balance_cents'] < 0): ?>
              <span class="tag tag--bad">Open ticket · <?= fmt_money(-(int)$tag['balance_cents']) ?> owed</span>
            <?php endif; ?>
          </div>
          <form method="post" action="customers.php" class="js-confirm"
                data-confirm-msg="Remove tag <?= h($tag['tag_uid']) ?> from <?= h($cust['name']) ?>? Its balance and points are kept.">
            <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
            <input type="hidden" name="action" value="unlink_tag">
            <input type="hidden" name="tag_uid" value="<?= h($tag['tag_uid']) ?>">
            <input type="hidden" name="back_id" value="<?= $id ?>">
            <button type="submit" class="btn btn--danger btn--small">Remove tag</button>
          </form>
        <?php elseif ($spares): ?>
          <p class="muted" style="font-size:13px;margin:0 0 12px">
            Link a spare tag below, or issue a new one by tapping a blank tag on the Android device.
          </p>
          <form method="post" action="customers.php" class="js-confirm" data-confirm-msg="Link the selected tag to <?= h($cust['name']) ?>?"
                style="display:flex;gap:8px;flex-wrap:wrap;align-items:flex-end">
            <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
            <input type="hidden" name="action" value="link_tag">
            <input type="hidden" name="id" value="<?= $id ?>">
            <input type="hidden" name="back_id" value="<?= $id ?>">
            <label style="display:flex;flex-direction:column;gap:4px;flex:1;min-width:180px">
              <span class="lbl" style="margin:0">Spare tag</span>
              <select name="tag_uid" required>
                <option value="" disabled selected>Choose a tag…</option>
                <?php foreach ($spares as $s): ?>
                  <option value="<?= h($s['tag_uid']) ?>"><?= h($s['tag_uid']) ?> — <?= fmt_money((int)$s['balance_cents']) ?></option>
                <?php endforeach; ?>
              </select>
            </label>
            <button class="btn" type="submit">Link tag</button>
          </form>
        <?php else: ?>
          <p class="muted" style="font-size:13px;margin:0">
            No tag yet. Issue one by tapping a blank tag on the Android device &rarr;
            <strong>Assign to Customer</strong>. (No spare tags are in the pool right now.)
          </p>
        <?php endif; ?>
      </div>
    </section>

  </div>
</div>

<?php
// This customer's reward redemptions — a dedicated, compact "See more" window placed above the
// verbose per-tag ledgers so it's glanceable (the same redeems also appear in each tag's Points
// ledger below). Scoped to this customer; overflow-contained; drops the redundant Customer column.
$rp_customer_id = $id;
include __DIR__ . '/_redeemed_points.php';
?>

<?php if ($tags): ?>
  <?php foreach ($tags as $i => $b): ?>
    <section class="section reveal reveal--4" <?= $i === 0 ? 'id="tag-history"' : '' ?> style="margin-top:22px">
      <div class="section__head">
        <h2 class="section__title">History</h2>
        <span class="section__no">
          Tag <?= h($b['tag_uid']) ?> · <?= (int)$b['active'] === 1 ? 'active' : 'deactivated' ?>
        </span>
      </div>
      <?php $tag = $b; $backHidden = '<input type="hidden" name="back_id" value="' . $id . '">';
            include __DIR__ . '/_tag_detail.php'; ?>
    </section>
  <?php endforeach; ?>
<?php endif; ?>

<?php layout_foot();

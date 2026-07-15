<?php
/**
 * Shared wristband (band-account) admin panel — adjust balance/points with an
 * audited reason, toggle the band active, and view the full money + points
 * ledger for one band. Used from BOTH customer.php (a customer's linked band)
 * and customers.php (the unassigned-band drill-down). The standalone Wristbands
 * page was merged into the Customers area, so this is the one place that logic lives.
 *
 * Expects in scope before include:
 *   $band       — a wristband_accounts row: id, keyfob, holder_name, balance_cents,
 *                 points_balance, active, customer_id
 *   $backHidden — HTML hidden input(s) telling customers.php where to redirect after
 *                 a POST (back_id=<customer> for a profile, back_band=<keyfob> for the
 *                 unassigned drill-down).
 */
$bandId   = (int)$band['id'];
$keyfob   = (string)$band['keyfob'];
$assigned = $band['customer_id'] !== null;

$ledger = db()->prepare("
    SELECT l.*, u.name AS staff
    FROM wristband_ledger l
    LEFT JOIN users u ON u.id = l.user_id
    WHERE l.keyfob = ? ORDER BY l.id DESC LIMIT 200");
$ledger->execute([$keyfob]);
$ledger = $ledger->fetchAll();

$prows = db()->prepare("
    SELECT l.*, u.name AS staff, a.name AS activity_name, rw.name AS reward_name
    FROM points_ledger l
    LEFT JOIN users u      ON u.id  = l.user_id
    LEFT JOIN activities a ON a.id  = l.activity_id
    LEFT JOIN rewards rw   ON rw.id = l.reward_id
    WHERE l.keyfob = ? ORDER BY l.id DESC LIMIT 200");
$prows->execute([$keyfob]);
$pointsLedger = $prows->fetchAll();
?>
<div class="section__body">
  <form method="post" action="customers.php" class="js-edit js-confirm inline-form"
        data-confirm-msg="Save changes to wristband <?= h($keyfob) ?>?" style="flex-wrap:wrap;gap:12px;align-items:flex-end">
    <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
    <input type="hidden" name="action" value="adjust_band">
    <input type="hidden" name="band_id" value="<?= $bandId ?>">
    <?= $backHidden ?>
    <?php if (!$assigned): ?>
      <label style="display:flex;flex-direction:column;gap:4px;min-width:160px">
        <span class="lbl" style="margin:0">Holder name</span>
        <input type="text" name="holder_name" value="<?= h((string)$band['holder_name']) ?>" placeholder="— no profile —">
      </label>
    <?php endif; ?>
    <label style="display:flex;flex-direction:column;gap:4px">
      <span class="lbl" style="margin:0">Balance ($)</span>
      <input type="text" inputmode="decimal" name="balance"
             value="<?= number_format($band['balance_cents'] / 100, 2, '.', '') ?>"
             style="width:120px;font-family:'JetBrains Mono',monospace;font-weight:600">
    </label>
    <label style="display:flex;flex-direction:column;gap:4px">
      <span class="lbl" style="margin:0">Points</span>
      <input type="number" name="points" min="0" step="1" value="<?= (int)$band['points_balance'] ?>"
             style="width:100px;font-family:'JetBrains Mono',monospace;font-weight:600">
    </label>
    <label style="display:flex;flex-direction:column;gap:4px;flex:1;min-width:160px">
      <span class="lbl" style="margin:0">Reason <span class="muted">(optional)</span></span>
      <input type="text" name="note" placeholder="e.g. refund, correction">
    </label>
    <button class="btn" type="submit">Save adjustment</button>
  </form>

  <div style="display:flex;align-items:center;gap:10px;margin-top:14px">
    <span class="lbl" style="margin:0">Band active</span>
    <button form="band-tog-<?= $bandId ?>" type="submit" class="toggle-btn <?= $band['active'] ? 'is-on' : '' ?>"
            aria-label="Toggle band active"></button>
    <span class="muted" style="font-size:12px"><?= $band['active'] ? 'Can transact' : 'Deactivated' ?></span>
  </div>
  <form id="band-tog-<?= $bandId ?>" method="post" action="customers.php" class="js-confirm" style="display:none"
        data-confirm-msg="Turn wristband <?= h($keyfob) ?> <?= $band['active'] ? 'inactive' : 'active' ?>?">
    <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
    <input type="hidden" name="action" value="toggle_band">
    <input type="hidden" name="band_id" value="<?= $bandId ?>">
    <?= $backHidden ?>
  </form>
</div>

<div class="section__head" style="margin-top:22px">
  <h2 class="section__title">Money history</h2>
  <span class="section__no">Top-ups · charges · adjustments</span>
</div>
<table class="t">
  <thead><tr>
    <th>When · UTC</th><th>Type</th><th class="right">Amount</th>
    <th class="right">Balance after</th><th>Staff</th><th>Note</th>
  </tr></thead>
  <tbody>
  <?php if (!$ledger): ?>
    <tr><td colspan="6" class="muted" style="padding:20px">No money activity yet.</td></tr>
  <?php else: foreach ($ledger as $r): $amt = (int)$r['amount_cents']; ?>
    <tr>
      <td class="mono" style="font-size:12px"><?= h(date('M j, H:i', strtotime($r['created_at']))) ?></td>
      <td><span class="tag <?= $r['type']==='charge'?'tag--blue':($r['type']==='topup'?'tag--good':'') ?>"><?= h($r['type']) ?></span></td>
      <td class="right price" style="color:<?= $amt < 0 ? 'var(--bad,#dc2626)' : 'var(--good,#16a34a)' ?>">
        <?= ($amt >= 0 ? '+' : '−') . ltrim(fmt_money(abs($amt)), '$') ?>
      </td>
      <td class="right price"><?= fmt_money((int)$r['balance_after_cents']) ?></td>
      <td><?= h($r['staff'] ?? '—') ?></td>
      <td class="muted" style="font-size:12px"><?= h($r['note'] ?? '') ?></td>
    </tr>
  <?php endforeach; endif; ?>
  </tbody>
</table>

<div class="section__head" style="margin-top:22px">
  <h2 class="section__title">Points history</h2>
  <span class="section__no">Earn · redeem · adjustments</span>
</div>
<table class="t">
  <thead><tr>
    <th>When · UTC</th><th>Type</th><th class="right">Points</th>
    <th class="right">Balance after</th><th>Detail</th><th>Staff</th>
  </tr></thead>
  <tbody>
  <?php if (!$pointsLedger): ?>
    <tr><td colspan="6" class="muted" style="padding:20px">No points activity yet.</td></tr>
  <?php else: foreach ($pointsLedger as $r): $pd = (int)$r['points_delta'];
        $detail = $r['activity_name'] ?? $r['reward_name'] ?? $r['note'] ?? ''; ?>
    <tr>
      <td class="mono" style="font-size:12px"><?= h(date('M j, H:i', strtotime($r['created_at']))) ?></td>
      <td><span class="tag <?= $r['type']==='earn'?'tag--good':($r['type']==='redeem'||$r['type']==='spend'?'tag--blue':'') ?>"><?= h($r['type']) ?></span></td>
      <td class="right price" style="color:<?= $pd < 0 ? 'var(--bad,#dc2626)' : 'var(--good,#16a34a)' ?>">
        <?= ($pd >= 0 ? '+' : '−') . abs($pd) ?>
      </td>
      <td class="right price"><?= (int)$r['points_after'] ?></td>
      <td class="muted" style="font-size:12px"><?= h($detail) ?></td>
      <td><?= h($r['staff'] ?? '—') ?></td>
    </tr>
  <?php endforeach; endif; ?>
  </tbody>
</table>

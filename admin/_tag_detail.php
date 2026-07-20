<?php
/**
 * Shared tag (tag-account) admin panel — adjust balance/points with an
 * audited reason, toggle the tag active, and view the full money + points
 * ledger for one tag. Used from BOTH customer.php (a customer's linked tag)
 * and customers.php (the unassigned-tag drill-down). The standalone Tags
 * page was merged into the Customers area, so this is the one place that logic lives.
 *
 * Expects in scope before include:
 *   $tag        — a tag_accounts row: id, tag_uid, holder_name, balance_cents,
 *                 points_balance, active, customer_id
 *   $backHidden — HTML hidden input(s) telling customers.php where to redirect after
 *                 a POST (back_id=<customer> for a profile, back_tag=<tag_uid> for the
 *                 unassigned drill-down).
 */
$tagId    = (int)$tag['id'];
$tagUid   = (string)$tag['tag_uid'];
$assigned = $tag['customer_id'] !== null;

$ledger = db()->prepare("
    SELECT l.*, u.name AS staff
    FROM tag_ledger l
    LEFT JOIN users u ON u.id = l.user_id
    WHERE l.tag_uid = ? ORDER BY l.id DESC LIMIT 200");
$ledger->execute([$tagUid]);
$ledger = $ledger->fetchAll();

// Line items for any charge that links to a sale — so each open-ticket charge row shows
// what was bought, matching the app's itemized ledger (same join as api/accounts/ledger.php).
$txIds = [];
foreach ($ledger as $r) {
    if (!empty($r['transaction_id'])) $txIds[$r['transaction_id']] = true;
}
$itemsByTx = [];
if ($txIds) {
    $ids = array_keys($txIds);
    $ph  = implode(',', array_fill(0, count($ids), '?'));
    $li  = db()->prepare("
        SELECT transaction_id, name_snapshot, qty, line_total_cents
        FROM transaction_items
        WHERE transaction_id IN ($ph)
        ORDER BY id");
    $li->execute($ids);
    foreach ($li->fetchAll() as $row) $itemsByTx[$row['transaction_id']][] = $row;
}

$prows = db()->prepare("
    SELECT l.*, u.name AS staff, a.name AS activity_name, rw.name AS reward_name
    FROM points_ledger l
    LEFT JOIN users u      ON u.id  = l.user_id
    LEFT JOIN activities a ON a.id  = l.activity_id
    LEFT JOIN rewards rw   ON rw.id = l.reward_id
    WHERE l.tag_uid = ? ORDER BY l.id DESC LIMIT 200");
$prows->execute([$tagUid]);
$pointsLedger = $prows->fetchAll();
?>
<div class="section__body">
  <div style="display:flex;align-items:center;gap:10px">
    <span class="lbl" style="margin:0">Tag active</span>
    <button form="tag-tog-<?= $tagId ?>" type="submit" class="toggle-btn <?= $tag['active'] ? 'is-on' : '' ?>"
            aria-label="Toggle tag active"></button>
    <span class="muted" style="font-size:12px"><?= $tag['active'] ? 'Can transact' : 'Deactivated' ?></span>
  </div>
  <form id="tag-tog-<?= $tagId ?>" method="post" action="customers.php" class="js-confirm" style="display:none"
        data-confirm-msg="Turn tag <?= h($tagUid) ?> <?= $tag['active'] ? 'inactive' : 'active' ?>?">
    <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
    <input type="hidden" name="action" value="toggle_tag">
    <input type="hidden" name="tag_id" value="<?= $tagId ?>">
    <?= $backHidden ?>
  </form>
</div>

<div class="section__head" style="margin-top:22px">
  <h2 class="section__title">Money
    <?php if ((int)$tag['balance_cents'] < 0): ?>
      <span class="tag tag--bad">Open ticket · <?= fmt_money(-(int)$tag['balance_cents']) ?> owed</span>
    <?php endif; ?>
  </h2>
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
  <?php else: foreach ($ledger as $r): $amt = (int)$r['amount_cents'];
        $lines = $r['transaction_id'] ? ($itemsByTx[$r['transaction_id']] ?? []) : []; ?>
    <tr>
      <td class="mono" style="font-size:12px"><?= h(date('M j, H:i', strtotime($r['created_at']))) ?></td>
      <td><span class="tag <?= $r['type']==='charge'?'tag--blue':($r['type']==='topup'?'tag--good':'') ?>"><?= h($r['type']) ?></span></td>
      <td class="right price" style="color:<?= $amt < 0 ? 'var(--bad,#dc2626)' : 'var(--good,#16a34a)' ?>">
        <?= ($amt >= 0 ? '+' : '−') . ltrim(fmt_money(abs($amt)), '$') ?>
      </td>
      <td class="right price"><?= fmt_money((int)$r['balance_after_cents']) ?></td>
      <td><?= h($r['staff'] ?? '—') ?></td>
      <td class="muted" style="font-size:12px">
        <?php if ($lines): ?>
          <?php foreach ($lines as $it): ?>
            <div><?= (int)$it['qty'] ?>× <?= h($it['name_snapshot']) ?> · <?= fmt_money((int)$it['line_total_cents']) ?></div>
          <?php endforeach; ?>
        <?php else: ?>
          <?= h($r['note'] ?? '') ?>
        <?php endif; ?>
      </td>
    </tr>
  <?php endforeach; endif; ?>
  </tbody>
</table>

<div class="section__head" style="margin-top:22px">
  <h2 class="section__title">Points</h2>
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

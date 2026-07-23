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

$prows = db()->prepare("
    SELECT l.*, u.name AS staff, a.name AS activity_name, rw.name AS reward_name
    FROM points_ledger l
    LEFT JOIN users u      ON u.id  = l.user_id
    LEFT JOIN activities a ON a.id  = l.activity_id
    LEFT JOIN rewards rw   ON rw.id = l.reward_id
    WHERE l.tag_uid = ? ORDER BY l.id DESC LIMIT 200");
$prows->execute([$tagUid]);
$pointsLedger = $prows->fetchAll();

// Line items for any row that links to a sale — so each open-ticket charge and each
// coin payment shows what was bought, matching the app's itemized ledger (same join as
// api/accounts/ledger.php). A sale paid entirely in coins has no money row to carry it.
$txIds = [];
foreach ([$ledger, $pointsLedger] as $rows) {
    foreach ($rows as $r) {
        if (!empty($r['transaction_id'])) $txIds[$r['transaction_id']] = true;
    }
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
$lineSummary = fn(?string $txId) => isset($itemsByTx[$txId])
    ? implode(' · ', array_map(fn($it) => (int)$it['qty'] . '× ' . $it['name_snapshot'], $itemsByTx[$txId]))
    : '';
?>
<?php if (empty($hide_tag_toggle)): /* hidden on the customer profile — the Status card's
                                       Active toggle covers it there; shown on the unassigned-tag
                                       drill-down, where it's the only (de)activation control. */ ?>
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
<?php endif; ?>

<div class="section__head"<?= empty($hide_tag_toggle) ? ' style="margin-top:22px"' : '' ?>>
  <h2 class="section__title">Transactions
    <?php if ((int)$tag['balance_cents'] < 0): ?>
      <span class="tag tag--bad">Open ticket · <?= fmt_money(-(int)$tag['balance_cents']) ?> owed</span>
    <?php endif; ?>
  </h2>
  <span class="section__no">Tag <?= h($tagUid) ?> · <?= $tag['active'] ? 'active' : 'deactivated' ?> · money &amp; points, newest first</span>
</div>
<?php
// Merge the money ledger and the points ledger into one time-ordered feed. Money rows show a $
// amount + $ balance; points rows show a pts amount + pts balance — the unit disambiguates them.
$feed = [];
foreach ($ledger as $r) {
    $detail = $lineSummary($r['transaction_id']) ?: (string)($r['note'] ?? '');
    $feed[] = ['ts' => $r['created_at'], 'kind' => 'money', 'type' => $r['type'],
               'delta' => (int)$r['amount_cents'], 'balance' => (int)$r['balance_after_cents'],
               'detail' => $detail, 'staff' => $r['staff']];
}
foreach ($pointsLedger as $r) {
    $detail = $lineSummary($r['transaction_id']) ?: ($r['activity_name'] ?? $r['reward_name'] ?? $r['note'] ?? '');
    $feed[] = ['ts' => $r['created_at'], 'kind' => 'points', 'type' => $r['type'],
               'delta' => (int)$r['points_delta'], 'balance' => (int)$r['points_after'],
               'detail' => $detail, 'staff' => $r['staff']];
}
usort($feed, fn($a, $b) => strcmp((string)$b['ts'], (string)$a['ts']));
?>
<table class="t">
  <thead><tr>
    <th>When · UTC</th><th>Type</th><th class="right">Amount</th>
    <th class="right">Balance after</th><th>Detail</th><th>Staff</th>
  </tr></thead>
  <tbody>
  <?php if (!$feed): ?>
    <tr><td colspan="6" class="muted" style="padding:20px">No activity on this tag yet.</td></tr>
  <?php else: foreach ($feed as $r):
        $isMoney = $r['kind'] === 'money';
        $d = (int)$r['delta'];
        $typeClass = in_array($r['type'], ['topup','earn'], true) ? 'tag--good'
                   : (in_array($r['type'], ['charge','redeem','spend'], true) ? 'tag--blue' : '');
        // 'spend' is the ledger's own word for a coin payment; staff only ever hear "coins".
        $typeLabel = $r['type'] === 'spend' ? 'coins' : $r['type']; ?>
    <tr>
      <td class="mono" style="font-size:12px"><?= h(date('M j, H:i', strtotime($r['ts']))) ?></td>
      <td><span class="tag <?= $typeClass ?>"><?= h($typeLabel) ?></span></td>
      <td class="right price" style="color:<?= $d < 0 ? 'var(--bad,#dc2626)' : 'var(--good,#16a34a)' ?>">
        <?php if ($isMoney): ?>
          <?= ($d >= 0 ? '+' : '−') . fmt_money(abs($d)) ?>
        <?php else: ?>
          <?= ($d >= 0 ? '+' : '−') . abs($d) ?> pts
        <?php endif; ?>
      </td>
      <td class="right price"><?= $isMoney ? fmt_money((int)$r['balance']) : ((int)$r['balance'] . ' pts') ?></td>
      <td class="muted" style="font-size:12px"><?= h($r['detail']) ?></td>
      <td><?= h($r['staff'] ?? '—') ?></td>
    </tr>
  <?php endforeach; endif; ?>
  </tbody>
</table>

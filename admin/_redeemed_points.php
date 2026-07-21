<?php
/**
 * Shared "Redeemed Points" window — recent reward redemptions from points_ledger (type='redeem').
 * Included by the Dashboard (under Open Tickets), rewards.php (under the rewards list), and
 * customer.php (scoped to one customer). Expects _admin_bootstrap already loaded.
 *
 * Optional in scope before include:
 *   $rp_customer_id  — when set, list only redemptions on tags currently linked to this customer
 *                      (and the redundant "Customer" column is dropped).
 *   $redeemed_reveal — entrance-animation class (default reveal--4).
 */
$redeemed_reveal = $redeemed_reveal ?? 'reveal--4';
$rp_customer_id  = isset($rp_customer_id) ? (int) $rp_customer_id : null;
$rp_scoped       = $rp_customer_id !== null;
$rp_since        = isset($rp_since) ? (string) $rp_since : null;   // period lower-bound (dashboard only)
$rp_expanded     = (($_GET['rp_all'] ?? '') === '1');   // "See more" toggle
$rp_limit        = $rp_expanded ? 500 : 10;

// type='redeem', optionally narrowed to one customer's tags and/or a period. (tag_uid is unique in
// tag_accounts, so the LEFT JOIN never fans out the count.)
$rp_cond = "pl.type = 'redeem'"
    . ($rp_scoped ? " AND ta.customer_id = :cid" : "")
    . ($rp_since !== null ? " AND pl.created_at >= :since" : "");

$rp_countStmt = db()->prepare("
    SELECT COUNT(*)
    FROM points_ledger pl
    LEFT JOIN tag_accounts ta ON ta.tag_uid = pl.tag_uid
    WHERE $rp_cond");
if ($rp_scoped) $rp_countStmt->bindValue(':cid', $rp_customer_id, PDO::PARAM_INT);
if ($rp_since !== null) $rp_countStmt->bindValue(':since', $rp_since);
$rp_countStmt->execute();
$rp_total = (int) $rp_countStmt->fetchColumn();

$rp_listStmt = db()->prepare("
    SELECT pl.created_at, pl.points_delta, pl.tag_uid,
           rw.name AS reward_name,
           c.id AS customer_id, c.name AS customer_name,
           u.name AS staff
    FROM points_ledger pl
    LEFT JOIN rewards rw      ON rw.id = pl.reward_id
    LEFT JOIN tag_accounts ta ON ta.tag_uid = pl.tag_uid
    LEFT JOIN customers c     ON c.id = ta.customer_id
    LEFT JOIN users u         ON u.id = pl.user_id
    WHERE $rp_cond
    ORDER BY pl.id DESC
    LIMIT " . (int) $rp_limit);
if ($rp_scoped) $rp_listStmt->bindValue(':cid', $rp_customer_id, PDO::PARAM_INT);
if ($rp_since !== null) $rp_listStmt->bindValue(':since', $rp_since);
$rp_listStmt->execute();
$redeemed = $rp_listStmt->fetchAll();
?>
<section class="section reveal <?= h($redeemed_reveal) ?>" style="margin-top:22px">
  <div class="section__head">
    <h2 class="section__title">
      Redeemed Points
      <span class="section__title__count"><?= $rp_total ?></span>
    </h2>
    <span class="section__no">Reward redemptions</span>
  </div>
  <?php if (!$redeemed): ?>
    <div class="empty">
      <div class="empty__title">No redemptions yet</div>
      <p>When <?= $rp_scoped ? 'this customer redeems' : 'a customer redeems' ?> points for a reward, it appears here.</p>
    </div>
  <?php else: ?>
  <div class="section__body section__body--flush">
    <!-- Scroll container so a wide table never breaks the page layout. -->
    <div style="overflow-x:auto">
      <table class="t">
        <thead><tr>
          <th>When · UTC</th>
          <?php if (!$rp_scoped): ?><th>Customer</th><?php endif; ?>
          <th>Tag UID</th>
          <th>Reward</th>
          <th class="right">Points</th>
          <th>Staff</th>
        </tr></thead>
        <tbody>
        <?php foreach ($redeemed as $rp):
          $rp_href = $rp['customer_id']
              ? 'customer.php?id=' . (int)$rp['customer_id']
              : 'customers.php?tag=' . urlencode($rp['tag_uid']); ?>
          <tr data-href="<?= h($rp_href) ?>">
            <td class="num"><?= h(date('M j, H:i', strtotime($rp['created_at']))) ?></td>
            <?php if (!$rp_scoped): ?><td><?= h($rp['customer_name'] ?? '—') ?></td><?php endif; ?>
            <td class="code"><?= h($rp['tag_uid']) ?></td>
            <td><?= h($rp['reward_name'] ?? '—') ?></td>
            <td class="right"><span class="tag tag--blue"><?= abs((int)$rp['points_delta']) ?> pts</span></td>
            <td><?= h($rp['staff'] ?? '—') ?></td>
          </tr>
        <?php endforeach; ?>
        </tbody>
      </table>
    </div>
  </div>
    <?php if (!$rp_expanded && $rp_total > 10): ?>
      <div style="padding:14px 16px;text-align:center;border-top:1px solid #eef2f6">
        <a href="?<?= h(http_build_query(array_merge($_GET, ['rp_all'=>'1']))) ?>"
           style="display:inline-block;padding:9px 20px;border-radius:10px;background:var(--ink,#0f172a);color:#fff;font-size:13px;font-weight:600;text-decoration:none">
          See all <?= $rp_total ?> redemptions
        </a>
      </div>
    <?php elseif ($rp_expanded && $rp_total > 10): ?>
      <div style="padding:14px 16px;text-align:center;border-top:1px solid #eef2f6">
        <a href="?<?= h(http_build_query(array_diff_key($_GET, ['rp_all'=>1]))) ?>"
           style="display:inline-block;padding:9px 20px;border-radius:10px;background:#fff;border:1px solid #e2e8f0;color:var(--ink-3,#475569);font-size:13px;font-weight:600;text-decoration:none">
          Show less
        </a>
      </div>
    <?php endif; ?>
  <?php endif; ?>
</section>

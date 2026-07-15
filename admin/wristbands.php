<?php
require __DIR__ . '/_admin_bootstrap.php';
require_admin();  // managers + admins

$me_id = (int)($_SESSION['admin_user_id'] ?? 0);

/** Dollars string -> integer cents. */
function dollars_to_cents(string $s): int {
    $s = trim(str_replace([',', '$'], '', $s));
    return (int) round(((float)$s) * 100);
}

if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    require_csrf();
    $a = $_POST['action'] ?? '';
    $pdo = db();

    if ($a === 'save') {
        // Update holder name and, if the balance or points changed, record adjustments.
        $id        = (int)($_POST['id'] ?? 0);
        $name      = trim((string)($_POST['holder_name'] ?? ''));
        $newBal    = dollars_to_cents((string)($_POST['balance'] ?? '0'));
        $newPoints = max(0, (int)($_POST['points'] ?? 0));
        $note      = trim((string)($_POST['note'] ?? '')) ?: null;

        $pdo->beginTransaction();
        $sel = $pdo->prepare("SELECT id, keyfob, balance_cents, points_balance, customer_id FROM wristband_accounts WHERE id = ? FOR UPDATE");
        $sel->execute([$id]);
        $wristband = $sel->fetch();
        if (!$wristband) {
            $pdo->rollBack();
            flash('Wristband not found.');
        } else {
            $delta  = $newBal - (int)$wristband['balance_cents'];
            $pdelta = $newPoints - (int)$wristband['points_balance'];
            if ($wristband['customer_id'] !== null) {
                // holder_name mirrors the linked profile — rename on customers.php, not here.
                $pdo->prepare("UPDATE wristband_accounts SET balance_cents = ?, points_balance = ? WHERE id = ?")
                    ->execute([$newBal, $newPoints, $id]);
            } else {
                $pdo->prepare("UPDATE wristband_accounts SET holder_name = ?, balance_cents = ?, points_balance = ? WHERE id = ?")
                    ->execute([$name ?: null, $newBal, $newPoints, $id]);
            }
            if ($delta !== 0) {
                $pdo->prepare("INSERT INTO wristband_ledger
                    (account_id, keyfob, type, amount_cents, balance_after_cents, user_id, note)
                    VALUES (?, ?, 'adjustment', ?, ?, ?, ?)")
                    ->execute([$id, $wristband['keyfob'], $delta, $newBal, $me_id,
                        $note ? "admin: $note" : 'admin: balance adjustment']);
            }
            if ($pdelta !== 0) {
                $pdo->prepare("INSERT INTO points_ledger
                    (account_id, keyfob, type, points_delta, points_after, user_id, note)
                    VALUES (?, ?, 'adjustment', ?, ?, ?, ?)")
                    ->execute([$id, $wristband['keyfob'], $pdelta, $newPoints, $me_id,
                        $note ? "admin: $note" : 'admin: points adjustment']);
            }
            $pdo->commit();
            $bits = [];
            if ($delta !== 0)  $bits[] = 'balance adjusted by ' . fmt_money($delta);
            if ($pdelta !== 0) $bits[] = 'points ' . ($pdelta > 0 ? '+' : '−') . abs($pdelta);
            flash($bits ? 'Saved · ' . implode(' · ', $bits) . '.' : 'Wristband details saved.');
        }

    } elseif ($a === 'toggle') {
        $id = (int)($_POST['id'] ?? 0);
        $pdo->prepare("UPDATE wristband_accounts SET active = 1 - active WHERE id = ?")->execute([$id]);
        flash('Wristband status updated.');
    }

    header('Location: wristbands.php'); exit;
}

// ---------- Per-wristband ledger detail view ----------
$detailKeyfob = trim((string)($_GET['keyfob'] ?? ''));
if ($detailKeyfob !== '' && preg_match('/^\d{1,32}$/', $detailKeyfob)) {
    $wristband = db()->prepare("SELECT * FROM wristband_accounts WHERE keyfob = ?");
    $wristband->execute([$detailKeyfob]);
    $wristband = $wristband->fetch();

    $rows = db()->prepare("
        SELECT l.*, u.name AS staff
        FROM wristband_ledger l
        LEFT JOIN users u ON u.id = l.user_id
        WHERE l.keyfob = ?
        ORDER BY l.id DESC
        LIMIT 200
    ");
    $rows->execute([$detailKeyfob]);
    $ledger = $rows->fetchAll();

    $prows = db()->prepare("
        SELECT l.*, u.name AS staff, a.name AS activity_name, rw.name AS reward_name
        FROM points_ledger l
        LEFT JOIN users u       ON u.id  = l.user_id
        LEFT JOIN activities a  ON a.id  = l.activity_id
        LEFT JOIN rewards rw    ON rw.id = l.reward_id
        WHERE l.keyfob = ?
        ORDER BY l.id DESC
        LIMIT 200
    ");
    $prows->execute([$detailKeyfob]);
    $pointsLedger = $prows->fetchAll();

    layout_head('Wristband ' . $detailKeyfob);
    ?>
    <div class="pagehead reveal">
      <div>
        <h1 class="pagehead__title"><?= h($wristband['holder_name'] ?? "Wristband $detailKeyfob") ?></h1>
        <p class="pagehead__sub">Keyfob <?= h($detailKeyfob) ?> · Balance <?= $wristband ? fmt_money((int)$wristband['balance_cents']) : '—' ?> · Points <?= $wristband ? (int)$wristband['points_balance'] : 0 ?></p>
      </div>
      <a class="btn btn--ghost" href="wristbands.php">← All wristbands</a>
    </div>

    <section class="section reveal reveal--1" style="padding:0">
      <table class="t">
        <thead><tr>
          <th>When · UTC</th><th>Type</th><th class="right">Amount</th>
          <th class="right">Balance after</th><th>Staff</th><th>Note</th>
        </tr></thead>
        <tbody>
        <?php if (!$ledger): ?>
          <tr><td colspan="6" class="muted" style="padding:20px">No activity yet.</td></tr>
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
    </section>

    <div class="section__head" style="margin-top:26px">
      <h2 class="section__title">Points history</h2>
      <span class="section__no">Earn · redeem · spend · adjustments</span>
    </div>
    <section class="section reveal reveal--2" style="padding:0">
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
    </section>
    <?php
    layout_foot();
    exit;
}

// ---------- List view ----------
$wristbands = db()->query("
    SELECT c.id, c.keyfob, c.holder_name, c.balance_cents, c.points_balance, c.active, c.updated_at, c.customer_id,
           cu.name AS cust_name, cu.photo_url AS cust_photo,
           (SELECT COUNT(*) FROM wristband_ledger l WHERE l.account_id = c.id) AS activity
    FROM wristband_accounts c
    LEFT JOIN customers cu ON cu.id = c.customer_id
    ORDER BY c.active DESC, c.updated_at DESC
")->fetchAll();

$totalBalance = 0;
foreach ($wristbands as $c) $totalBalance += (int)$c['balance_cents'];

layout_head('Wristbands');
?>

<div class="pagehead reveal">
  <div>
    <h1 class="pagehead__title">Wristbands <span class="pagehead__count"><?= count($wristbands) ?></span></h1>
    <p class="pagehead__sub">RFID stored-value wristbands · <?= fmt_money($totalBalance) ?> outstanding</p>
  </div>
</div>

<section class="section reveal reveal--1" style="padding:0">
  <table class="t">
    <thead><tr>
      <th>Keyfob</th>
      <th>Holder</th>
      <th style="width:150px">Balance</th>
      <th class="right" style="width:90px">Points</th>
      <th>Reason <span class="muted">(optional)</span></th>
      <th class="center">Active</th>
      <th class="right"></th>
    </tr></thead>
    <tbody>
    <?php if (!$wristbands): ?>
      <tr><td colspan="7" class="muted" style="padding:24px">No wristbands yet. They appear here once a band is tapped on the Android device.</td></tr>
    <?php else: foreach ($wristbands as $c): $cid = (int)$c['id']; ?>
      <tr>
        <form id="c-edit-<?= $cid ?>" method="post" class="js-edit js-confirm"
              data-confirm-msg="Save changes to wristband <?= h($c['keyfob']) ?>?">
          <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
          <input type="hidden" name="action" value="save">
          <input type="hidden" name="id" value="<?= $cid ?>">
        </form>
        <td>
          <a class="mono" href="wristbands.php?keyfob=<?= h($c['keyfob']) ?>" style="font-size:13px;font-weight:600">
            <?= h($c['keyfob']) ?>
          </a>
          <span class="cell-sub"><?= (int)$c['activity'] ?> entr<?= (int)$c['activity']===1?'y':'ies' ?></span>
        </td>
        <td>
          <?php if ($c['customer_id']): ?>
            <a href="customer.php?id=<?= (int)$c['customer_id'] ?>" style="display:flex;align-items:center;gap:8px;min-width:160px" title="Open customer profile">
              <?php if (!empty($c['cust_photo'])): ?>
                <span style="width:28px;height:28px;border-radius:50%;background:#f1f5f9 url('<?= h($c['cust_photo']) ?>') center/cover;border:1px solid var(--rule);flex:none"></span>
              <?php else: ?>
                <span style="width:28px;height:28px;border-radius:50%;background:var(--paper-3);display:grid;place-items:center;color:var(--mute-2);font-size:11px;font-weight:600;flex:none"><?= h(initials((string)$c['cust_name'])) ?></span>
              <?php endif; ?>
              <span class="cell-title" style="font-weight:600;font-size:14px"><?= h($c['cust_name']) ?></span>
            </a>
          <?php else: ?>
            <input type="text" name="holder_name" value="<?= h($c['holder_name']) ?>" form="c-edit-<?= $cid ?>"
                   placeholder="— no profile —" style="font-weight:600;font-size:14px;background:transparent;border-color:transparent;box-shadow:none;padding:8px 10px;min-width:160px">
          <?php endif; ?>
        </td>
        <td>
          <div style="display:flex;align-items:center;gap:4px">
            <span class="muted mono">$</span>
            <input type="text" inputmode="decimal" name="balance"
                   value="<?= number_format($c['balance_cents'] / 100, 2, '.', '') ?>" form="c-edit-<?= $cid ?>"
                   style="width:96px;font-family:'JetBrains Mono',monospace;font-weight:600">
          </div>
        </td>
        <td class="right">
          <div style="display:flex;align-items:center;gap:4px;justify-content:flex-end">
            <input type="number" name="points" min="0" step="1"
                   value="<?= (int)$c['points_balance'] ?>" form="c-edit-<?= $cid ?>"
                   style="width:72px;font-family:'JetBrains Mono',monospace;font-weight:600;text-align:right">
            <span class="muted" style="font-size:12px">pts</span>
          </div>
        </td>
        <td>
          <input type="text" name="note" placeholder="e.g. refund, correction" form="c-edit-<?= $cid ?>"
                 style="width:100%;min-width:140px;font-size:13px">
        </td>
        <td class="center">
          <button form="c-tog-<?= $cid ?>" type="submit" class="toggle-btn <?= $c['active'] ? 'is-on' : '' ?>"
                  aria-label="Toggle active"></button>
          <form id="c-tog-<?= $cid ?>" method="post" class="js-confirm" style="display:none"
                data-confirm-msg="Turn wristband <?= h($c['keyfob']) ?> <?= $c['active'] ? 'inactive' : 'active' ?>?">
            <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
            <input type="hidden" name="action" value="toggle">
            <input type="hidden" name="id" value="<?= $cid ?>">
          </form>
        </td>
        <td class="right">
          <button class="btn btn--ghost btn--small" type="submit" form="c-edit-<?= $cid ?>">Save</button>
        </td>
      </tr>
    <?php endforeach; endif; ?>
    </tbody>
  </table>
</section>

<?php layout_foot();

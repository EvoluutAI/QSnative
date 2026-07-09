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

    if ($a === 'add') {
        $keyfob = trim((string)($_POST['keyfob'] ?? ''));
        $name   = trim((string)($_POST['holder_name'] ?? ''));
        $cents  = max(0, dollars_to_cents((string)($_POST['balance'] ?? '0')));
        if (!preg_match('/^\d{1,32}$/', $keyfob)) {
            flash('Keyfob must be the numeric id read from the card.');
        } else {
            $exists = $pdo->prepare("SELECT id FROM card_accounts WHERE keyfob = ?");
            $exists->execute([$keyfob]);
            if ($exists->fetch()) {
                flash("Card $keyfob already exists.");
            } else {
                $pdo->beginTransaction();
                $pdo->prepare("INSERT INTO card_accounts (keyfob, holder_name, balance_cents) VALUES (?, ?, ?)")
                    ->execute([$keyfob, $name ?: null, $cents]);
                $accountId = (int)$pdo->lastInsertId();
                if ($cents !== 0) {
                    $pdo->prepare("INSERT INTO card_ledger
                        (account_id, keyfob, type, amount_cents, balance_after_cents, user_id, note)
                        VALUES (?, ?, 'adjustment', ?, ?, ?, 'admin: initial balance')")
                        ->execute([$accountId, $keyfob, $cents, $cents, $me_id]);
                }
                $pdo->commit();
                flash("Card $keyfob created.");
            }
        }

    } elseif ($a === 'save') {
        // Update holder name and, if the balance changed, record an adjustment.
        $id     = (int)($_POST['id'] ?? 0);
        $name   = trim((string)($_POST['holder_name'] ?? ''));
        $newBal = dollars_to_cents((string)($_POST['balance'] ?? '0'));
        $note   = trim((string)($_POST['note'] ?? '')) ?: null;

        $pdo->beginTransaction();
        $sel = $pdo->prepare("SELECT id, keyfob, balance_cents FROM card_accounts WHERE id = ? FOR UPDATE");
        $sel->execute([$id]);
        $card = $sel->fetch();
        if (!$card) {
            $pdo->rollBack();
            flash('Card not found.');
        } else {
            $delta = $newBal - (int)$card['balance_cents'];
            $pdo->prepare("UPDATE card_accounts SET holder_name = ?, balance_cents = ? WHERE id = ?")
                ->execute([$name ?: null, $newBal, $id]);
            if ($delta !== 0) {
                $pdo->prepare("INSERT INTO card_ledger
                    (account_id, keyfob, type, amount_cents, balance_after_cents, user_id, note)
                    VALUES (?, ?, 'adjustment', ?, ?, ?, ?)")
                    ->execute([$id, $card['keyfob'], $delta, $newBal, $me_id,
                        $note ? "admin: $note" : 'admin: balance adjustment']);
            }
            $pdo->commit();
            flash($delta !== 0
                ? 'Saved · balance adjusted by ' . fmt_money($delta) . '.'
                : 'Card details saved.');
        }

    } elseif ($a === 'toggle') {
        $id = (int)($_POST['id'] ?? 0);
        $pdo->prepare("UPDATE card_accounts SET active = 1 - active WHERE id = ?")->execute([$id]);
        flash('Card status updated.');
    }

    header('Location: cards.php'); exit;
}

// ---------- Per-card ledger detail view ----------
$detailKeyfob = trim((string)($_GET['keyfob'] ?? ''));
if ($detailKeyfob !== '' && preg_match('/^\d{1,32}$/', $detailKeyfob)) {
    $card = db()->prepare("SELECT * FROM card_accounts WHERE keyfob = ?");
    $card->execute([$detailKeyfob]);
    $card = $card->fetch();

    $rows = db()->prepare("
        SELECT l.*, u.name AS staff
        FROM card_ledger l
        LEFT JOIN users u ON u.id = l.user_id
        WHERE l.keyfob = ?
        ORDER BY l.id DESC
        LIMIT 200
    ");
    $rows->execute([$detailKeyfob]);
    $ledger = $rows->fetchAll();

    layout_head('Card ' . $detailKeyfob);
    ?>
    <div class="pagehead reveal">
      <div>
        <h1 class="pagehead__title"><?= h($card['holder_name'] ?? "Card $detailKeyfob") ?></h1>
        <p class="pagehead__sub">Keyfob <?= h($detailKeyfob) ?> · Balance <?= $card ? fmt_money((int)$card['balance_cents']) : '—' ?></p>
      </div>
      <a class="btn btn--ghost" href="cards.php">← All cards</a>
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
    <?php
    layout_foot();
    exit;
}

// ---------- List view ----------
$cards = db()->query("
    SELECT c.id, c.keyfob, c.holder_name, c.balance_cents, c.active, c.updated_at,
           (SELECT COUNT(*) FROM card_ledger l WHERE l.account_id = c.id) AS activity
    FROM card_accounts c
    ORDER BY c.active DESC, c.updated_at DESC
")->fetchAll();

$totalBalance = 0;
foreach ($cards as $c) $totalBalance += (int)$c['balance_cents'];

layout_head('Cards');
?>

<div class="pagehead reveal">
  <div>
    <h1 class="pagehead__title">Cards <span class="pagehead__count"><?= count($cards) ?></span></h1>
    <p class="pagehead__sub">RFID stored-value cards · <?= fmt_money($totalBalance) ?> outstanding</p>
  </div>
</div>

<section class="section reveal reveal--1">
  <div class="section__head">
    <h2 class="section__title">Add a Card</h2>
    <span class="section__no">Enroll a keyfob manually</span>
  </div>
  <div class="section__body">
    <form method="post" class="inline-form">
      <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
      <input type="hidden" name="action" value="add">
      <label style="display:flex;flex-direction:column;gap:4px">
        <span class="lbl" style="margin:0">Keyfob id</span>
        <input type="text" inputmode="numeric" pattern="\d{1,32}" name="keyfob" placeholder="e.g. 1520782340" required
               style="width:180px;font-family:'JetBrains Mono',monospace">
      </label>
      <label style="display:flex;flex-direction:column;gap:4px;flex:1;min-width:180px">
        <span class="lbl" style="margin:0">Cardholder <span class="muted">(optional)</span></span>
        <input type="text" name="holder_name" placeholder="Name on card">
      </label>
      <label style="display:flex;flex-direction:column;gap:4px">
        <span class="lbl" style="margin:0">Opening balance</span>
        <input type="text" inputmode="decimal" name="balance" placeholder="0.00" style="width:120px">
      </label>
      <button class="btn" type="submit" style="align-self:flex-end">+ Add Card</button>
    </form>
  </div>
</section>

<section class="section reveal reveal--2" style="padding:0">
  <table class="t">
    <thead><tr>
      <th>Keyfob</th>
      <th>Cardholder</th>
      <th style="width:150px">Balance</th>
      <th>Reason <span class="muted">(optional)</span></th>
      <th class="center">Active</th>
      <th class="right"></th>
    </tr></thead>
    <tbody>
    <?php if (!$cards): ?>
      <tr><td colspan="6" class="muted" style="padding:24px">No cards yet. Top one up from the app, or add one above.</td></tr>
    <?php else: foreach ($cards as $c): $cid = (int)$c['id']; ?>
      <tr>
        <form id="c-edit-<?= $cid ?>" method="post">
          <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
          <input type="hidden" name="action" value="save">
          <input type="hidden" name="id" value="<?= $cid ?>">
        </form>
        <td>
          <a class="mono" href="cards.php?keyfob=<?= h($c['keyfob']) ?>" style="font-size:13px;font-weight:600">
            <?= h($c['keyfob']) ?>
          </a>
          <span class="cell-sub"><?= (int)$c['activity'] ?> entr<?= (int)$c['activity']===1?'y':'ies' ?></span>
        </td>
        <td>
          <input type="text" name="holder_name" value="<?= h($c['holder_name']) ?>" form="c-edit-<?= $cid ?>"
                 placeholder="—" style="font-weight:600;font-size:14px;background:transparent;border-color:transparent;box-shadow:none;padding:8px 10px;min-width:160px">
        </td>
        <td>
          <div style="display:flex;align-items:center;gap:4px">
            <span class="muted mono">$</span>
            <input type="text" inputmode="decimal" name="balance"
                   value="<?= number_format($c['balance_cents'] / 100, 2, '.', '') ?>" form="c-edit-<?= $cid ?>"
                   style="width:96px;font-family:'JetBrains Mono',monospace;font-weight:600">
          </div>
        </td>
        <td>
          <input type="text" name="note" placeholder="e.g. refund, correction" form="c-edit-<?= $cid ?>"
                 style="width:100%;min-width:140px;font-size:13px">
        </td>
        <td class="center">
          <button form="c-tog-<?= $cid ?>" type="submit" class="toggle-btn <?= $c['active'] ? 'is-on' : '' ?>"
                  aria-label="Toggle active"></button>
          <form id="c-tog-<?= $cid ?>" method="post" style="display:none">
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

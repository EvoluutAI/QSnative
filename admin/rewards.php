<?php
require __DIR__ . '/_admin_bootstrap.php';
require_admin();  // managers + admins

if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    require_csrf();
    $action = $_POST['action'] ?? '';
    if ($action === 'add') {
        $name = trim((string)($_POST['name'] ?? ''));
        $cost = max(0, (int)($_POST['points_cost'] ?? 0));
        $sort = (int)($_POST['sort_order'] ?? 0);
        if ($name !== '') {
            $maxSort = (int)db()->query("SELECT COALESCE(MAX(sort_order),0) FROM rewards")->fetchColumn();
            if ($sort === 0) $sort = $maxSort + 10;
            db()->prepare("INSERT INTO rewards (name, points_cost, sort_order, active) VALUES (?, ?, ?, 1)")
                ->execute([$name, $cost, $sort]);
            flash('Reward added.');
        }
    } elseif ($action === 'update') {
        $id   = (int)($_POST['id'] ?? 0);
        $name = trim((string)($_POST['name'] ?? ''));
        $cost = max(0, (int)($_POST['points_cost'] ?? 0));
        $sort = (int)($_POST['sort_order'] ?? 0);
        if ($id && $name !== '') {
            db()->prepare("UPDATE rewards SET name=?, points_cost=?, sort_order=? WHERE id=?")
                ->execute([$name, $cost, $sort, $id]);
            flash('Reward updated.');
        }
    } elseif ($action === 'toggle') {
        $id = (int)($_POST['id'] ?? 0);
        db()->prepare("UPDATE rewards SET active = 1 - active WHERE id=?")->execute([$id]);
        flash('Reward availability updated.');
    } elseif ($action === 'delete') {
        // points_ledger.reward_id is ON DELETE SET NULL, so history survives.
        $id = (int)($_POST['id'] ?? 0);
        db()->prepare("DELETE FROM rewards WHERE id=?")->execute([$id]);
        flash('Reward removed.');
    }
    header('Location: rewards.php'); exit;
}

$rewards = db()->query("
    SELECT r.id, r.name, r.points_cost, r.sort_order, r.active,
           (SELECT COUNT(*) FROM points_ledger l WHERE l.reward_id = r.id) AS n_redemptions
    FROM rewards r
    ORDER BY r.sort_order, r.name
")->fetchAll();

layout_head('Redeem Points');
?>

<div class="pagehead reveal">
  <div>
    <h1 class="pagehead__title">Redeem Points <span class="pagehead__count"><?= count($rewards) ?></span></h1>
    <p class="pagehead__sub">What customers redeem their loyalty points for — staff hand them over</p>
  </div>
</div>

<section class="section reveal reveal--1">
  <div class="section__head">
    <h2 class="section__title">Add Reward</h2>
    <span class="section__no">A new thing points can buy</span>
  </div>
  <div class="section__body">
    <form method="post" class="inline-form">
      <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
      <input type="hidden" name="action" value="add">
      <input type="text" name="name" placeholder="e.g. Free drink, T-shirt" required style="flex:1;min-width:220px">
      <label style="display:flex;flex-direction:column;gap:4px">
        <span class="lbl" style="margin:0">Cost (points)</span>
        <input type="number" name="points_cost" min="0" step="1" value="0" style="width:120px">
      </label>
      <label style="display:flex;flex-direction:column;gap:4px">
        <span class="lbl" style="margin:0">Sort</span>
        <input type="number" name="sort_order" placeholder="Sort" value="0" title="0 = append to end" style="width:80px">
      </label>
      <button class="btn" type="submit" style="align-self:flex-end">+ Add Reward</button>
    </form>
  </div>
</section>

<section class="section reveal reveal--2" style="padding:0">
  <?php if (!$rewards): ?>
    <div class="empty">
      <div class="empty__title">No rewards yet</div>
      <p>Add one above so customers have something to redeem points for.</p>
    </div>
  <?php else: ?>
  <table class="t" data-reorder="rewards_reorder.php" data-csrf="<?= h(csrf_token()) ?>">
    <thead><tr>
      <th style="width:40px"></th>
      <th>Name</th>
      <th style="width:140px">Cost</th>
      <th style="width:90px">Sort</th>
      <th class="right">Redeemed</th>
      <th class="center">Active</th>
      <th class="right"></th>
    </tr></thead>
    <tbody>
    <?php foreach ($rewards as $r): $rid = (int)$r['id']; ?>
      <tr class="drag-row" data-id="<?= $rid ?>">
        <form method="post" id="rw-edit-<?= $rid ?>">
          <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
          <input type="hidden" name="action" value="update">
          <input type="hidden" name="id" value="<?= $rid ?>">
        </form>
        <td><span class="drag-handle" aria-label="Drag to reorder"></span></td>
        <td>
          <input type="text" name="name" value="<?= h($r['name']) ?>" required form="rw-edit-<?= $rid ?>"
                 style="font-weight:600;font-size:14.5px;background:transparent;border-color:transparent;box-shadow:none;padding:8px 10px;min-width:180px">
        </td>
        <td>
          <div style="display:flex;align-items:center;gap:4px">
            <input type="number" name="points_cost" min="0" step="1" value="<?= (int)$r['points_cost'] ?>" form="rw-edit-<?= $rid ?>"
                   style="width:90px;font-family:'JetBrains Mono',monospace;font-weight:600">
            <span class="muted" style="font-size:12px">pts</span>
          </div>
        </td>
        <td><input type="number" name="sort_order" value="<?= (int)$r['sort_order'] ?>" form="rw-edit-<?= $rid ?>" style="width:80px"></td>
        <td class="right num"><?= (int)$r['n_redemptions'] ?></td>
        <td class="center">
          <button form="rw-tog-<?= $rid ?>" type="submit" class="toggle-btn <?= $r['active'] ? 'is-on' : '' ?>"
                  aria-label="Toggle active"></button>
        </td>
        <td class="right">
          <div class="btn-row" style="justify-content:flex-end;gap:6px">
            <button class="btn btn--ghost btn--small" type="submit" form="rw-edit-<?= $rid ?>">Save</button>
            <button class="btn btn--danger btn--small" type="submit" form="rw-del-<?= $rid ?>"
                    data-confirm="Remove reward &quot;<?= h($r['name']) ?>&quot;?">Remove</button>
          </div>
        </td>
      </tr>
      <form id="rw-tog-<?= $rid ?>" method="post">
        <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
        <input type="hidden" name="action" value="toggle">
        <input type="hidden" name="id" value="<?= $rid ?>">
      </form>
      <form id="rw-del-<?= $rid ?>" method="post">
        <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
        <input type="hidden" name="action" value="delete">
        <input type="hidden" name="id" value="<?= $rid ?>">
      </form>
    <?php endforeach; ?>
    </tbody>
  </table>
  <div class="drag-hint">
    <span class="drag-hint__icon">⋮⋮</span>
    Drag any row by the handle to reorder rewards. Changes save automatically.
  </div>
  <?php endif; ?>
</section>

<?php $redeemed_reveal = 'reveal--3'; include __DIR__ . '/_redeemed_points.php'; ?>

<?php layout_foot();

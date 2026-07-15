<?php
require __DIR__ . '/_admin_bootstrap.php';
require_admin();  // managers + admins

if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    require_csrf();
    $action = $_POST['action'] ?? '';
    if ($action === 'add') {
        $name   = trim((string)($_POST['name'] ?? ''));
        $points = max(0, (int)($_POST['points_value'] ?? 0));
        $sort   = (int)($_POST['sort_order'] ?? 0);
        if ($name !== '') {
            $maxSort = (int)db()->query("SELECT COALESCE(MAX(sort_order),0) FROM activities")->fetchColumn();
            if ($sort === 0) $sort = $maxSort + 10;
            db()->prepare("INSERT INTO activities (name, points_value, sort_order, active) VALUES (?, ?, ?, 1)")
                ->execute([$name, $points, $sort]);
            flash('Activity added.');
        }
    } elseif ($action === 'update') {
        $id     = (int)($_POST['id'] ?? 0);
        $name   = trim((string)($_POST['name'] ?? ''));
        $points = max(0, (int)($_POST['points_value'] ?? 0));
        $sort   = (int)($_POST['sort_order'] ?? 0);
        if ($id && $name !== '') {
            db()->prepare("UPDATE activities SET name=?, points_value=?, sort_order=? WHERE id=?")
                ->execute([$name, $points, $sort, $id]);
            flash('Activity updated.');
        }
    } elseif ($action === 'toggle') {
        $id = (int)($_POST['id'] ?? 0);
        db()->prepare("UPDATE activities SET active = 1 - active WHERE id=?")->execute([$id]);
        flash('Activity availability updated.');
    } elseif ($action === 'delete') {
        // points_ledger.activity_id is ON DELETE SET NULL, so history survives.
        $id = (int)($_POST['id'] ?? 0);
        db()->prepare("DELETE FROM activities WHERE id=?")->execute([$id]);
        flash('Activity removed.');
    }
    header('Location: activities.php'); exit;
}

$acts = db()->query("
    SELECT a.id, a.name, a.points_value, a.sort_order, a.active,
           (SELECT COUNT(*) FROM points_ledger l WHERE l.activity_id = a.id) AS n_awards
    FROM activities a
    ORDER BY a.sort_order, a.name
")->fetchAll();

layout_head('Activities');
?>

<div class="pagehead reveal">
  <div>
    <h1 class="pagehead__title">Activities <span class="pagehead__count"><?= count($acts) ?></span></h1>
    <p class="pagehead__sub">Things a customer does to earn loyalty points — staff award them on the app</p>
  </div>
</div>

<section class="section reveal reveal--1">
  <div class="section__head">
    <h2 class="section__title">Add Activity</h2>
    <span class="section__no">A new way to earn points</span>
  </div>
  <div class="section__body">
    <form method="post" class="inline-form">
      <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
      <input type="hidden" name="action" value="add">
      <input type="text" name="name" placeholder="e.g. Check-in, Live event entry" required style="flex:1;min-width:220px">
      <label style="display:flex;flex-direction:column;gap:4px">
        <span class="lbl" style="margin:0">Points</span>
        <input type="number" name="points_value" min="0" step="1" value="0" style="width:100px">
      </label>
      <label style="display:flex;flex-direction:column;gap:4px">
        <span class="lbl" style="margin:0">Sort</span>
        <input type="number" name="sort_order" placeholder="Sort" value="0" title="0 = append to end" style="width:80px">
      </label>
      <button class="btn" type="submit" style="align-self:flex-end">+ Add Activity</button>
    </form>
  </div>
</section>

<section class="section reveal reveal--2" style="padding:0">
  <?php if (!$acts): ?>
    <div class="empty">
      <div class="empty__title">No activities yet</div>
      <p>Add one above so staff can award points for it.</p>
    </div>
  <?php else: ?>
  <table class="t" data-reorder="activities_reorder.php" data-csrf="<?= h(csrf_token()) ?>">
    <thead><tr>
      <th style="width:40px"></th>
      <th>Name</th>
      <th style="width:120px">Points</th>
      <th style="width:90px">Sort</th>
      <th class="right">Awarded</th>
      <th class="center">Active</th>
      <th class="right"></th>
    </tr></thead>
    <tbody>
    <?php foreach ($acts as $a): $aid = (int)$a['id']; ?>
      <tr class="drag-row" data-id="<?= $aid ?>">
        <form method="post" id="act-edit-<?= $aid ?>">
          <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
          <input type="hidden" name="action" value="update">
          <input type="hidden" name="id" value="<?= $aid ?>">
        </form>
        <td><span class="drag-handle" aria-label="Drag to reorder"></span></td>
        <td>
          <input type="text" name="name" value="<?= h($a['name']) ?>" required form="act-edit-<?= $aid ?>"
                 style="font-weight:600;font-size:14.5px;background:transparent;border-color:transparent;box-shadow:none;padding:8px 10px;min-width:180px">
        </td>
        <td>
          <div style="display:flex;align-items:center;gap:4px">
            <input type="number" name="points_value" min="0" step="1" value="<?= (int)$a['points_value'] ?>" form="act-edit-<?= $aid ?>"
                   style="width:80px;font-family:'JetBrains Mono',monospace;font-weight:600">
            <span class="muted" style="font-size:12px">pts</span>
          </div>
        </td>
        <td><input type="number" name="sort_order" value="<?= (int)$a['sort_order'] ?>" form="act-edit-<?= $aid ?>" style="width:80px"></td>
        <td class="right num"><?= (int)$a['n_awards'] ?></td>
        <td class="center">
          <button form="act-tog-<?= $aid ?>" type="submit" class="toggle-btn <?= $a['active'] ? 'is-on' : '' ?>"
                  aria-label="Toggle active"></button>
        </td>
        <td class="right">
          <div class="btn-row" style="justify-content:flex-end;gap:6px">
            <button class="btn btn--ghost btn--small" type="submit" form="act-edit-<?= $aid ?>">Save</button>
            <button class="btn btn--danger btn--small" type="submit" form="act-del-<?= $aid ?>"
                    data-confirm="Remove activity &quot;<?= h($a['name']) ?>&quot;?">Remove</button>
          </div>
        </td>
      </tr>
      <form id="act-tog-<?= $aid ?>" method="post">
        <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
        <input type="hidden" name="action" value="toggle">
        <input type="hidden" name="id" value="<?= $aid ?>">
      </form>
      <form id="act-del-<?= $aid ?>" method="post">
        <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
        <input type="hidden" name="action" value="delete">
        <input type="hidden" name="id" value="<?= $aid ?>">
      </form>
    <?php endforeach; ?>
    </tbody>
  </table>
  <div class="drag-hint">
    <span class="drag-hint__icon">⋮⋮</span>
    Drag any row by the handle to reorder activities. Changes save automatically.
  </div>
  <?php endif; ?>
</section>

<?php layout_foot();

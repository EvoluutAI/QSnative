<?php
require __DIR__ . '/_admin_bootstrap.php';
require_admin();

if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    require_csrf();
    $action = $_POST['action'] ?? '';
    if ($action === 'add') {
        $name = trim((string)($_POST['name'] ?? ''));
        $sort = (int)($_POST['sort_order'] ?? 0);
        if ($name !== '') {
            $maxSort = (int)db()->query("SELECT COALESCE(MAX(sort_order),0) FROM categories")->fetchColumn();
            if ($sort === 0) $sort = $maxSort + 10;
            db()->prepare("INSERT INTO categories (name, sort_order, active) VALUES (?, ?, 1)")->execute([$name, $sort]);
            flash('Category added.');
        }
    } elseif ($action === 'update') {
        $id   = (int)($_POST['id'] ?? 0);
        $name = trim((string)($_POST['name'] ?? ''));
        $sort = (int)($_POST['sort_order'] ?? 0);
        if ($id && $name !== '') {
            db()->prepare("UPDATE categories SET name=?, sort_order=? WHERE id=?")->execute([$name, $sort, $id]);
            flash('Category updated.');
        }
    } elseif ($action === 'toggle') {
        $id = (int)($_POST['id'] ?? 0);
        db()->prepare("UPDATE categories SET active = 1 - active WHERE id=?")->execute([$id]);
        flash('Category availability updated.');
    } elseif ($action === 'delete') {
        $id = (int)($_POST['id'] ?? 0);
        $n = (int)db()->query("SELECT COUNT(*) FROM items WHERE category_id = " . $id)->fetchColumn();
        if ($n > 0) {
            flash("Cannot delete: $n item(s) still in this category.");
        } else {
            db()->prepare("DELETE FROM categories WHERE id=?")->execute([$id]);
            flash('Category removed.');
        }
    }
    header('Location: categories.php'); exit;
}

$cats = db()->query("
    SELECT c.id, c.name, c.sort_order, c.active,
           (SELECT COUNT(*) FROM items i WHERE i.category_id = c.id) AS n_items
    FROM categories c
    ORDER BY c.sort_order, c.name
")->fetchAll();

layout_head('Categories');
?>

<div class="pagehead reveal">
  <div>
    <h1 class="pagehead__title">Categories <span class="pagehead__count"><?= count($cats) ?></span></h1>
    <p class="pagehead__sub">Organize how items appear on the menu — drag to reorder</p>
  </div>
</div>

<section class="section reveal reveal--1">
  <div class="section__head">
    <h2 class="section__title">Add Category</h2>
    <span class="section__no">A new heading on the menu</span>
  </div>
  <div class="section__body">
    <form method="post" class="inline-form">
      <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
      <input type="hidden" name="action" value="add">
      <input type="text" name="name" placeholder="e.g. Salads, Sharing Plates" required style="flex:1;min-width:240px">
      <input type="number" name="sort_order" placeholder="Sort" value="0" title="0 = append to end">
      <button class="btn" type="submit">+ Add Category</button>
    </form>
  </div>
</section>

<section class="section reveal reveal--2" style="padding:0">
  <?php if (!$cats): ?>
    <div class="empty">
      <div class="empty__title">No categories yet</div>
      <p>Add one above to start organizing your menu.</p>
    </div>
  <?php else: ?>
  <table class="t" data-reorder="categories_reorder.php" data-csrf="<?= h(csrf_token()) ?>">
    <thead><tr>
      <th style="width:40px"></th>
      <th>Name</th>
      <th style="width:90px">Sort</th>
      <th class="right">Items</th>
      <th class="center">Active</th>
      <th class="right"></th>
    </tr></thead>
    <tbody>
    <?php foreach ($cats as $c): ?>
      <tr class="drag-row" data-id="<?= (int)$c['id'] ?>">
        <form method="post" id="cat-edit-<?= (int)$c['id'] ?>">
          <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
          <input type="hidden" name="action" value="update">
          <input type="hidden" name="id" value="<?= (int)$c['id'] ?>">
        </form>
        <td><span class="drag-handle" aria-label="Drag to reorder"></span></td>
        <td>
          <input type="text" name="name" value="<?= h($c['name']) ?>" required form="cat-edit-<?= (int)$c['id'] ?>"
                 style="font-weight:600;font-size:14.5px;background:transparent;border-color:transparent;box-shadow:none;padding:8px 10px">
        </td>
        <td><input type="number" name="sort_order" value="<?= (int)$c['sort_order'] ?>" form="cat-edit-<?= (int)$c['id'] ?>" style="width:80px"></td>
        <td class="right num"><?= (int)$c['n_items'] ?></td>
        <td class="center">
          <button form="toggle-<?= (int)$c['id'] ?>" type="submit" class="toggle-btn <?= $c['active'] ? 'is-on' : '' ?>"
                  aria-label="Toggle active"></button>
        </td>
        <td class="right">
          <div class="btn-row" style="justify-content:flex-end;gap:6px">
            <button class="btn btn--ghost btn--small" type="submit" form="cat-edit-<?= (int)$c['id'] ?>">Save</button>
            <button class="btn btn--danger btn--small" type="submit" form="del-<?= (int)$c['id'] ?>"
                    data-confirm="Remove category &quot;<?= h($c['name']) ?>&quot;?">Remove</button>
          </div>
        </td>
      </tr>
      <form id="toggle-<?= (int)$c['id'] ?>" method="post">
        <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
        <input type="hidden" name="action" value="toggle">
        <input type="hidden" name="id" value="<?= (int)$c['id'] ?>">
      </form>
      <form id="del-<?= (int)$c['id'] ?>" method="post">
        <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
        <input type="hidden" name="action" value="delete">
        <input type="hidden" name="id" value="<?= (int)$c['id'] ?>">
      </form>
    <?php endforeach; ?>
    </tbody>
  </table>
  <div style="padding:14px 22px;background:var(--paper-2);border-top:1px solid var(--rule);font-size:12.5px;color:var(--mute);display:flex;align-items:center;gap:10px">
    <span style="font-size:16px;color:var(--mute-2)">⋮⋮</span>
    Drag any row by the handle to reorder. Changes save automatically.
  </div>
  <?php endif; ?>
</section>

<?php layout_foot();

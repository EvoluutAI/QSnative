<?php
require __DIR__ . '/_admin_bootstrap.php';
require_admin();

if ($_SERVER['REQUEST_METHOD'] === 'POST' && ($_POST['action'] ?? '') === 'toggle_active') {
    require_csrf();
    $id = (int)($_POST['id'] ?? 0);
    $stmt = db()->prepare("UPDATE items SET active = 1 - active WHERE id = ?");
    $stmt->execute([$id]);
    flash('Item availability updated.');
    header('Location: items.php' . ($_SERVER['QUERY_STRING'] ? '?' . $_SERVER['QUERY_STRING'] : ''));
    exit;
}
if ($_SERVER['REQUEST_METHOD'] === 'POST' && ($_POST['action'] ?? '') === 'toggle_quick') {
    require_csrf();
    $id = (int)($_POST['id'] ?? 0);
    $stmt = db()->prepare("UPDATE items SET quick_add = 1 - quick_add WHERE id = ?");
    $stmt->execute([$id]);
    flash('Featured selection updated.');
    header('Location: items.php' . ($_SERVER['QUERY_STRING'] ? '?' . $_SERVER['QUERY_STRING'] : ''));
    exit;
}

$q     = trim((string)($_GET['q']   ?? ''));
$catId = (int)($_GET['cat'] ?? 0);

$where = []; $args = [];
if ($q !== '') {
    $where[] = "(i.name LIKE ? OR i.sku LIKE ? OR i.barcode LIKE ?)";
    $args[] = "%$q%"; $args[] = "%$q%"; $args[] = "%$q%";
}
if ($catId > 0) { $where[] = "i.category_id = ?"; $args[] = $catId; }
$whereSql = $where ? 'WHERE ' . implode(' AND ', $where) : '';

$cats = db()->query("
  SELECT c.id, c.name, (SELECT COUNT(*) FROM items i WHERE i.category_id = c.id) AS n
  FROM categories c WHERE c.active=1 ORDER BY c.sort_order, c.name
")->fetchAll();

$totalItems = (int)db()->query("SELECT COUNT(*) FROM items")->fetchColumn();

$stmt = db()->prepare("
    SELECT i.id, i.name, i.sku, i.price_cents, i.quick_add, i.active, i.sort_order, i.image_url,
           c.name AS cat_name
    FROM items i
    LEFT JOIN categories c ON c.id = i.category_id
    $whereSql
    ORDER BY c.sort_order, c.name, i.sort_order, i.name
");
$stmt->execute($args);
$items = $stmt->fetchAll();

// Drag mode is only on when filtered to exactly one category and search is empty
$dragMode = ($catId > 0 && $q === '');

layout_head('Items');
?>

<div class="pagehead reveal">
  <div>
    <h1 class="pagehead__title">Items <span class="pagehead__count"><?= count($items) ?>/<?= $totalItems ?></span></h1>
    <p class="pagehead__sub">All dishes and drinks available on your menu</p>
  </div>
  <div class="pagehead__actions">
    <a class="btn btn--ghost" href="categories.php">Manage Categories</a>
    <a class="btn" href="item_edit.php"
       data-modal-open data-modal-eyebrow="New Entry" data-modal-title="New Item">+ New Item</a>
  </div>
</div>

<form class="filterbar reveal reveal--1" method="get">
  <div class="search">
    <input type="search" name="q" value="<?= h($q) ?>" placeholder="Search by name, SKU, or barcode…">
  </div>
  <div class="chips">
    <a class="chip <?= $catId === 0 ? 'is-active' : '' ?>"
       href="items.php<?= $q ? '?q='.urlencode($q) : '' ?>">All <span class="chip__count"><?= $totalItems ?></span></a>
    <?php foreach ($cats as $c): ?>
      <?php
        $params = [];
        if ($q) $params['q'] = $q;
        $params['cat'] = (int)$c['id'];
        $url = 'items.php?' . http_build_query($params);
      ?>
      <a class="chip <?= $catId === (int)$c['id'] ? 'is-active' : '' ?>" href="<?= h($url) ?>">
        <?= h($c['name']) ?> <span class="chip__count"><?= (int)$c['n'] ?></span>
      </a>
    <?php endforeach; ?>
  </div>
  <noscript><button class="btn btn--small btn--ghost" type="submit">Filter</button></noscript>
</form>

<div class="section reveal reveal--2" style="padding:0">
  <?php if (!$items): ?>
    <div class="empty">
      <div class="empty__title">No items match your search</div>
      <p>Adjust the filters above, or
        <a href="item_edit.php" data-modal-open data-modal-eyebrow="New Entry" data-modal-title="New Item"
           style="color:var(--primary);font-weight:600">add an item →</a>
      </p>
    </div>
  <?php else: ?>

  <?php if ($dragMode): ?>
    <div class="drag-hint">
      <span class="drag-hint__icon">⋮⋮</span>
      Drag any row by the handle to reorder items in this category. Changes save automatically.
    </div>
  <?php else: ?>
    <div class="drag-hint drag-hint--off">
      <span class="drag-hint__icon">⋮⋮</span>
      To reorder items, filter by a single category first.
    </div>
  <?php endif; ?>

  <table class="t"
    <?php if ($dragMode): ?>
      data-reorder="items_reorder.php"
      data-csrf="<?= h(csrf_token()) ?>"
      data-context="cat_id=<?= $catId ?>"
    <?php endif; ?>>
    <thead>
      <tr>
        <?php if ($dragMode): ?><th style="width:36px"></th><?php endif; ?>
        <th style="width:60px"></th>
        <th>Item</th>
        <th>Category</th>
        <th class="right">Price · <?= h(currency_code()) ?></th>
        <th class="center">Featured</th>
        <th class="center">Active</th>
        <th></th>
      </tr>
    </thead>
    <tbody>
    <?php foreach ($items as $i): ?>
      <?= render_item_row($i, $dragMode) ?>
    <?php endforeach; ?>
    </tbody>
  </table>
  <?php endif; ?>
</div>

<?php layout_foot();

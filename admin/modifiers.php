<?php
require __DIR__ . '/_admin_bootstrap.php';
require_admin();

if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    require_csrf();
    $a = $_POST['action'] ?? '';

    if ($a === 'group_add') {
        $name = trim((string)($_POST['name'] ?? ''));
        $req  = !empty($_POST['required']) ? 1 : 0;
        $min  = (int)($_POST['min_select'] ?? 0);
        $max  = (int)($_POST['max_select'] ?? 1);
        if ($name !== '') {
            db()->prepare("INSERT INTO modifier_groups (name, required, min_select, max_select) VALUES (?, ?, ?, ?)")
                ->execute([$name, $req, $min, $max]);
            flash('Modifier group added.');
        }
    } elseif ($a === 'group_update') {
        $id = (int)($_POST['id'] ?? 0);
        $name = trim((string)($_POST['name'] ?? ''));
        $req  = !empty($_POST['required']) ? 1 : 0;
        $min  = (int)($_POST['min_select'] ?? 0);
        $max  = (int)($_POST['max_select'] ?? 1);
        if ($id && $name !== '') {
            db()->prepare("UPDATE modifier_groups SET name=?, required=?, min_select=?, max_select=? WHERE id=?")
                ->execute([$name, $req, $min, $max, $id]);
            flash('Group updated.');
        }
    } elseif ($a === 'group_delete') {
        $id = (int)($_POST['id'] ?? 0);
        db()->prepare("DELETE FROM modifier_groups WHERE id=?")->execute([$id]);
        flash('Group removed.');
    } elseif ($a === 'opt_add') {
        $gid  = (int)($_POST['group_id'] ?? 0);
        $name = trim((string)($_POST['name'] ?? ''));
        $delta= (int)round(((float)($_POST['price_delta'] ?? 0)) * 100);
        $sort = (int)($_POST['sort_order'] ?? 0);
        if ($gid && $name !== '') {
            db()->prepare("INSERT INTO modifier_options (group_id, name, price_delta_cents, sort_order, active) VALUES (?, ?, ?, ?, 1)")
                ->execute([$gid, $name, $delta, $sort]);
            flash('Option added.');
        }
    } elseif ($a === 'opt_update') {
        $id   = (int)($_POST['id'] ?? 0);
        $name = trim((string)($_POST['name'] ?? ''));
        $delta= (int)round(((float)($_POST['price_delta'] ?? 0)) * 100);
        $sort = (int)($_POST['sort_order'] ?? 0);
        if ($id && $name !== '') {
            db()->prepare("UPDATE modifier_options SET name=?, price_delta_cents=?, sort_order=? WHERE id=?")
                ->execute([$name, $delta, $sort, $id]);
            flash('Option updated.');
        }
    } elseif ($a === 'opt_delete') {
        $id = (int)($_POST['id'] ?? 0);
        db()->prepare("DELETE FROM modifier_options WHERE id=?")->execute([$id]);
        flash('Option removed.');
    }
    header('Location: modifiers.php'); exit;
}

$groups = db()->query("SELECT * FROM modifier_groups ORDER BY sort_order, name")->fetchAll();
$opts   = db()->query("SELECT * FROM modifier_options ORDER BY group_id, sort_order, name")->fetchAll();
$optsByGroup = [];
foreach ($opts as $o) $optsByGroup[(int)$o['group_id']][] = $o;

layout_head('Modifiers');
?>

<div class="pagehead reveal">
  <div>
    <h1 class="pagehead__title">Modifiers <span class="pagehead__count"><?= count($groups) ?></span></h1>
    <p class="pagehead__sub">Add-ons, options, and cooking choices customers can select</p>
  </div>
</div>

<section class="section reveal reveal--1">
  <div class="section__head">
    <h2 class="section__title">New Modifier Group</h2>
    <span class="section__no">e.g. "Cooking Temp", "Burger Add-ons"</span>
  </div>
  <div class="section__body">
    <form method="post" class="inline-form">
      <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
      <input type="hidden" name="action" value="group_add">
      <input type="text" name="name" placeholder="Group name" required style="flex:1;min-width:200px">
      <label class="check" style="padding:8px 14px">
        <input type="checkbox" name="required" value="1">
        <span>Required</span>
      </label>
      <label style="display:flex;flex-direction:column;gap:4px">
        <span class="lbl" style="margin:0">Min</span>
        <input type="number" name="min_select" value="0" min="0" style="width:80px">
      </label>
      <label style="display:flex;flex-direction:column;gap:4px">
        <span class="lbl" style="margin:0">Max</span>
        <input type="number" name="max_select" value="1" min="1" style="width:80px">
      </label>
      <button class="btn" type="submit" style="align-self:flex-end">+ Add Group</button>
    </form>
  </div>
</section>

<?php if (!$groups): ?>
  <div class="empty">
    <div class="empty__title">No modifier groups yet</div>
    <p>Create a group above to start organizing options.</p>
  </div>
<?php else: ?>
  <div class="drag-hint" style="margin-bottom:14px">
    <span class="drag-hint__icon">⋮⋮</span>
    Drag a group by its handle to reorder the groups, or drag an option row within a group. Changes save automatically.
  </div>
<?php endif; ?>

<div class="mgroups" data-reorder-sections="modifier_groups_reorder.php" data-csrf="<?= h(csrf_token()) ?>">
<?php foreach ($groups as $g): $gid = (int)$g['id']; ?>
<section class="mgroup reveal reveal--2" data-section-id="<?= $gid ?>">
  <div class="mgroup__head">
    <span class="drag-handle" aria-label="Drag to reorder group"></span>
    <span class="formsection__no">№<?= str_pad((string)$gid, 2, '0', STR_PAD_LEFT) ?></span>
    <form method="post" id="g-edit-<?= $gid ?>" style="display:contents">
      <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
      <input type="hidden" name="action" value="group_update">
      <input type="hidden" name="id" value="<?= $gid ?>">
    </form>
    <span class="grow">
      <input type="text" name="name" value="<?= h($g['name']) ?>" required form="g-edit-<?= $gid ?>">
    </span>
    <label class="check" style="padding:8px 14px">
      <input type="checkbox" name="required" value="1" <?= $g['required'] ? 'checked' : '' ?> form="g-edit-<?= $gid ?>">
      <span>Required</span>
    </label>
    <label style="display:flex;flex-direction:column;gap:4px">
      <span class="lbl" style="margin:0">Min</span>
      <input type="number" name="min_select" value="<?= (int)$g['min_select'] ?>" min="0" style="width:70px" form="g-edit-<?= $gid ?>">
    </label>
    <label style="display:flex;flex-direction:column;gap:4px">
      <span class="lbl" style="margin:0">Max</span>
      <input type="number" name="max_select" value="<?= (int)$g['max_select'] ?>" min="1" style="width:70px" form="g-edit-<?= $gid ?>">
    </label>
    <button class="btn btn--ghost btn--small" type="submit" form="g-edit-<?= $gid ?>">Save</button>
    <button class="btn btn--danger btn--small" type="submit" form="gdel-<?= $gid ?>"
            data-confirm="Delete group &quot;<?= h($g['name']) ?>&quot; and all its options?">Remove</button>
    <form id="gdel-<?= $gid ?>" method="post" style="display:none">
      <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
      <input type="hidden" name="action" value="group_delete">
      <input type="hidden" name="id" value="<?= $gid ?>">
    </form>
  </div>

  <table class="t" data-reorder="modifier_options_reorder.php" data-csrf="<?= h(csrf_token()) ?>" data-context="group_id=<?= $gid ?>">
    <thead><tr>
      <th style="width:36px"></th>
      <th>Option</th>
      <th class="right">Price Δ · <?= h(currency_code()) ?></th>
      <th>Sort</th>
      <th class="right"></th>
    </tr></thead>
    <tbody>
    <?php foreach (($optsByGroup[$gid] ?? []) as $o): $oid = (int)$o['id']; ?>
      <tr class="drag-row" data-id="<?= $oid ?>">
        <form id="o-edit-<?= $oid ?>" method="post">
          <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
          <input type="hidden" name="action" value="opt_update">
          <input type="hidden" name="id" value="<?= $oid ?>">
        </form>
        <td><span class="drag-handle" aria-label="Drag to reorder"></span></td>
        <td>
          <input type="text" name="name" value="<?= h($o['name']) ?>" required form="o-edit-<?= $oid ?>"
                 style="background:transparent;border-color:transparent;box-shadow:none;padding:8px 10px">
        </td>
        <td class="right">
          <input type="number" step="0.01" name="price_delta"
                 value="<?= number_format(((int)$o['price_delta_cents'])/100, 2, '.', '') ?>"
                 form="o-edit-<?= $oid ?>" style="width:120px;text-align:right">
        </td>
        <td>
          <input type="number" name="sort_order" value="<?= (int)$o['sort_order'] ?>" form="o-edit-<?= $oid ?>" style="width:80px">
        </td>
        <td class="right">
          <div class="btn-row" style="justify-content:flex-end;gap:6px">
            <button class="btn btn--ghost btn--small" type="submit" form="o-edit-<?= $oid ?>">Save</button>
            <button class="btn btn--danger btn--small" type="submit" form="o-del-<?= $oid ?>"
                    data-confirm="Delete option?">Del</button>
          </div>
          <form id="o-del-<?= $oid ?>" method="post" style="display:none">
            <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
            <input type="hidden" name="action" value="opt_delete">
            <input type="hidden" name="id" value="<?= $oid ?>">
          </form>
        </td>
      </tr>
    <?php endforeach; ?>

      <tr style="background:var(--paper-2)">
        <form id="o-add-<?= $gid ?>" method="post">
          <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
          <input type="hidden" name="action" value="opt_add">
          <input type="hidden" name="group_id" value="<?= $gid ?>">
        </form>
        <td></td>
        <td><input type="text" name="name" placeholder="+ New option…" required form="o-add-<?= $gid ?>"></td>
        <td class="right">
          <input type="number" step="0.01" name="price_delta" value="0" form="o-add-<?= $gid ?>" style="width:120px;text-align:right">
        </td>
        <td><input type="number" name="sort_order" value="0" form="o-add-<?= $gid ?>" style="width:80px"></td>
        <td class="right">
          <button class="btn btn--small" type="submit" form="o-add-<?= $gid ?>">Add</button>
        </td>
      </tr>
    </tbody>
  </table>
</section>
<?php endforeach; ?>
</div>

<?php layout_foot();

<?php
require __DIR__ . '/_admin_bootstrap.php';
require_admin(['admin']);

if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    require_csrf();
    $a = $_POST['action'] ?? '';

    if ($a === 'add') {
        $name = trim((string)($_POST['name'] ?? ''));
        $role = $_POST['role'] ?? 'cashier';
        $pin  = (string)($_POST['pin'] ?? '');
        if (!in_array($role, ['cashier','manager','admin'], true)) $role = 'cashier';
        if ($name !== '' && preg_match('/^\d{4,8}$/', $pin)) {
            $hash = password_hash($pin, PASSWORD_BCRYPT);
            db()->prepare("INSERT INTO users (name, pin_hash, role, active) VALUES (?, ?, ?, 1)")
                ->execute([$name, $hash, $role]);
            flash("Added '$name'.");
        } else {
            flash('Need a name and a 4–8 digit PIN.');
        }
    } elseif ($a === 'update') {
        $id   = (int)($_POST['id'] ?? 0);
        $name = trim((string)($_POST['name'] ?? ''));
        $role = $_POST['role'] ?? 'cashier';
        if (!in_array($role, ['cashier','manager','admin'], true)) $role = 'cashier';
        if ($id && $name !== '') {
            db()->prepare("UPDATE users SET name=?, role=? WHERE id=?")->execute([$name, $role, $id]);
            flash('Staff record updated.');
        }
    } elseif ($a === 'toggle') {
        $id = (int)($_POST['id'] ?? 0);
        if ($id !== (int)$_SESSION['admin_user_id']) {
            db()->prepare("UPDATE users SET active = 1 - active WHERE id=?")->execute([$id]);
            flash('Staff status updated.');
        } else {
            flash("You cannot deactivate yourself.");
        }
    } elseif ($a === 'reset_pin') {
        $id  = (int)($_POST['id'] ?? 0);
        $pin = (string)($_POST['pin'] ?? '');
        if ($id && preg_match('/^\d{4,8}$/', $pin)) {
            $hash = password_hash($pin, PASSWORD_BCRYPT);
            db()->prepare("UPDATE users SET pin_hash=? WHERE id=?")->execute([$hash, $id]);
            flash('PIN reset.');
        } else {
            flash('Need a 4–8 digit PIN.');
        }
    }
    header('Location: users.php'); exit;
}

$users = db()->query("SELECT id, name, role, active FROM users ORDER BY sort_order, active DESC, name")->fetchAll();
$me_id = (int)($_SESSION['admin_user_id'] ?? 0);

layout_head('Staff');
?>

<div class="pagehead reveal">
  <div>
    <h1 class="pagehead__title">Staff <span class="pagehead__count"><?= count($users) ?></span></h1>
    <p class="pagehead__sub">Manage cashiers, managers, and admins</p>
  </div>
</div>

<section class="section reveal reveal--1">
  <div class="section__head">
    <h2 class="section__title">Add a Staff Member</h2>
    <span class="section__no">Issue a PIN to begin</span>
  </div>
  <div class="section__body">
    <form method="post" class="inline-form">
      <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
      <input type="hidden" name="action" value="add">

      <label style="display:flex;flex-direction:column;gap:4px;flex:1;min-width:200px">
        <span class="lbl" style="margin:0">Name</span>
        <input type="text" name="name" placeholder="e.g. Anita Hodge" required>
      </label>

      <div style="display:flex;flex-direction:column;gap:4px">
        <span class="lbl" style="margin:0">Role</span>
        <div class="segmented">
          <input type="radio" id="role-c" name="role" value="cashier" checked>
          <label for="role-c">Cashier</label>
          <input type="radio" id="role-m" name="role" value="manager">
          <label for="role-m">Manager</label>
          <input type="radio" id="role-a" name="role" value="admin">
          <label for="role-a">Admin</label>
        </div>
      </div>

      <label style="display:flex;flex-direction:column;gap:4px">
        <span class="lbl" style="margin:0">PIN <span class="muted">(4–8 digits)</span></span>
        <input type="text" inputmode="numeric" pattern="\d{4,8}" name="pin" placeholder="••••" required style="width:160px;font-family:'JetBrains Mono',monospace;letter-spacing:0.4em;font-size:16px">
      </label>

      <button class="btn" type="submit" style="align-self:flex-end">+ Add Staff</button>
    </form>
  </div>
</section>

<section class="section reveal reveal--2" style="padding:0">
  <table class="t" data-reorder="users_reorder.php" data-csrf="<?= h(csrf_token()) ?>">
    <thead><tr>
      <th style="width:40px"></th>
      <th>Name</th>
      <th>Role</th>
      <th class="center">Active</th>
      <th>Reset PIN</th>
      <th class="right"></th>
    </tr></thead>
    <tbody>
    <?php foreach ($users as $u): $uid = (int)$u['id']; $is_me = $uid === $me_id; ?>
      <tr class="drag-row" data-id="<?= $uid ?>">
        <form id="u-edit-<?= $uid ?>" method="post">
          <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
          <input type="hidden" name="action" value="update">
          <input type="hidden" name="id" value="<?= $uid ?>">
        </form>
        <td><span class="drag-handle" aria-label="Drag to reorder"></span></td>
        <td>
          <div style="display:flex;align-items:center;gap:10px">
            <span class="who__avatar" style="width:34px;height:34px;font-size:13px;flex-shrink:0"><?= h(initials($u['name'])) ?></span>
            <input type="text" name="name" value="<?= h($u['name']) ?>" required form="u-edit-<?= $uid ?>"
                   style="font-weight:600;font-size:14.5px;background:transparent;border-color:transparent;box-shadow:none;padding:8px 10px">
            <?php if ($is_me): ?><span class="tag tag--blue">You</span><?php endif; ?>
          </div>
        </td>
        <td>
          <select name="role" form="u-edit-<?= $uid ?>" style="width:140px">
            <?php foreach (['cashier','manager','admin'] as $r): ?>
              <option value="<?= $r ?>" <?= $u['role']===$r?'selected':'' ?>><?= ucfirst($r) ?></option>
            <?php endforeach; ?>
          </select>
        </td>
        <td class="center">
          <button form="u-tog-<?= $uid ?>" type="submit"
                  class="toggle-btn <?= $u['active'] ? 'is-on' : '' ?>"
                  <?= $is_me ? 'disabled style="opacity:.5;cursor:not-allowed"' : '' ?>
                  aria-label="Toggle active"></button>
          <form id="u-tog-<?= $uid ?>" method="post" style="display:none">
            <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
            <input type="hidden" name="action" value="toggle">
            <input type="hidden" name="id" value="<?= $uid ?>">
          </form>
        </td>
        <td>
          <form method="post" class="inline-form" style="gap:6px">
            <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
            <input type="hidden" name="action" value="reset_pin">
            <input type="hidden" name="id" value="<?= $uid ?>">
            <input type="text" inputmode="numeric" pattern="\d{4,8}" name="pin" placeholder="new PIN"
                   style="width:120px;font-family:'JetBrains Mono',monospace;letter-spacing:0.3em">
            <button class="btn btn--ghost btn--small" type="submit">Reset</button>
          </form>
        </td>
        <td class="right">
          <button class="btn btn--ghost btn--small" type="submit" form="u-edit-<?= $uid ?>">Save</button>
        </td>
      </tr>
    <?php endforeach; ?>
    </tbody>
  </table>
  <div class="drag-hint">
    <span class="drag-hint__icon">⋮⋮</span>
    Drag any row by the handle to reorder staff. Changes save automatically.
  </div>
</section>

<?php layout_foot();

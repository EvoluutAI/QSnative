<?php
require __DIR__ . '/_admin_bootstrap.php';

$err = null;

if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    require_csrf();
    $pin = (string)($_POST['pin'] ?? '');
    if (!preg_match('/^\d{4,8}$/', $pin)) {
        $err = 'PIN must be 4–8 digits.';
    } else {
        $users = db()->query("SELECT id, name, pin_hash, role FROM users WHERE active = 1 AND role IN ('manager','admin')")->fetchAll();
        $matched = null;
        foreach ($users as $u) {
            if (password_verify($pin, $u['pin_hash'])) { $matched = $u; break; }
        }
        if (!$matched) {
            usleep(400_000);
            $err = 'Invalid PIN, or your role does not have admin access.';
        } else {
            session_regenerate_id(true);
            $_SESSION['admin_user_id'] = (int)$matched['id'];
            flash("Welcome back, {$matched['name']}.");
            header('Location: index.php'); exit;
        }
    }
}

layout_head('Sign in', false);
?>

<div class="gate__pre">
  <span class="gate__pre__dot"></span>
  System online · <?= gmdate('H:i') ?> UTC
</div>
<div class="gate__post">
  <strong>GetQuick POS</strong> · Admin Console
</div>
<div class="gate__year">© <?= gmdate('Y') ?></div>

<div class="gate">
  <div class="gate__card reveal">
    <div class="gate__logo">G</div>
    <h1 class="gate__brand">GetQuick POS</h1>
    <div class="gate__loc">Admin Console · Anguilla</div>

    <form method="post" autocomplete="off" id="login-form">
      <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">

      <div class="gate__lbl">Enter Your PIN</div>

      <div class="pin-display" id="pin-dots" aria-hidden="true">
        <span class="pin-dot"></span><span class="pin-dot"></span>
        <span class="pin-dot"></span><span class="pin-dot"></span>
      </div>

      <input type="password" inputmode="numeric" pattern="\d{4,8}" name="pin"
             id="pin-input" required maxlength="8" autocomplete="off"
             style="position:absolute;opacity:0;pointer-events:none;width:1px;height:1px"
             aria-label="PIN">

      <div class="keypad" role="group" aria-label="Numeric keypad">
        <?php foreach ([1,2,3,4,5,6,7,8,9] as $n): ?>
          <button type="button" data-k="<?= $n ?>"><?= $n ?></button>
        <?php endforeach; ?>
        <button type="button" class="kp-aux" data-k="clr">Clear</button>
        <button type="button" data-k="0">0</button>
        <button type="button" class="kp-aux" data-k="del">⌫</button>
      </div>

      <button class="btn" type="submit" style="width:100%">Sign In</button>

      <?php if ($err): ?>
        <div class="gate__error"><?= h($err) ?></div>
      <?php endif; ?>

      <p class="gate__hint">
        Manager <code>5678</code> · Admin <code>9999</code>
      </p>
    </form>
  </div>
</div>

<?php layout_foot();

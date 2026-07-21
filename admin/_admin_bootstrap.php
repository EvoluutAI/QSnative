<?php
// Shared bootstrap for the web admin: session, DB, auth, layout helpers.
declare(strict_types=1);

mb_internal_encoding('UTF-8');
date_default_timezone_set('UTC');

session_start();

$CFG = require __DIR__ . '/../api/_config.php';
require_once __DIR__ . '/../api/_uploads.php';
require_once __DIR__ . '/../api/_customers.php';
require_once __DIR__ . '/../api/_settings.php';

// ---------- DB ----------
function db(): PDO {
    static $pdo = null;
    if ($pdo) return $pdo;
    global $CFG;
    $d = $CFG['db'];
    $dsn = "mysql:host={$d['host']};port={$d['port']};dbname={$d['name']};charset={$d['charset']}";
    $pdo = new PDO($dsn, $d['user'], $d['pass'], [
        PDO::ATTR_ERRMODE            => PDO::ERRMODE_EXCEPTION,
        PDO::ATTR_DEFAULT_FETCH_MODE => PDO::FETCH_ASSOC,
        PDO::ATTR_EMULATE_PREPARES   => false,
    ]);
    return $pdo;
}

// ---------- Helpers ----------
function h(?string $s): string { return htmlspecialchars((string)$s, ENT_QUOTES | ENT_SUBSTITUTE, 'UTF-8'); }
function fmt_money(int $cents): string { return '$' . number_format($cents / 100, 2); }
function dollars_to_cents(string $s): int {
    $s = trim(str_replace([',', '$'], '', $s));
    return (int) round(((float)$s) * 100);
}
function tag_by_uid(string $tagUid): ?array {
    $stmt = db()->prepare("SELECT id, tag_uid, customer_id, holder_name, balance_cents, points_balance, active
                           FROM tag_accounts WHERE tag_uid = ?");
    $stmt->execute([$tagUid]);
    return $stmt->fetch() ?: null;
}
function fmt_money_parts(int $cents): array {
    $whole = intdiv($cents, 100);
    $frac  = abs($cents % 100);
    return [number_format($whole), str_pad((string)$frac, 2, '0', STR_PAD_LEFT)];
}
function csrf_token(): string {
    if (empty($_SESSION['csrf'])) $_SESSION['csrf'] = bin2hex(random_bytes(16));
    return $_SESSION['csrf'];
}
function require_csrf(): void {
    if (($_POST['csrf'] ?? '') !== ($_SESSION['csrf'] ?? '?')) {
        http_response_code(400);
        die('Bad CSRF token. Go back and retry.');
    }
}
function flash(string $msg = null): ?string {
    if ($msg !== null) { $_SESSION['flash'] = $msg; return null; }
    $m = $_SESSION['flash'] ?? null; unset($_SESSION['flash']); return $m;
}
function business_name(): string {
    static $cache = null;
    if ($cache !== null) return $cache;
    try {
        $cache = (string)(db()->query("SELECT v FROM settings WHERE k='business_name'")->fetchColumn() ?: 'GetQuick');
    } catch (Throwable $e) { $cache = 'GetQuick'; }
    return $cache;
}
function currency_code(): string {
    static $cache = null;
    if ($cache !== null) return $cache;
    try {
        $cache = strtoupper((string)(db()->query("SELECT v FROM settings WHERE k='currency'")->fetchColumn() ?: 'USD'));
    } catch (Throwable $e) { $cache = 'USD'; }
    return $cache;
}
function currency_name(?string $code = null): string {
    $c = strtoupper($code ?? currency_code());
    return [
        'USD' => 'US dollars',
        'XCD' => 'Eastern Caribbean dollars',
        'CAD' => 'Canadian dollars',
        'AUD' => 'Australian dollars',
        'GBP' => 'pounds sterling',
        'EUR' => 'euros',
        'JPY' => 'Japanese yen',
        'MXN' => 'Mexican pesos',
        'BBD' => 'Barbadian dollars',
        'JMD' => 'Jamaican dollars',
        'TTD' => 'Trinidad & Tobago dollars',
    ][$c] ?? $c;
}
function currency_symbol(?string $code = null): string {
    $c = strtoupper($code ?? currency_code());
    return [
        'GBP' => '£', 'EUR' => '€', 'JPY' => '¥',
    ][$c] ?? '$';
}
function initials(string $name): string {
    $parts = preg_split('/\s+/', trim($name));
    $a = mb_substr($parts[0] ?? '', 0, 1);
    $b = mb_substr($parts[count($parts)-1] ?? '', 0, 1);
    return mb_strtoupper($a . ($b !== $a ? $b : ''));
}

/** Circular customer photo, or initials when there is no photo. Shared by the
 *  customers roster and the customer profile. photo_url is stored relative to admin/. */
function customer_avatar(array $c, int $size = 44): string {
    if (!empty($c['photo_url'])) {
        return '<div style="width:' . $size . 'px;height:' . $size . 'px;border-radius:50%;background:#f1f5f9 url(\'' . h($c['photo_url']) . '\') center/cover;border:1px solid var(--rule)"></div>';
    }
    return '<div style="width:' . $size . 'px;height:' . $size . 'px;border-radius:50%;background:var(--paper-3);display:grid;place-items:center;color:var(--mute-2);font-size:' . (int)round($size * 0.32) . 'px;font-weight:600">'
        . h(initials((string)$c['name'])) . '</div>';
}

// ---------- Auth ----------
function admin_user(): ?array {
    if (empty($_SESSION['admin_user_id'])) return null;
    $stmt = db()->prepare("SELECT id, name, role, active FROM users WHERE id = ? AND active = 1");
    $stmt->execute([$_SESSION['admin_user_id']]);
    return $stmt->fetch() ?: null;
}
function require_admin(array $roles = ['manager','admin']): array {
    $u = admin_user();
    if (!$u || !in_array($u['role'], $roles, true)) {
        header('Location: login.php'); exit;
    }
    return $u;
}

// ---------- Layout ----------
function layout_head(string $title, bool $chrome = true): void {
    $u = admin_user();
    $self = basename($_SERVER['PHP_SELF']);
    ?><!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title><?= h($title) ?> · GetQuick</title>
<link rel="preconnect" href="https://fonts.googleapis.com">
<link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
<link rel="stylesheet" href="assets/admin.css">
<meta name="theme-color" content="#1d4ed8">
</head>
<body>
<?php if ($chrome && $u): ?>
<header class="masthead">
  <div class="masthead__top">
    <a href="index.php" class="wordmark" aria-label="GetQuick — Home">
      <span class="wordmark__logo">G</span>
      <span class="wordmark__brand">GetQuick<span>POS</span></span>
    </a>
    <div class="who">
      <span class="who__person">
        <span class="who__avatar"><?= h(initials($u['name'])) ?></span>
        <?= h($u['name']) ?>
      </span>
      <span class="who__role"><?= h($u['role']) ?></span>
      <a class="who__out" href="logout.php">Sign out</a>
    </div>
  </div>
  <nav class="subnav" role="navigation" aria-label="Primary">
    <a href="index.php"      class="subnav__link <?= $self==='index.php'?'is-active':'' ?>">Dashboard</a>
    <a href="items.php"      class="subnav__link <?= str_starts_with($self,'item')?'is-active':'' ?>">Items</a>
    <a href="categories.php" class="subnav__link <?= str_starts_with($self,'categor')?'is-active':'' ?>">Categories</a>
    <a href="modifiers.php"  class="subnav__link <?= str_starts_with($self,'modifier')?'is-active':'' ?>">Modifiers</a>
    <a href="activities.php" class="subnav__link <?= str_starts_with($self,'activit')?'is-active':'' ?>">Activities</a>
    <a href="rewards.php"    class="subnav__link <?= str_starts_with($self,'reward')?'is-active':'' ?>">Redeem Points</a>
    <a href="customers.php"  class="subnav__link <?= str_starts_with($self,'customer')?'is-active':'' ?>">Customers</a>
    <a href="users.php"      class="subnav__link <?= $self==='users.php'?'is-active':'' ?>">Staff</a>
    <a href="settings.php"   class="subnav__link <?= $self==='settings.php'?'is-active':'' ?>">Settings</a>
  </nav>
</header>
<?php endif; ?>
<main class="container">
<?php if ($f = flash()): ?><div class="flash"><?= h($f) ?></div><?php endif; ?>
<?php
}
function layout_foot(): void { ?>
</main>
<div class="modal" id="app-modal" hidden role="dialog" aria-modal="true" aria-labelledby="app-modal-title">
  <div class="modal__backdrop"></div>
  <aside class="modal__panel">
    <header class="modal__header">
      <div class="modal__heading">
        <span class="modal__eyebrow"></span>
        <h2 class="modal__title" id="app-modal-title">Loading</h2>
      </div>
      <button type="button" class="modal__close" aria-label="Close (the only way out)">×</button>
    </header>
    <div class="modal__body"></div>
  </aside>
</div>
<script src="assets/admin.js" defer></script>
</body></html>
<?php }

// ---------- Item fetch (single, with category name) ----------
function fetch_item_with_cat(int $id): ?array {
    $stmt = db()->prepare("
        SELECT i.id, i.name, i.sku, i.price_cents, i.quick_add, i.active, i.sort_order, i.image_url,
               c.name AS cat_name
        FROM items i
        LEFT JOIN categories c ON c.id = i.category_id
        WHERE i.id = ?
    ");
    $stmt->execute([$id]);
    return $stmt->fetch() ?: null;
}

// ---------- Row renderer (shared between items.php list and item_edit.php AJAX response) ----------
function render_item_row(array $i, bool $dragMode = false): string {
    ob_start();
    $cat_name = $i['cat_name'] ?? null;
    ?>
    <tr<?= $dragMode ? ' class="drag-row"' : '' ?> data-id="<?= (int)$i['id'] ?>">
      <?php if ($dragMode): ?>
        <td><span class="drag-handle" aria-label="Drag to reorder"></span></td>
      <?php endif; ?>
      <td>
        <?php if (!empty($i['image_url'])): ?>
          <div style="width:44px;height:44px;border-radius:8px;background:#f1f5f9 url('<?= h($i['image_url']) ?>') center/cover;border:1px solid var(--rule)"></div>
        <?php else: ?>
          <div style="width:44px;height:44px;border-radius:8px;background:var(--paper-3);display:grid;place-items:center;color:var(--mute-2);font-size:18px;font-weight:600">
            <?= h(mb_strtoupper(mb_substr($i['name'], 0, 1))) ?>
          </div>
        <?php endif; ?>
      </td>
      <td>
        <a class="cell-title" href="item_edit.php?id=<?= (int)$i['id'] ?>"
           data-modal-open data-modal-eyebrow="Item №<?= str_pad((string)$i['id'], 3, '0', STR_PAD_LEFT) ?>"
           data-modal-title="<?= h($i['name']) ?>"><?= h($i['name']) ?></a>
        <?php if (!empty($i['sku'])): ?><span class="cell-sub"><?= h($i['sku']) ?></span><?php endif; ?>
      </td>
      <td>
        <?php if ($cat_name): ?>
          <span class="tag"><?= h($cat_name) ?></span>
        <?php else: ?>
          <span class="muted mono" style="font-size:11px">—</span>
        <?php endif; ?>
      </td>
      <td class="right price"><?= fmt_money((int)$i['price_cents']) ?></td>
      <td class="center">
        <form method="post" action="items.php" style="display:inline">
          <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
          <input type="hidden" name="action" value="toggle_quick">
          <input type="hidden" name="id" value="<?= (int)$i['id'] ?>">
          <button type="submit" class="star-btn <?= $i['quick_add'] ? 'is-on' : '' ?>"
                  aria-label="<?= $i['quick_add'] ? 'Remove from featured' : 'Add to featured' ?>">
            <?= $i['quick_add'] ? '★' : '☆' ?>
          </button>
        </form>
      </td>
      <td class="center">
        <form method="post" action="items.php" style="display:inline">
          <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
          <input type="hidden" name="action" value="toggle_active">
          <input type="hidden" name="id" value="<?= (int)$i['id'] ?>">
          <button type="submit" class="toggle-btn <?= $i['active'] ? 'is-on' : '' ?>"
                  aria-label="<?= $i['active'] ? 'Deactivate item' : 'Activate item' ?>"
                  aria-pressed="<?= $i['active'] ? 'true' : 'false' ?>"></button>
        </form>
      </td>
      <td class="right">
        <a class="btn btn--ghost btn--small" href="item_edit.php?id=<?= (int)$i['id'] ?>"
           data-modal-open data-modal-eyebrow="Item №<?= str_pad((string)$i['id'], 3, '0', STR_PAD_LEFT) ?>"
           data-modal-title="<?= h($i['name']) ?>">Edit</a>
      </td>
    </tr>
    <?php
    return (string)ob_get_clean();
}

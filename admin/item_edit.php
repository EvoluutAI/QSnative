<?php
require __DIR__ . '/_admin_bootstrap.php';
require_admin();

// Detect modal / AJAX mode
$isModal = !empty($_REQUEST['modal'])
        || (($_SERVER['HTTP_X_REQUESTED_WITH'] ?? '') === 'XMLHttpRequest');

$id = (int)($_GET['id'] ?? $_POST['id'] ?? 0);
$item = null;
$assignedGroups = [];

if ($id > 0) {
    $stmt = db()->prepare("SELECT * FROM items WHERE id = ?");
    $stmt->execute([$id]);
    $item = $stmt->fetch();
    if (!$item) {
        if ($isModal) {
            header('Content-Type: application/json');
            http_response_code(404);
            echo json_encode(['ok' => false, 'err' => 'Item not found.']);
            exit;
        }
        flash('Item not found.'); header('Location: items.php'); exit;
    }
    $g = db()->prepare("SELECT group_id FROM item_modifier_groups WHERE item_id = ?");
    $g->execute([$id]);
    $assignedGroups = array_map('intval', array_column($g->fetchAll(), 'group_id'));
}

$cats   = db()->query("SELECT id, name FROM categories WHERE active=1 ORDER BY sort_order, name")->fetchAll();
$taxes  = db()->query("SELECT id, name, rate_bp, inclusive FROM tax_rates WHERE active=1 ORDER BY id")->fetchAll();
$mgroups= db()->query("SELECT id, name FROM modifier_groups ORDER BY name")->fetchAll();

$err = null;

function handle_image_upload(?int $itemId, string $slug, string $currentUrl): ?string {
    if (empty($_FILES['image']) || ($_FILES['image']['error'] ?? UPLOAD_ERR_NO_FILE) === UPLOAD_ERR_NO_FILE) {
        return null;
    }
    $f = $_FILES['image'];
    if ($f['error'] !== UPLOAD_ERR_OK) {
        throw new RuntimeException('Upload failed (code ' . $f['error'] . ')');
    }
    if ($f['size'] > 5 * 1024 * 1024) {
        throw new RuntimeException('Image too large (max 5MB)');
    }
    $allowed = ['image/jpeg' => 'jpg', 'image/png' => 'png', 'image/webp' => 'webp', 'image/gif' => 'gif'];
    $mime = mime_content_type($f['tmp_name']) ?: $f['type'];
    if (!isset($allowed[$mime])) {
        throw new RuntimeException('Unsupported image type (' . htmlspecialchars($mime) . ')');
    }
    $ext = $allowed[$mime];
    $dir = __DIR__ . '/uploads/items';
    if (!is_dir($dir)) {
        if (!@mkdir($dir, 0777, true) && !is_dir($dir)) {
            throw new RuntimeException('Cannot create upload directory: ' . $dir);
        }
        @chmod($dir, 0777);
    }
    if (!is_writable($dir)) {
        $perms  = substr(sprintf('%o', @fileperms($dir) ?: 0), -4);
        $owner  = function_exists('posix_getpwuid') && @fileowner($dir) !== false
                  ? (posix_getpwuid(fileowner($dir))['name'] ?? '?') : '?';
        $apache = function_exists('posix_getpwuid') ? (posix_getpwuid(posix_geteuid())['name'] ?? '?') : '?';
        throw new RuntimeException(
            "Upload directory is not writable. Path: $dir · perms: $perms · owner: $owner · apache user: $apache. " .
            "Fix on macOS XAMPP: `chmod 777 " . $dir . "`"
        );
    }

    $clean = trim(strtolower(preg_replace('/[^a-z0-9]+/i', '-', $slug ?: 'item')), '-');
    $clean = $clean ?: 'item';
    $name  = $clean . '-' . substr(bin2hex(random_bytes(6)), 0, 8) . '.' . $ext;
    $dest  = $dir . '/' . $name;
    if (!@move_uploaded_file($f['tmp_name'], $dest)) {
        $err = error_get_last();
        $msg = $err['message'] ?? 'unknown error';
        throw new RuntimeException("Could not save uploaded image to $dest — $msg");
    }
    @chmod($dest, 0644);

    if ($currentUrl && str_starts_with($currentUrl, 'uploads/items/')) {
        $old = __DIR__ . '/' . $currentUrl;
        if (is_file($old)) @unlink($old);
    }
    return 'uploads/items/' . $name;
}

if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    require_csrf();

    $name        = trim((string)($_POST['name'] ?? ''));
    $sku         = trim((string)($_POST['sku'] ?? '')) ?: null;
    $barcode     = trim((string)($_POST['barcode'] ?? '')) ?: null;
    $priceDollars= (float)($_POST['price'] ?? 0);
    $price_cents = (int)round($priceDollars * 100);
    $cat         = (int)($_POST['category_id'] ?? 0) ?: null;
    $tax         = (int)($_POST['tax_rate_id'] ?? 0) ?: null;
    $quick       = !empty($_POST['quick_add']) ? 1 : 0;
    $active      = !empty($_POST['active'])    ? 1 : 0;
    $sort        = (int)($_POST['sort_order'] ?? 0);
    $existingUrl = trim((string)($_POST['image_url'] ?? ''));
    $groups      = array_map('intval', (array)($_POST['groups'] ?? []));
    $clearImage  = !empty($_POST['clear_image']);
    $dragMode    = !empty($_POST['drag_mode']);

    if ($name === '')        $err = 'Name is required.';
    elseif ($price_cents < 0) $err = 'Price cannot be negative.';

    $imageUrl = $existingUrl ?: null;

    if (!$err) {
        try {
            $newImage = handle_image_upload($id, $name, (string)($item['image_url'] ?? ''));
            if ($newImage) {
                $imageUrl = $newImage;
            } elseif ($clearImage) {
                if (!empty($item['image_url']) && str_starts_with($item['image_url'], 'uploads/items/')) {
                    $old = __DIR__ . '/' . $item['image_url'];
                    if (is_file($old)) @unlink($old);
                }
                $imageUrl = null;
            }
        } catch (Throwable $e) {
            $err = $e->getMessage();
        }
    }

    if (!$err) {
        $isUpdate = $id > 0;
        if ($isUpdate) {
            $stmt = db()->prepare("
                UPDATE items
                SET name=?, sku=?, barcode=?, price_cents=?, tax_rate_id=?, category_id=?,
                    image_url=?, quick_add=?, sort_order=?, active=?
                WHERE id = ?
            ");
            $stmt->execute([$name, $sku, $barcode, $price_cents, $tax, $cat, $imageUrl, $quick, $sort, $active, $id]);
        } else {
            $stmt = db()->prepare("
                INSERT INTO items (name, sku, barcode, price_cents, tax_rate_id, category_id,
                                   image_url, quick_add, sort_order, active)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ");
            $stmt->execute([$name, $sku, $barcode, $price_cents, $tax, $cat, $imageUrl, $quick, $sort, $active]);
            $id = (int)db()->lastInsertId();
        }

        db()->prepare("DELETE FROM item_modifier_groups WHERE item_id = ?")->execute([$id]);
        if ($groups) {
            $ins = db()->prepare("INSERT INTO item_modifier_groups (item_id, group_id, sort_order) VALUES (?, ?, ?)");
            $i = 0;
            foreach ($groups as $gid) { $ins->execute([$id, $gid, $i++]); }
        }

        if ($isModal) {
            header('Content-Type: application/json');
            $row_html = '';
            if ($isUpdate) {
                $fresh = fetch_item_with_cat($id);
                if ($fresh) $row_html = render_item_row($fresh, $dragMode);
            }
            echo json_encode([
                'ok'       => true,
                'id'       => $id,
                'mode'     => $isUpdate ? 'updated' : 'created',
                'row_html' => $row_html,
                'message'  => $isUpdate ? 'Item updated' : 'Item created',
            ]);
            exit;
        }

        flash('Item saved.');
        header('Location: items.php'); exit;
    }

    if ($isModal) {
        header('Content-Type: application/json');
        http_response_code(400);
        echo json_encode(['ok' => false, 'err' => $err]);
        exit;
    }
}

$val = function (string $k, $default = '') use ($item) {
    if ($_SERVER['REQUEST_METHOD'] === 'POST') return $_POST[$k] ?? '';
    if ($item && array_key_exists($k, $item)) return $item[$k];
    return $default;
};

$currentImage = (string)$val('image_url');
$pageTitle    = $id ? 'Edit Item' : 'New Item';
$titleNumber  = $id ? '№' . str_pad((string)$id, 3, '0', STR_PAD_LEFT) : 'New Entry';

// ---- Render the form (shared between full page and modal) ----
$renderForm = function () use ($id, $item, $cats, $taxes, $mgroups, $assignedGroups, $val, $currentImage, $isModal, $err) {
?>
<form method="post" action="item_edit.php" enctype="multipart/form-data" class="section reveal reveal--1" style="<?= $isModal ? 'background:transparent;border:none;box-shadow:none;margin:0;padding:24px 28px 28px' : 'padding:28px 32px' ?>">
  <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
  <?php if ($id > 0): ?><input type="hidden" name="id" value="<?= (int)$id ?>"><?php endif; ?>
  <?php if ($isModal):  ?><input type="hidden" name="modal" value="1"><?php endif; ?>

  <?php if ($err): ?>
    <div class="flash flash--err" style="margin-bottom:18px"><?= h($err) ?></div>
  <?php endif; ?>

  <!-- 1. Basic -->
  <div class="formsection">
    <div class="formsection__head">
      <span class="formsection__no">01</span>
      <span class="formsection__title">Basic Information</span>
    </div>
    <div class="form-grid">
      <label class="field full">
        <span class="field__label">Item Name<span class="req">*</span></span>
        <input type="text" name="name" required value="<?= h((string)$val('name')) ?>" autofocus
               style="font-weight:600;font-size:16px">
      </label>

      <label class="field">
        <span class="field__label">Category</span>
        <select name="category_id">
          <option value="0">— None —</option>
          <?php foreach ($cats as $c): ?>
            <option value="<?= (int)$c['id'] ?>" <?= (int)$val('category_id') === (int)$c['id'] ? 'selected' : '' ?>><?= h($c['name']) ?></option>
          <?php endforeach; ?>
        </select>
      </label>

      <label class="field">
        <span class="field__label">Sort Order</span>
        <input type="number" name="sort_order" value="<?= h((string)$val('sort_order', 0)) ?>">
      </label>

      <label class="field">
        <span class="field__label">SKU</span>
        <input type="text" name="sku" value="<?= h((string)$val('sku')) ?>" placeholder="e.g. MN-BURG">
      </label>

      <label class="field">
        <span class="field__label">Barcode</span>
        <input type="text" name="barcode" value="<?= h((string)$val('barcode')) ?>" placeholder="optional">
      </label>
    </div>
  </div>

  <!-- 2. Pricing -->
  <div class="formsection">
    <div class="formsection__head">
      <span class="formsection__no">02</span>
      <span class="formsection__title">Pricing</span>
      <span class="formsection__hint">In <?= h(currency_name()) ?> (<?= h(currency_code()) ?>)</span>
    </div>
    <div class="form-grid">
      <label class="field">
        <span class="field__label">Price <span class="muted" style="font-weight:400">(<?= h(currency_code()) ?>)</span></span>
        <input type="number" step="0.01" min="0" name="price"
               value="<?= h(number_format(((int)$val('price_cents', 0))/100, 2, '.', '')) ?>"
               style="font-size:16px">
      </label>

      <label class="field">
        <span class="field__label">Tax Rate</span>
        <select name="tax_rate_id">
          <?php foreach ($taxes as $t): ?>
            <option value="<?= (int)$t['id'] ?>" <?= (int)$val('tax_rate_id', 1) === (int)$t['id'] ? 'selected' : '' ?>>
              <?= h($t['name']) ?><?= $t['rate_bp']>0 ? ' ('.($t['rate_bp']/100).'%'.($t['inclusive']?' incl':'').')' : '' ?>
            </option>
          <?php endforeach; ?>
        </select>
      </label>
    </div>
  </div>

  <!-- 3. Image -->
  <div class="formsection">
    <div class="formsection__head">
      <span class="formsection__no">03</span>
      <span class="formsection__title">Image</span>
      <span class="formsection__hint">JPG, PNG, WebP, GIF · 5MB max</span>
    </div>
    <div class="uploader" data-uploader data-uploader-url="#image_url_field">
      <div class="uploader__preview <?= $currentImage ? 'has-image' : '' ?>"
           style="<?= $currentImage ? "background-image:url('".h($currentImage)."')" : '' ?>">
        <span<?= $currentImage ? ' style="display:none"' : '' ?>>No image yet<br><small>Upload or paste a URL</small></span>
      </div>
      <div class="uploader__controls">
        <div class="uploader__file">
          <button type="button" class="btn btn--ghost">Choose Image…</button>
          <input type="file" name="image" accept="image/png,image/jpeg,image/webp,image/gif">
        </div>
        <label class="field" style="margin:0">
          <span class="field__label">Or paste an image URL</span>
          <input type="url" id="image_url_field" name="image_url" value="<?= h($currentImage) ?>" placeholder="https://...">
        </label>
        <?php if ($currentImage): ?>
          <label class="check" style="padding:6px 12px;align-self:flex-start">
            <input type="checkbox" name="clear_image" value="1">
            Remove current image on save
          </label>
        <?php endif; ?>
      </div>
    </div>
  </div>

  <!-- 4. Visibility -->
  <div class="formsection">
    <div class="formsection__head">
      <span class="formsection__no">04</span>
      <span class="formsection__title">Visibility</span>
    </div>

    <div class="form-grid">
      <div class="field">
        <span class="field__label">Featured</span>
        <label class="switch">
          <input type="checkbox" name="quick_add" value="1" class="switch__input" <?= ((int)$val('quick_add', 0)) ? 'checked' : '' ?>>
          <span class="switch__track"></span>
          <span class="switch__label">
            Show on Quick-Add
            <small>Appear on the top sellers grid</small>
          </span>
        </label>
      </div>

      <div class="field">
        <span class="field__label">Status</span>
        <label class="switch">
          <input type="checkbox" name="active" value="1" class="switch__input" <?= ((int)$val('active', 1)) ? 'checked' : '' ?>>
          <span class="switch__track"></span>
          <span class="switch__label">
            Active
            <small>Available for sale right now</small>
          </span>
        </label>
      </div>
    </div>
  </div>

  <?php if ($mgroups): ?>
  <!-- 5. Modifiers -->
  <div class="formsection">
    <div class="formsection__head">
      <span class="formsection__no">05</span>
      <span class="formsection__title">Modifiers</span>
    </div>
    <div class="checkrow">
      <?php foreach ($mgroups as $g): $on = in_array((int)$g['id'], $assignedGroups, true); ?>
        <label class="check <?= $on ? 'is-on' : '' ?>">
          <input type="checkbox" name="groups[]" value="<?= (int)$g['id'] ?>" <?= $on ? 'checked' : '' ?>>
          <?= h($g['name']) ?>
        </label>
      <?php endforeach; ?>
    </div>
  </div>
  <?php endif; ?>

  <div class="divider"></div>

  <div class="btn-row" style="justify-content:flex-end">
    <?php if (!$isModal): ?>
      <a class="btn btn--ghost" href="items.php">Cancel</a>
    <?php endif; ?>
    <button class="btn" type="submit"><?= $id ? 'Save Changes' : 'Create Item' ?></button>
  </div>
</form>
<?php
}; // end $renderForm

if ($isModal) {
    // Bare fragment for the modal — no chrome, just the form.
    // The wrapper carries data-modal-title / data-modal-eyebrow that JS reads to update the panel header.
    header('Content-Type: text/html; charset=utf-8');
    ?>
    <div data-modal-title="<?= h($pageTitle) ?>" data-modal-eyebrow="<?= h($titleNumber) ?>">
      <?php $renderForm(); ?>
    </div>
    <?php
    exit;
}

// Full page render
layout_head($pageTitle);
?>

<div class="pagehead reveal">
  <div>
    <h1 class="pagehead__title">
      <?= h($pageTitle) ?>
      <?php if ($id): ?><span class="pagehead__count"><?= h($titleNumber) ?></span><?php endif; ?>
    </h1>
    <p class="pagehead__sub"><?= $id ? 'Modify dish details, pricing, and modifiers' : 'Add a new dish to your menu' ?></p>
  </div>
  <div class="pagehead__actions">
    <a class="btn btn--ghost" href="items.php">← Back</a>
  </div>
</div>

<?php $renderForm(); ?>

<?php layout_foot();

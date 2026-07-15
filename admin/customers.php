<?php
require __DIR__ . '/_admin_bootstrap.php';
require_admin();  // managers + admins

if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    require_csrf();
    $a   = $_POST['action'] ?? '';
    $pdo = db();

    if ($a === 'add' || $a === 'update') {
        $id    = (int)($_POST['id'] ?? 0);
        $name  = trim((string)($_POST['name'] ?? ''));
        $email = trim((string)($_POST['email'] ?? '')) ?: null;
        $phone = trim((string)($_POST['phone'] ?? '')) ?: null;
        $keyfob = trim((string)($_POST['keyfob'] ?? ''));

        if ($name === '') {
            flash('A name is required.');
        } elseif ($email !== null && !filter_var($email, FILTER_VALIDATE_EMAIL)) {
            flash('That email address does not look right.');
        } elseif ($keyfob !== '' && !preg_match('/^\d{1,32}$/', $keyfob)) {
            flash('Keyfob must be the numeric id read from the wristband.');
        } else {
            $current = $id > 0 ? customer_by_id($id) : null;
            if ($id > 0 && !$current) {
                flash('Customer not found.');
                header('Location: customers.php'); exit;
            }

            // Photo is written before the transaction; the filesystem can't roll back.
            $photoUrl = $current['photo_url'] ?? null;
            $oldPhoto = null;
            try {
                if (upload_present($_FILES['photo'] ?? null)) {
                    $photoUrl = save_uploaded_image($_FILES['photo'], 'customers', $name);
                    $oldPhoto = $current['photo_url'] ?? null;
                }
            } catch (Throwable $e) {
                flash($e->getMessage());
                header('Location: customers.php'); exit;
            }

            try {
                $pdo->beginTransaction();
                if ($id > 0) {
                    $pdo->prepare("UPDATE customers SET name=?, email=?, phone=?, photo_url=? WHERE id=?")
                        ->execute([$name, $email, $phone, $photoUrl, $id]);
                } else {
                    // Inline row "Save" doesn't post contactable; the add form does (default on).
                    $contactable = bool_flag($_POST['contactable'] ?? null, true);
                    $pdo->prepare("INSERT INTO customers (name, email, phone, photo_url, active, contactable) VALUES (?,?,?,?,1,?)")
                        ->execute([$name, $email, $phone, $photoUrl, $contactable]);
                    $id = (int)$pdo->lastInsertId();
                }
                // holder_name is a denormalized mirror of customers.name.
                $pdo->prepare("UPDATE wristband_accounts SET holder_name=? WHERE customer_id=?")->execute([$name, $id]);

                if ($keyfob !== '') {
                    $sel = $pdo->prepare("SELECT id, customer_id FROM wristband_accounts WHERE keyfob=? FOR UPDATE");
                    $sel->execute([$keyfob]);
                    $wristband = $sel->fetch();
                    if ($wristband && (int)$wristband['customer_id'] > 0 && (int)$wristband['customer_id'] !== $id) {
                        $pdo->rollBack();
                        if ($oldPhoto !== null) delete_uploaded_image($photoUrl);
                        flash("Keyfob $keyfob already belongs to another customer.");
                        header('Location: customers.php'); exit;
                    }
                    if ($wristband) {
                        $pdo->prepare("UPDATE wristband_accounts SET customer_id=?, holder_name=? WHERE id=?")
                            ->execute([$id, $name, (int)$wristband['id']]);
                    } else {
                        $pdo->prepare("INSERT INTO wristband_accounts (keyfob, customer_id, holder_name, balance_cents) VALUES (?,?,?,0)")
                            ->execute([$keyfob, $id, $name]);
                    }
                }
                $pdo->commit();
            } catch (Throwable $e) {
                if ($pdo->inTransaction()) $pdo->rollBack();
                if ($oldPhoto !== null) delete_uploaded_image($photoUrl);
                throw $e;
            }

            if ($oldPhoto !== null) delete_uploaded_image($oldPhoto);
            flash($a === 'add' ? "Added '$name'." : "Saved '$name'.");
        }

    } elseif ($a === 'toggle_active') {
        $id = (int)($_POST['id'] ?? 0);
        $pdo->prepare("UPDATE customers SET active = 1 - active WHERE id = ?")->execute([$id]);
        flash('Customer status updated.');

    } elseif ($a === 'toggle_contactable') {
        $id = (int)($_POST['id'] ?? 0);
        $pdo->prepare("UPDATE customers SET contactable = 1 - contactable WHERE id = ?")->execute([$id]);
        flash('Contact preference updated.');

    } elseif ($a === 'link_fob') {
        $id     = (int)($_POST['id'] ?? 0);
        $keyfob = trim((string)($_POST['keyfob'] ?? ''));
        $cust   = customer_by_id($id);
        if (!$cust) {
            flash('Customer not found.');
        } elseif (!preg_match('/^\d{1,32}$/', $keyfob)) {
            flash('Keyfob must be the numeric id read from the wristband.');
        } else {
            $pdo->beginTransaction();
            $sel = $pdo->prepare("SELECT id, customer_id FROM wristband_accounts WHERE keyfob=? FOR UPDATE");
            $sel->execute([$keyfob]);
            $wristband = $sel->fetch();
            // One-band rule: a customer may hold only one active wristband.
            $has = $pdo->prepare("SELECT keyfob FROM wristband_accounts WHERE customer_id=? AND active=1 AND keyfob<>? LIMIT 1");
            $has->execute([$id, $keyfob]);
            $other = $has->fetch();
            if ($wristband && (int)$wristband['customer_id'] > 0 && (int)$wristband['customer_id'] !== $id) {
                $pdo->rollBack();
                flash("Keyfob $keyfob already belongs to another customer.");
            } elseif ($other) {
                $pdo->rollBack();
                flash("{$cust['name']} already has a wristband ({$other['keyfob']}). Remove it first.");
            } else {
                if ($wristband) {
                    $pdo->prepare("UPDATE wristband_accounts SET customer_id=?, holder_name=? WHERE id=?")
                        ->execute([$id, $cust['name'], (int)$wristband['id']]);
                } else {
                    $pdo->prepare("INSERT INTO wristband_accounts (keyfob, customer_id, holder_name, balance_cents) VALUES (?,?,?,0)")
                        ->execute([$keyfob, $id, $cust['name']]);
                }
                $pdo->commit();
                flash("Keyfob $keyfob linked to {$cust['name']}.");
            }
        }

    } elseif ($a === 'unlink_fob') {
        // The wristband and its balance survive; it just loses its owner.
        $keyfob = trim((string)($_POST['keyfob'] ?? ''));
        $upd = $pdo->prepare("UPDATE wristband_accounts SET customer_id=NULL, holder_name=NULL WHERE keyfob=?");
        $upd->execute([$keyfob]);
        flash($upd->rowCount() > 0
            ? "Keyfob $keyfob unlinked. Its balance is untouched."
            : "No wristband found for keyfob $keyfob.");

    } elseif ($a === 'update_photo') {
        // Photo-only change from the avatar popup — leaves name/email/phone/contactable alone.
        $id  = (int)($_POST['id'] ?? 0);
        $cur = customer_by_id($id);
        if (!$cur) {
            flash('Customer not found.');
        } elseif (!upload_present($_FILES['photo'] ?? null)) {
            flash('Choose an image to set as the photo.');
        } else {
            try {
                $new = save_uploaded_image($_FILES['photo'], 'customers', $cur['name']);
                $pdo->prepare("UPDATE customers SET photo_url=? WHERE id=?")->execute([$new, $id]);
                delete_uploaded_image($cur['photo_url']);   // drop the superseded file
                flash("Updated {$cur['name']}'s photo.");
            } catch (Throwable $e) {
                flash($e->getMessage());
            }
        }
    }

    // Forms on the customer profile page pass back_id so we return there.
    $backId = (int)($_POST['back_id'] ?? 0);
    header('Location: ' . ($backId > 0 ? "customer.php?id=$backId" : 'customers.php')); exit;
}

// ---------- List view ----------
$q = trim((string)($_GET['q'] ?? ''));
if ($q !== '') {
    $stmt = db()->prepare("
        SELECT * FROM customers
        WHERE name LIKE ? OR email LIKE ? OR phone LIKE ?
        ORDER BY active DESC, name
    ");
    $like = '%' . $q . '%';
    $stmt->execute([$like, $like, $like]);
    $customers = $stmt->fetchAll();
} else {
    $customers = db()->query("SELECT * FROM customers ORDER BY active DESC, name")->fetchAll();
}

// Wristbands per customer, in one pass.
$fobsByCustomer = [];
foreach (db()->query("SELECT keyfob, customer_id, balance_cents, points_balance, active FROM wristband_accounts WHERE customer_id IS NOT NULL ORDER BY keyfob")->fetchAll() as $c) {
    $fobsByCustomer[(int)$c['customer_id']][] = $c;
}
$unlinkedCount = (int)db()->query("SELECT COUNT(*) FROM wristband_accounts WHERE customer_id IS NULL")->fetchColumn();
// Reachable = opted in AND actually has an email or phone. (Broadcast sending is not built yet.)
$reachable = (int)db()->query("
    SELECT COUNT(*) FROM customers
    WHERE contactable = 1 AND active = 1 AND (email IS NOT NULL OR phone IS NOT NULL)
")->fetchColumn();

layout_head('Customers');

/** Photo thumbnail, or initials when there is no photo. */
function customer_avatar(array $c, int $size = 44): string {
    if (!empty($c['photo_url'])) {
        return '<div style="width:' . $size . 'px;height:' . $size . 'px;border-radius:50%;background:#f1f5f9 url(\'' . h($c['photo_url']) . '\') center/cover;border:1px solid var(--rule)"></div>';
    }
    return '<div style="width:' . $size . 'px;height:' . $size . 'px;border-radius:50%;background:var(--paper-3);display:grid;place-items:center;color:var(--mute-2);font-size:14px;font-weight:600">'
        . h(initials((string)$c['name'])) . '</div>';
}
?>

<div class="pagehead reveal">
  <div>
    <h1 class="pagehead__title">Customers <span class="pagehead__count"><?= count($customers) ?></span></h1>
    <p class="pagehead__sub">
      Profiles bound to stored-value keyfobs
      · <?= $reachable ?> opted in to event updates
      <?php if ($unlinkedCount): ?> · <a href="wristbands.php"><?= $unlinkedCount ?> wristband<?= $unlinkedCount === 1 ? '' : 's' ?> with no profile</a><?php endif; ?>
    </p>
  </div>
  <form method="get" class="inline-form">
    <input type="search" name="q" value="<?= h($q) ?>" placeholder="Search name, email, phone" style="min-width:220px">
    <button class="btn btn--ghost" type="submit">Search</button>
    <?php if ($q !== ''): ?><a class="btn btn--ghost" href="customers.php">Clear</a><?php endif; ?>
  </form>
</div>

<section class="section reveal reveal--1">
  <div class="section__head">
    <h2 class="section__title">Add a Customer</h2>
    <span class="section__no">Photo optional here — the POS app always captures one</span>
  </div>
  <div class="section__body">
    <form method="post" class="inline-form" enctype="multipart/form-data">
      <input type="hidden" name="csrf" value="<?= h(csrf_token()) ?>">
      <input type="hidden" name="action" value="add">
      <label style="display:flex;flex-direction:column;gap:4px;flex:1;min-width:160px">
        <span class="lbl" style="margin:0">Name</span>
        <input type="text" name="name" placeholder="Full name" required>
      </label>
      <label style="display:flex;flex-direction:column;gap:4px;flex:1;min-width:160px">
        <span class="lbl" style="margin:0">Email <span class="muted">(optional)</span></span>
        <input type="email" name="email" placeholder="name@example.com">
      </label>
      <label style="display:flex;flex-direction:column;gap:4px;min-width:140px">
        <span class="lbl" style="margin:0">Phone <span class="muted">(optional)</span></span>
        <input type="text" name="phone" placeholder="+1 264 …">
      </label>
      <label style="display:flex;flex-direction:column;gap:4px;min-width:160px">
        <span class="lbl" style="margin:0">Photo <span class="muted">(optional)</span></span>
        <input type="file" name="photo" accept="image/*">
      </label>
      <label style="display:flex;align-items:center;gap:8px;align-self:flex-end;min-width:150px;padding-bottom:8px">
        <!-- hidden 0 + checkbox 1: an unchecked box still posts "0" (last value wins) -->
        <input type="hidden" name="contactable" value="0">
        <input type="checkbox" name="contactable" value="1" checked>
        <span class="lbl" style="margin:0">OK to contact</span>
      </label>
      <button class="btn" type="submit" style="align-self:flex-end">+ Add Customer</button>
    </form>
  </div>
</section>

<section class="section reveal reveal--2" style="border-left:4px solid var(--primary)">
  <div class="section__head">
    <h2 class="section__title">Giving a customer a wristband</h2>
    <span class="section__no">Bands are issued by tapping — not by typing a keyfob here</span>
  </div>
  <div class="section__body" style="font-size:13.5px;color:var(--ink-3);line-height:1.7">
    <ol style="margin:0;padding-left:20px">
      <li>On the <strong>Android device</strong>, open <strong>Top Up</strong> and <strong>tap the blank wristband</strong> on the back of the device.</li>
      <li>Press <strong>Assign to Customer</strong> and pick the person from the list — or <strong>Enroll customer</strong> to create a brand-new profile with a photo.</li>
      <li>The band is now linked. Each customer may hold <strong>one wristband</strong> at a time.</li>
    </ol>
    <p style="margin:10px 0 0;color:var(--mute)">On this screen you can also link an <em>existing</em> customer to a spare band from their profile — click a customer below.</p>
  </div>
</section>

<section class="section reveal reveal--3" style="padding:0">
  <table class="t">
    <thead><tr>
      <th style="width:56px"></th>
      <th>Name</th>
      <th>Contact</th>
      <th>Wristband</th>
      <th class="right" style="width:110px">Balance</th>
      <th class="right" style="width:80px">Points</th>
      <th class="center">Contact OK</th>
      <th class="center">Active</th>
    </tr></thead>
    <tbody>
    <?php if (!$customers): ?>
      <tr><td colspan="8" class="muted" style="padding:24px">
        <?= $q !== '' ? 'No customers match that search.' : 'No customers yet. Enroll one from the POS app, or add one above.' ?>
      </td></tr>
    <?php else: foreach ($customers as $c):
        $cid  = (int)$c['id'];
        $fobs = $fobsByCustomer[$cid] ?? [];
        $bal  = 0; foreach ($fobs as $f) $bal += (int)$f['balance_cents'];
        $pts  = 0; foreach ($fobs as $f) $pts += (int)$f['points_balance'];
    ?>
      <tr data-href="customer.php?id=<?= $cid ?>" title="Open profile">
        <td><?= customer_avatar($c) ?></td>
        <td>
          <a href="customer.php?id=<?= $cid ?>" style="font-weight:600;font-size:14px;color:var(--ink)"><?= h($c['name']) ?></a>
        </td>
        <td class="muted" style="font-size:13px;line-height:1.5">
          <?php if ($c['email']): ?><?= h($c['email']) ?><br><?php endif; ?>
          <?php if ($c['phone']): ?><?= h($c['phone']) ?><?php endif; ?>
          <?php if (!$c['email'] && !$c['phone']): ?>—<?php endif; ?>
        </td>
        <td>
          <?php if ($fobs): foreach ($fobs as $f): ?>
            <div class="mono" style="font-size:12px"><?= h($f['keyfob']) ?></div>
          <?php endforeach; else: ?>
            <span class="muted" style="font-size:12px">no wristband</span>
          <?php endif; ?>
        </td>
        <td class="right price"><?= fmt_money($bal) ?></td>
        <td class="right price"><?= $pts ?> <span class="muted" style="font-size:11px">pts</span></td>
        <td class="center" title="<?= $c['contactable'] ? 'Opted in' : 'Opted out' ?>">
          <?= $c['contactable'] ? '<span style="color:var(--good);font-size:16px">&#9679;</span>' : '<span class="muted" style="font-size:16px">&#9675;</span>' ?>
        </td>
        <td class="center" title="<?= $c['active'] ? 'Active' : 'Inactive' ?>">
          <?= $c['active'] ? '<span style="color:var(--good);font-size:16px">&#9679;</span>' : '<span class="muted" style="font-size:16px">&#9675;</span>' ?>
        </td>
      </tr>
    <?php endforeach; endif; ?>
    </tbody>
  </table>
</section>

<?php layout_foot();

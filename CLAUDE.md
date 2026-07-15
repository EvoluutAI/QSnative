# GetQuick Native POS

A point-of-sale system in three parts, built around **stored-value RFID wristbands** (keyfobs):
customers preload money onto a wristband and spend it at the counter, and gather **loyalty
points** by doing activities (redeemable for rewards or spendable like money at checkout).

| Directory | What it is |
|---|---|
| `api/` | PHP REST API (no framework, no Composer). The only backend. |
| `admin/` | PHP server-rendered web admin (menu/wristbands/activities/rewards/staff/customers/settings). |
| `android_os/` | Kotlin + Jetpack Compose POS client. Talks to `api/`. |
| `db/` | Schema + seed SQL + additive migrations — hand-maintained (no migration tool). |

`admin/` and `api/` share one config file (`api/_config.php`) and one MySQL database.

## Running locally

Requires XAMPP (Apache + MariaDB). Both must be started from the XAMPP GUI manager —
they run as root, so `mysql.server start` from the shell fails with a permissions error.

```bash
# One-time DB setup (order matters — schema first, then migrations)
MYSQL=/Applications/XAMPP/xamppfiles/bin/mysql
SOCK=/Applications/XAMPP/xamppfiles/var/mysql/mysql.sock
$MYSQL -uroot --socket=$SOCK -e "CREATE DATABASE IF NOT EXISTS getquick_native CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
cd db && for f in schema.sql seed_users.sql seed_restaurant.sql wristband_accounts.sql \
                  customer_profiles.sql remove_card_payments.sql points.sql; do
  $MYSQL -uroot --socket=$SOCK getquick_native < "$f"
done
# Upgrading an existing DB created before the rename? Run this once (idempotent):
#   $MYSQL -uroot --socket=$SOCK getquick_native < db/rename_card_to_wristband.sql
```

- Admin panel: <http://localhost/evoluut/QSnative/admin/>
- API health check: <http://localhost/evoluut/QSnative/api/health> — returns `{"ok":true,"db":true,...}`, the fastest way to confirm Apache *and* MySQL are both alive.

### The repo is not at the docroot root

Everything in `android_os/README.md` and `DEFAULT_BASE_URL` assumes the API lives at
`/QSnative/api/`. In this checkout it is served from **`/evoluut/QSnative/api/`**
(the clone sits at `htdocs/evoluut/QSnative`). Any URL you copy from those docs needs
`/evoluut` inserted, or move the checkout to `htdocs/QSnative`.

### Test PINs

Cashier `1234` · Manager `5678` · Admin `9999`

The **admin panel rejects the cashier PIN** — `admin/login.php` filters to
`role IN ('manager','admin')`. The Android app accepts all three.

## Conventions

- **Money is integer cents** everywhere — DB columns (`*_cents`), API payloads, Kotlin.
  Never introduce a float. Format for display only, at the edge (`fmt_money()` in PHP).
- **Tax rates are basis points** (`rate_bp`): `1000` = 10%.
- **All timestamps are UTC.** Both bootstraps call `date_default_timezone_set('UTC')`.
- **Transaction IDs are client-generated UUIDs.** `api/sync/transactions.php` upserts by
  that UUID (`ON DUPLICATE KEY UPDATE id = id`), so replaying a sync is a no-op — this is
  what makes the Android offline queue safe to retry. `accounts/charge` is likewise
  idempotent by `transaction_id`. Preserve both.

## Wristbands, customers, points & the money model

- A **wristband** (`wristband_accounts`, keyed by the decimal `keyfob` id read from the tag) holds a
  signed `balance_cents`. **Positive = prepaid credit; negative = an outstanding tab.**
- **Tabs:** `accounts/charge` lets a wristband go negative down to `settings.tab_limit_cents`
  (default `20000` = $200); beyond that it returns `tab_limit_reached`. The negative amount
  is the customer's outstanding; a top-up pays it down. `outstanding_cents` (= `max(0,-balance)`)
  is returned by `by_keyfob`, `ledger`, `charge`, `void`.
- **`wristband_ledger`** is the append-only money history: `type ∈ (topup, charge, adjustment, refund)`,
  signed `amount_cents`, `balance_after_cents`, optional `transaction_id`.
- **Loyalty points** live alongside the money on the same wristband: `wristband_accounts.points_balance`
  (whole integers, never cents) + an append-only **`points_ledger`** (`type ∈ (earn, redeem, spend,
  adjustment)`, signed `points_delta`, `points_after`). Customers **earn** points by doing an
  **activity** (`activities` catalog, staff-awarded via `accounts/earn`) or **redeem** them for a
  **reward** (`rewards` catalog, `accounts/redeem`). Points are **not a payment tender** — customers
  **cannot pay for an item with points** at checkout. (The old `accounts/spend_points` "spend points
  like money" flow is disabled — the endpoint now returns `403 points_not_spendable`; the legacy
  `spend` ledger type and `settings.cents_per_point` remain only for historical rows.) Points and
  funds never mix balances.
- **Customers** (`customers`: name/email/phone/`photo_url`/`active`/`contactable`) are profiles.
  A wristband links to one via `wristband_accounts.customer_id`. **One band per customer** is enforced
  in app logic (`customers/assign` + admin `link_fob`, counting only `active=1` bands); the schema
  itself has no unique constraint, so a deactivated band doesn't block re-issue. Bands are bound by
  **tapping** on the app: unassigned band → **Assign to Customer** (pick existing, `customers/assign`)
  or **Enroll customer** (new, CameraX photo, `customers/enroll`). The admin (`admin/customer.php`
  profile) can link an existing customer to a *spare* band via a dropdown (no keyfob typing) and
  remove a band; `admin/customers.php` no longer types keyfobs.
- **`contactable`** is a marketing opt-in captured at enrollment. The broadcast/messaging feature
  that consumes it is **not built yet** — only consent capture exists.

## API

Bootstrap: `api/_bootstrap.php` — provides `db()`, `json_out()`, `json_err()`, `json_in()`,
`require_method()`, `require_auth()`, `audit()`, and `require`s the shared includes below.
Every endpoint `require`s `_bootstrap.php` first.

Shared `_`-prefixed includes (denied direct HTTP access by both `.htaccess` files — keep the
`_` prefix for anything non-routable):
- `_config.php` — DB creds.
- `_uploads.php` — `save_uploaded_image($file,$subdir,$slug)` / `delete_uploaded_image()` /
  `upload_present()`. Images land in `admin/uploads/<subdir>/` (items, customers).
- `_customers.php` — `customer_full()` / `customer_public()` / `customer_by_id()` / `bool_flag()`.
- `_settings.php` — `topup_denominations()` / `set_topup_denominations()` / `tab_limit_cents()` /
  `cents_per_point()` over the `settings` k/v table.

Auth is a bearer token (`auth_tokens` table, 30-day TTL, hex random), **per-server** — switching
the app to a different backend requires a fresh sign-in or catalog calls 401. `require_auth(['admin'])`
takes an optional role allowlist. Apache strips the `Authorization` header by default; `api/.htaccess`
re-injects it via `RewriteRule`, so **mod_rewrite must be on**. `api/.htaccess` also maps
extensionless paths: `/api/auth/login` → `api/auth/login.php`.

Endpoints:
- `health`, `auth/{login,logout}`, `catalog/` (its `settings` map carries `topup_denominations_cents`
  and `cents_per_point` to the app, plus the `activities` + `rewards` catalogs), `sync/transactions`,
  `receipts/email`, `reports/daily`.
- `accounts/{by_keyfob,ledger,topup,charge,void}` — `by_keyfob`/`ledger` embed the `customer`
  object + `outstanding_cents` + `points_balance`; `ledger` also returns `total_entries` and honours `?limit=`.
  `topup` accepts any positive amount (denominations are just the app's quick buttons).
  `void` (manager/admin) reverses a charge by `ledger_id`, crediting the band back.
- `accounts/{earn,redeem}` — loyalty points. `earn` awards an `activities` row's
  `points_value` (staff-initiated); `redeem` spends points on a `rewards` row (declines
  `insufficient_points`). Both write append-only `points_ledger` rows and are any-staff auth.
  `accounts/spend_points` is **disabled** (returns `403 points_not_spendable`) — points are not a
  payment tender.
- `customers/{enroll,update}` — multipart (photo). `customers/` (GET list, `id/name/phone/has_band`,
  for the app's "Assign to Customer" picker) and `customers/assign` (POST `{keyfob, customer_id}` —
  link an EXISTING customer to a band; mirrors `link_fob` + the **one-band rule**, declines
  `band_taken` / `customer_already_has_band`). `settings/update` (manager/admin) — edits
  `topup_denominations_cents`.

## Admin console (`admin/`)

Server-rendered PHP. Shares `_config.php` + the MySQL DB with `api/` and reuses its
`_customers.php`/`_settings.php`/`_uploads.php` helpers via `admin/_admin_bootstrap.php`, which also
provides `h()`, `fmt_money()`, `csrf_token()`/`require_csrf()`, `flash()`,
`require_admin(['manager','admin'])`, `layout_head()`/`layout_foot()`, and the nav. Every page calls
`require_admin()` (manager/admin only — cashiers can't reach the panel). One CSS + one JS bundle per page
(`admin/assets/admin.{css,js}`); page-specific styles/scripts are inlined.

**Edit safeguards (every mutating form on customers/wristbands/profile uses these — in `admin.js`).**
Bands are issued by *tapping*, never typed, so the admin never asks for a keyfob.
- **Dirty-highlight** — a `form.js-edit` amber-highlights any control whose value changed, tracked via
  `form.elements` so it also covers the detached row-edit forms (inputs in sibling cells linked by the
  `form=` attribute).
- **Confirm dialog** — a `form.js-confirm` with `data-confirm-msg="…"` intercepts submit and shows
  `adminConfirm()` (a styled Confirm/Cancel modal; `window.adminConfirm` returns a Promise). Non-`js-edit`
  confirm forms (toggle/link/remove) always prompt; `js-edit` ones prompt only when actually dirty.
  `form.submit()` bypasses the handler, so confirming never loops. (The older native `[data-confirm]` →
  `window.confirm()` still guards the catalog delete buttons.)
- **Clickable rows** — `<tr data-href="…">` navigates on click, ignoring inner links/buttons.

**Pages.** The standalone **Wristbands page was merged into Customers** (it was a near-duplicate roster).
Band-account admin now lives in the Customers area: `customers.php` — add-a-customer form + an **instructions
panel** (issue a band by tapping), a **click-through** customer list, an **"Unassigned wristbands"** section
(bands with no profile, `#unassigned`), and a per-band drill-down at `customers.php?band=<keyfob>`. `customer.php?id=`
— the profile: editable name/email/phone (highlight+confirm), active/contactable toggles, a **one-band** panel
(link/Remove a spare band), and an **inline band admin** below the grid for each linked band. The shared
per-band panel (`_band_detail.php`) renders the **balance/points adjust form** (audited `adjustment` → the
ledgers) + active toggle + the full **money + points ledger**; it's `include`d by both `customer.php` (assigned
bands, hidden `back_id`) and the `?band=` drill-down (unassigned bands, hidden `back_band`). All band mutations
POST to `customers.php` (`adjust_band`/`toggle_band`, plus the existing `update`/`toggle_*`/`link_fob`/`unlink_fob`)
and redirect back via `back_id`/`back_band`. `activities.php`/`rewards.php` — loyalty catalogs. `settings.php` —
business k/v incl. `cents_per_point` + `tab_limit_cents` + a top-up-denominations editor. Plus
`items.php`/`categories.php`/`modifiers.php` (menu) and `users.php` (staff).

## Android client

MVVM, one `ui/<feature>/` folder per screen with a matching `*Vm.kt`. **Keyboard/insets:** the app
is edge-to-edge (`enableEdgeToEdge`, manifest `adjustResize`); `MainActivity` insets the root by
`WindowInsets.navigationBars.union(WindowInsets.ime)` so the soft keyboard never covers content — so
any screen with input fields must be **scrollable** (`verticalScroll`/`LazyColumn`) and needs no
per-screen `imePadding`. Retrofit + Moshi in
`api/Api.kt`, Room in `db/Db.kt` (offline sale queue **+ local parked tickets**), DataStore
(token, server URL, currency, denominations) in `data/Session.kt`. Dependencies are hand-wired
in a ServiceLocator in `App.kt` — no DI framework. NFC reader-mode is in `nfc/Nfc.kt`
(`NfcReaderEffect`), armed on the top-up, checkout, and POS-park screens.

Key flows:
- **Top-up screen** (`ui/topup/`) — tap a wristband → shows money balance (or **Outstanding**, red)
  **and points balance** + activity (last 10, "See more"). A four-way **`BandMode`** toggle
  (labelled `Add Credit / Charge / Add Points / Redeem Points`; enum values `ADD_CREDIT / CHARGE /
  EARN / REDEEM`): Add Credit tops up, Charge debits, **Add Points** (EARN) awards a picked activity's
  points, **Redeem Points** (REDEEM) spends points on a reward (affordable ones only). Amount via
  denomination buttons **or** a custom-amount bar. Managers can **Void** a charge from the activity
  list. An unassigned band shows two options: **Assign to Customer** (searchable picker of existing
  customers from `customers/`, ones that already hold a band are disabled → `customers/assign`) or
  **Enroll customer** (create new → `enroll/{keyfob}` screen).
- **Checkout** (`ui/checkout/`) — Cash or **RFID wristband** only (a short balance runs a tab). The
  band is charged the **full sale total** (`accounts/charge`, `payment_type = 'rfid'`); a short balance
  runs a tab up to `settings.tab_limit_cents`. **Points are not a tender here** — there is no "pay with
  points" panel; customers redeem points for rewards on the Top-up screen instead.
- **Enrollment** (`ui/enroll/`) — CameraX face photo → `customers/enroll`.
- **Park a ticket** (`ui/pos/`) — band-driven: tap the customer's band; if unregistered, prompt
  to enroll first, then the ticket auto-parks. Tickets carry `keyfob` and are **local-only** — a
  Room `tickets`/`ticket_lines` pair with **no server table and no `/api` route**, so they don't
  sync across devices or show in the admin. `AppDb` is **version 4**, `fallbackToDestructiveMigration()`
  — a version bump wipes local parked tickets (v4 added the `activities`/`rewards` catalog entities).

After any tap action the **success screen** shows the new money/points balance and offers **Continue
to profile** (re-loads this band's view, refreshed) / **Another wristband** / **Done**.

The server URL is overridable at runtime (Settings cog on the login screen), which beats editing
`DEFAULT_BASE_URL` in `app/build.gradle.kts`. That constant is a stale LAN IP (`192.168.108.215`,
which is a **different machine** running its own instance); this Mac is `192.168.108.244`.
Cleartext HTTP is allow-listed per host in `res/xml/network_security_config.xml` (`.244` and `.215`
are in it) — adding a new backend host means editing that file.

**Building:** there is no `gradlew` wrapper; use a cached distribution, e.g.
`~/.gradle/wrapper/dists/gradle-8.5-bin/*/gradle-8.5/bin/gradle :app:assembleDebug`
(AGP 8.2.2, compileSdk 34, JDK 17). CameraX must stay **≥ 1.4.x** — 1.3.x ships a native lib that
isn't 16 KB page-aligned and trips a compat dialog on 16 KB-page devices/emulators.

Still stubbed: the modifier picker (catalog serves modifiers; the cart ignores them), receipt
printing, and the tablet master-detail layout. **All credit-card payment features were removed**
(see below) — the only tenders are cash and the stored-value band.

## Database changes

No migration tool. To change the schema, edit `db/schema.sql` (and `db/wristband_accounts.sql`)
**and** apply the change to your local DB by hand. Additive changes go in a re-runnable
migration file that mirrors the canonical schema:
- `db/customer_profiles.sql` — adds `customers.{photo_url,active,contactable}` +
  `wristband_accounts.customer_id` (FK) and backfills profiles from `holder_name`.
- `db/remove_card_payments.sql` — drops the Stripe/card columns and removes `'card'` from the
  `payment_type` enum (see below).
- `db/wristband_accounts.sql` — the stored-value wristband tables (`wristband_accounts` +
  `wristband_ledger`), renamed from the old `card_*` names.
- `db/rename_card_to_wristband.sql` — one-shot, idempotent upgrade for DBs created before the
  rename (guarded `RENAME TABLE` + `DROP`/`ADD INDEX`; MariaDB 10.4-safe).
- `db/points.sql` — loyalty: `wristband_accounts.points_balance`, the `activities`/`rewards`
  catalogs, the append-only `points_ledger`, and the `cents_per_point` setting.

Seed files are re-runnable (`ON DUPLICATE KEY UPDATE`); `schema.sql` is not necessarily.

### Credit-card payments were removed

`transactions.payment_type` is now `ENUM('cash','split','other','rfid')` — **no `'card'`**.
The `stripe_payment_intent` / `stripe_charge_id` / `card_brand` / `card_last4` columns (and
`refunds.stripe_refund_id`) are gone. There is no card-present payment anywhere in the app; the
reader permissions (`ACCESS_FINE_LOCATION` / `BLUETOOTH_CONNECT`) were dropped from the manifest.

## Gotchas

- `api/_config.php` is committed with dev credentials (`root`, empty password). Real
  credentials must never land in it.
- **`admin/uploads/*` must be world-writable** (`chmod 777`): Apache runs as `daemon` but the
  tree is owned by the checkout user, so image uploads fail with "not writable" until chmod'd.
  Customer face photos in `admin/uploads/customers/` are gitignored (PII); item images are tracked.
- The Android Settings keyboard **autocapitalises `api` → `API`** in the server URL. macOS's
  case-insensitive FS resolves it, and `ApiClient.imageBaseUrl()` strips the trailing `api/`
  case-insensitively — but a case-sensitive (Linux) prod server would 404. Type lowercase there.
- `_bootstrap.php` returns the exception message in the JSON error body (`detail`) and sets
  `Access-Control-Allow-Origin: *`. Both are dev-only conveniences.
- The legacy QuickServe app (`/bar/`, `/barapp/`, `/css/`, `/tools/`) is gitignored on
  purpose — it contains live secrets and is not part of this repo.

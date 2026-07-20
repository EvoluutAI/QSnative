# GetQuick Native POS

A point-of-sale system in three parts, built around **stored-value RFID tags** (tag UIDs):
customers preload money onto a tag and spend it at the counter, and gather **loyalty
points** by doing activities (redeemable for rewards; **not** a payment tender at checkout).

| Directory | What it is |
|---|---|
| `api/` | PHP REST API (no framework, no Composer). The only backend. |
| `admin/` | PHP server-rendered web admin (menu/tags/activities/rewards/staff/customers/settings). |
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
cd db && for f in schema.sql seed_users.sql seed_restaurant.sql tag_accounts.sql \
                  customer_profiles.sql remove_card_payments.sql points.sql; do
  $MYSQL -uroot --socket=$SOCK getquick_native < "$f"
done
# Upgrading an existing DB created before the rename? Run this once (idempotent):
#   $MYSQL -uroot --socket=$SOCK getquick_native < db/rename_wristband_to_tag.sql
# A card-era DB chains the upgrades: card -> wristband -> tag, so run
#   db/rename_card_to_wristband.sql first, then db/rename_wristband_to_tag.sql.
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

## Tags, customers, points & the money model

- A **tag** (`tag_accounts`, keyed by the decimal `tag_uid` id read from the tag) holds a
  signed `balance_cents`. **Positive = prepaid credit; negative = an open ticket (an unpaid tab).**
- **Open tickets / the cap:** `accounts/charge` lets a tag go negative down to
  `settings.tab_limit_cents` (default `20000` = $200; `0` disables open tickets); beyond that it returns
  `tab_limit_reached`. The negative amount is what the customer owes (their open ticket); a top-up pays it down.
  (Internal identifiers keep the older `tab_*` names — `tab_limit_cents`, `tab_limit_reached`, `tabOwedAfterCents`.)
  `outstanding_cents` (= `max(0,-balance)`) is returned by `by_tag`, `ledger`, `charge`, `void`.
  The cap is edited in the admin **Settings → "Open-ticket cap"** (a dollars field) and rides
  the `catalog` `settings` map down to the app, which **also enforces it client-side**: the checkout
  `overCap` guard blocks charging a tag already over the cap.
- **`tag_ledger`** is the append-only money history: `type ∈ (topup, charge, adjustment, refund)`,
  signed `amount_cents`, `balance_after_cents`, optional `transaction_id`.
- **Loyalty points** live alongside the money on the same tag: `tag_accounts.points_balance`
  (whole integers, never cents) + an append-only **`points_ledger`** (`type ∈ (earn, redeem, spend,
  adjustment)`, signed `points_delta`, `points_after`). Customers **earn** points by doing an
  **activity** (`activities` catalog, staff-awarded via `accounts/earn`) or **redeem** them for a
  **reward** (`rewards` catalog, `accounts/redeem`). Points are **not a payment tender** — customers
  **cannot pay for an item with points** at checkout. (The old `accounts/spend_points` "spend points
  like money" flow is disabled — the endpoint now returns `403 points_not_spendable`; the legacy
  `spend` ledger type and `settings.cents_per_point` remain only for historical rows.) Points and
  funds never mix balances.
- **Customers** (`customers`: name/email/phone/`photo_url`/`active`/`contactable`) are profiles.
  A tag links to one via `tag_accounts.customer_id`. **One tag per customer** is enforced
  in app logic (`customers/assign` + admin `link_tag`, counting only `active=1` tags); the schema
  itself has no unique constraint, so a deactivated tag doesn't block re-issue. Tags are bound by
  **tapping** on the app: unassigned tag → **Assign to Customer** (pick existing, `customers/assign`)
  or **Enroll customer** (new, CameraX photo, `customers/enroll`). The admin (`admin/customer.php`
  profile) can link an existing customer to a *spare* tag via a dropdown (no tag UID typing) and
  remove a tag; `admin/customers.php` no longer types tag UIDs.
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
- `health`, `auth/{login,logout}`, `catalog/` (its `settings` map carries `topup_denominations_cents`,
  `cents_per_point` **and `tab_limit_cents`** to the app, plus the `activities` + `rewards` catalogs),
  `sync/transactions`, `sync/version`, `receipts/email`, `reports/daily`.
- `sync/version` (GET, any auth) — a cheap **"what-changed" poll**: returns opaque md5 tokens
  `{versions:{catalog,customers,accounts,staff}}` built from per-domain `MAX(updated_at)`+`COUNT(*)`
  (append-only `tag_ledger`/`points_ledger` use `MAX(id)`). The app polls this and only re-pulls the
  full `/catalog` when the `catalog` token changes — see the Android `SyncManager` below.
- `accounts/{by_tag,ledger,topup,charge,void}` — `by_tag`/`ledger` embed the `customer`
  object + `outstanding_cents` + `points_balance`; `ledger` also returns `total_entries` and honours `?limit=`.
  `topup` accepts any positive amount (denominations are just the app's quick buttons).
  `void` (manager/admin) reverses a charge by `ledger_id`, crediting the tag back.
- `accounts/open_tickets` (GET, any auth) — every **open ticket** = a customer's unpaid, itemized tab:
  tags with `balance_cents < 0` → `{tag_uid, customer, holder_name, outstanding_cents, updated_at}`,
  newest-first, plus `count` + `total_outstanding_cents`. Mirrors the admin dashboard's outstanding
  query; backs the app's server-backed Open Tickets list + POS badge. Per-ticket line items come from
  `accounts/ledger` (its itemized charges). An open ticket is settled by topping the tag back to ≥ 0.
- `accounts/{earn,redeem}` — loyalty points. `earn` awards an `activities` row's
  `points_value` (staff-initiated); `redeem` spends points on a `rewards` row (declines
  `insufficient_points`). Both write append-only `points_ledger` rows and are any-staff auth.
  `accounts/spend_points` is **disabled** (returns `403 points_not_spendable`) — points are not a
  payment tender.
- `customers/{enroll,update}` — multipart (photo). `customers/` (GET list, `id/name/phone/has_tag`,
  for the app's "Assign to Customer" picker) and `customers/assign` (POST `{tag_uid, customer_id}` —
  link an EXISTING customer to a tag; mirrors `link_tag` + the **one-tag rule**, declines
  `tag_taken` / `customer_already_has_tag`). `settings/update` (manager/admin) — edits
  `topup_denominations_cents`.

## Admin console (`admin/`)

Server-rendered PHP. Shares `_config.php` + the MySQL DB with `api/` and reuses its
`_customers.php`/`_settings.php`/`_uploads.php` helpers via `admin/_admin_bootstrap.php`, which also
provides `h()`, `fmt_money()`, `csrf_token()`/`require_csrf()`, `flash()`,
`require_admin(['manager','admin'])`, `layout_head()`/`layout_foot()`, and the nav. Every page calls
`require_admin()` (manager/admin only — cashiers can't reach the panel). One CSS + one JS bundle per page
(`admin/assets/admin.{css,js}`); page-specific styles/scripts are inlined.

**Edit safeguards (every mutating form on customers/tags/profile uses these — in `admin.js`).**
Tags are issued by *tapping*, never typed, so the admin never asks for a tag UID.
- **Dirty-highlight** — a `form.js-edit` amber-highlights any control whose value changed, tracked via
  `form.elements` so it also covers the detached row-edit forms (inputs in sibling cells linked by the
  `form=` attribute).
- **Confirm dialog** — a `form.js-confirm` with `data-confirm-msg="…"` intercepts submit and shows
  `adminConfirm()` (a styled Confirm/Cancel modal; `window.adminConfirm` returns a Promise). Non-`js-edit`
  confirm forms (toggle/link/remove) always prompt; `js-edit` ones prompt only when actually dirty.
  `form.submit()` bypasses the handler, so confirming never loops. (The older native `[data-confirm]` →
  `window.confirm()` still guards the catalog delete buttons.)
- **Clickable rows** — `<tr data-href="…">` navigates on click, ignoring inner links/buttons.

**Pages.** The standalone **Tags page was merged into Customers** (it was a near-duplicate roster).
Tag-account admin now lives in the Customers area: `customers.php` — add-a-customer form + an **instructions
panel** (issue a tag by tapping), a **click-through** customer list, an **"Unassigned tags"** section
(tags with no profile, `#unassigned`), and a per-tag drill-down at `customers.php?tag=<tag_uid>`. `customer.php?id=`
— the profile: editable name/email/phone (highlight+confirm), active/contactable toggles, a **one-tag** panel
(link/Remove a spare tag), and an **inline "History"** section below the grid for each linked tag. The shared
per-tag panel (`_tag_detail.php`) is **read-only** — it renders the tag's active toggle + the full **money +
points ledger** (no balance/points editing; staff can't adjust a tag's stored value from the admin). It's
`include`d by both `customer.php` (assigned tags, hidden `back_id`) and the `?tag=` drill-down (unassigned
tags, hidden `back_tag`). The only tag mutation left is `toggle_tag` (POST to `customers.php`, redirects via
`back_id`/`back_tag`), alongside the existing `update`/`toggle_*`/`link_tag`/`unlink_tag`. `activities.php`/`rewards.php` — loyalty catalogs. `settings.php` — a generic business k/v list
(`cents_per_point`, receipt header/footer, …) plus two dedicated **dollars** editors (`$`-prefixed):
**"Open-ticket cap"** (stored as `tab_limit_cents`) and the top-up-denominations editor. Plus
`items.php`/`categories.php`/`modifiers.php` (menu) and `users.php` (staff).
`index.php` — the **Dashboard**: a "gross sales today" hero, an at-a-glance stat row (Active Items,
Categories, Sales Today, **Open Tickets**), a filterable **Transactions** window, an **"Open Tickets"**
section (every tag currently on an open ticket → customer, phone, tag UID, amount owed, last activity; rows
link to the profile), a **Redeemed Points** window (below Open Tickets), and Quick Actions. The
**Redeemed Points** window (a shared partial `admin/_redeemed_points.php`, also included under the rewards
list on `rewards.php`) lists recent reward redemptions from `points_ledger` (`type='redeem'`) →
when · customer · tag UID · reward · points · staff; rows link to the profile. Both the **Open Tickets**
and **Redeemed Points** windows (like Transactions) show **10 rows** with a **"See more"** toggle
(`?ot_all=1` / `?rp_all=1` — each independent so the three windows expand separately).
The **Transactions** window unifies paid + owed sales in one table
(`?tp=` day/week/month/year/all · `?st=` all/paid/owed, via GET so it's server-rendered): each row shows
the customer + a **Paid** or **Owed $X** badge, where *owed* = the sale's tag charge left the balance
negative (join `tag_ledger.balance_after_cents < 0` by `transaction_id`); owed rows link to the profile.
Shows **10 rows** by default with a **"See more"** toggle (`?all=1`) that reveals the full list, and an
**"Export CSV"** button (far right of the filters) that streams the filtered set as a CSV download
(`?export=csv`, handled inline before any HTML output; Date/Cashier/Customer/Tag UID/Method/Status/Total/Owed/Reference). A red **"Open ticket · … owed"** badge also shows on `customer.php` /
`_tag_detail.php` whenever a tag's `balance_cents < 0`, and `_tag_detail.php`'s money ledger now shows the
**itemized lines** per charge row (joins `transaction_items` like `ledger.php`), matching the app.

## Android client

MVVM, one `ui/<feature>/` folder per screen with a matching `*Vm.kt`. **Keyboard/insets:** the app
is edge-to-edge (`enableEdgeToEdge`, manifest `adjustResize`); `MainActivity` insets the root by
`WindowInsets.navigationBars.union(WindowInsets.ime)` so the soft keyboard never covers content — so
any screen with input fields must be **scrollable** (`verticalScroll`/`LazyColumn`) and needs no
per-screen `imePadding`. Retrofit + Moshi in
`api/Api.kt`, Room in `db/Db.kt` (offline sale queue only — the local parked-ticket store was removed),
DataStore (token, server URL, currency, denominations, `cents_per_point`, **`tab_limit_cents`**) in
`data/Session.kt`. Dependencies are hand-wired in a ServiceLocator in `App.kt` — no DI framework.
NFC reader-mode is in `nfc/Nfc.kt` (`NfcReaderEffect`), armed on the top-up and checkout screens.

**Background sync (`data/SyncManager.kt`).** An app-scoped loop, started/stopped by
`ProcessLifecycleOwner` in `App.kt`, polls `sync/version` every ~7 s while the app is foregrounded,
re-pulls `/catalog` into Room (and settings into DataStore) when the `catalog` token changes, and
flushes any queued offline sales each tick. So menu/prices/settings stay fresh across devices with no
manual refresh — the POS screen's first-load `refresh()` is now just an empty-cache safety net, and the
POS top bar surfaces **Refresh Catalog** directly (Sales History moved into the ⋮ overflow menu).

Key flows:
- **Top-up screen** (`ui/topup/`) — tap a tag → shows money balance (or **Open ticket**, red)
  **and points balance** + activity (last 10, "See more"). A three-way **`TagMode`** toggle
  (labelled `Add Credit / Add Points / Redeem Points`; enum values `ADD_CREDIT / EARN / REDEEM`):
  Add Credit tops up (also how an **open ticket is settled**), **Add Points** (EARN) awards a picked
  activity's points, **Redeem Points** (REDEEM) spends points on a reward (affordable ones only).
  There is **no ad-hoc "Charge" mode** — a tag is only ever debited by the itemized checkout, so an
  open ticket always has line-item detail (customers are never billed an arbitrary amount). Amount via
  denomination buttons **or** a custom-amount bar. Managers can **Void** a charge from the activity
  list. An unassigned tag shows two options: **Assign to Customer** (searchable picker of existing
  customers from `customers/`, ones that already hold a tag are disabled → `customers/assign`) or
  **Enroll customer** (create new → `enroll/{tag_uid}` screen).
- **Checkout** (`ui/checkout/`) — tap-to-pay on an **RFID tag**. Shows an **itemized cart** + total; tapping a
  tag shows that customer's **name + Tag UID + balance** in the tap panel (from the account lookup), then a
  **single "Charge Tag · $X"** button (`CheckoutVm.complete()` → `runSale()`) debits the tag for the
  **full sale total** (`accounts/charge`, `payment_type = 'rfid'`). A short balance runs the tag negative —
  that negative balance **is** the customer's open ticket — up to the open-ticket cap. Guards: a tag
  **over the cap** (`overCap`) is blocked from charging (red warning); a tag with **no customer** shows a
  **"Not Assigned"** prompt to Assign (customer picker → `customers/assign`) or Enroll before it can be
  charged. (Checkout itself is a single charge — the old checkout "Add to open ticket" button is gone; the
  separate **Park Ticket** flow lives on the POS cart, below.) The `pendingSaleId` (charge `transaction_id`)
  is reset when the scanned tag changes, so a lost-response retry can't replay onto a different tag. The body
  scrolls with the pay button pinned at the bottom. **Points are not a tender here** — customers redeem points
  for rewards on the Top-up screen.
- **Enrollment** (`ui/enroll/`) — CameraX face photo → `customers/enroll`.
- **Open Tickets screen** (`ui/tickets/`) — **server-backed**: `TicketsVm` loads
  `GET /accounts/open_tickets`, and each row taps through to that tag's itemized ledger (the Top-up
  screen, opened via `Routes.topup(tagUid)` preload) where staff settle with **Add Credit**. The POS
  receipt-icon **badge** counts open tickets from the same endpoint (via `SyncManager.openTicketCount`,
  refreshed on the accounts version-token change + on POS resume).
- **Park Ticket** (`ui/park/` — `ParkVm` + `ParkScreen`) — the POS cart sheet has a **"Park Ticket"**
  button next to **"Checkout"**. Park stashes the cart (without clearing it) and opens the park flow:
  **tap the customer's tag** → look up their profile + balance → if the tag has **no customer profile**
  block (assign/enroll first); if they're **at/over the open-ticket cap** (or this cart would push them
  past it — **all-or-nothing**) block, nothing charged; otherwise **charge the itemized cart to the tag**
  (`accounts/charge`, cap-enforced) so their **open ticket grows** and a success screen shows the customer
  **name + Tag UID**, the **itemized list**, the amount charged, and their **new open ticket total**.
  Because it's the same `accounts/charge` + itemized `SaleEntity` path, a park **is** just a server-side
  open ticket — it shows immediately in the Open Tickets list/badge + admin + Top-up ledger, and settles
  via **Add Credit**. On success `ParkVm` signals `PosVm` (`ParkResultBridge`) to clear the charged cart;
  a **cancelled** park leaves the cart intact. **Checkout is unchanged** (it also charges, running a tab
  when short). No server or DB changes — park reuses the existing endpoint and tables.
- **Local parked-cart system was removed earlier.** The old per-device "Park" flow (Room `tickets`/`ticket_lines`,
  `TicketDao`/`TicketRepo`, `PosVm` park methods, `TicketResumeBridge`, `CartBridge.ticketId`, the POS
  **Park** button/dialog) is **gone** — an open ticket is now purely the server-side tab (the new Park Ticket
  above is a fresh, server-backed flow, not the old local one). `AppDb` is **version 7**,
  `fallbackToDestructiveMigration()` — the v7 bump **drops** the `tickets`/`ticket_lines` tables and (as with
  any version bump) wipes local Room data: the offline sale queue and any leftover parked tickets. (v6 added
  `SaleEntity.tabOwedAfterCents`, the amount still owed after a short sale, shown as a red
  **"Open ticket · owes $X"** chip in Sales History; v5 renamed the tag column `keyfob` → `tagUid`.)

After any tap action the **success screen** shows the new money/points balance and offers **Continue
to profile** (re-loads this tag's view, refreshed) / **Another tag** / **Done**.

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
(see below) — the only tenders are cash and the stored-value tag.

## Database changes

No migration tool. To change the schema, edit `db/schema.sql` (and `db/tag_accounts.sql`)
**and** apply the change to your local DB by hand. Additive changes go in a re-runnable
migration file that mirrors the canonical schema:
- `db/customer_profiles.sql` — adds `customers.{photo_url,active,contactable}` +
  `tag_accounts.customer_id` (FK) and backfills profiles from `holder_name`.
- `db/remove_card_payments.sql` — drops the Stripe/card columns and removes `'card'` from the
  `payment_type` enum (see below).
- `db/tag_accounts.sql` — the stored-value tag tables (`tag_accounts` +
  `tag_ledger`), renamed from the old `card_*` names.
- `db/rename_card_to_wristband.sql` — one-shot, idempotent upgrade for DBs created before the
  card→wristband rename (guarded `RENAME TABLE` + `DROP`/`ADD INDEX`; MariaDB 10.4-safe).
- `db/rename_wristband_to_tag.sql` — one-shot, idempotent upgrade for DBs created before the
  wristband→tag rename (`wristband_accounts`/`wristband_ledger` → `tag_accounts`/`tag_ledger`,
  `keyfob` → `tag_uid`, and the renamed indexes/FKs; MariaDB 10.4-safe). A card-era DB chains the
  two: card → wristband → tag.
- `db/points.sql` — loyalty: `tag_accounts.points_balance`, the `activities`/`rewards`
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

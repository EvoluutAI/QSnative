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
                  customer_profiles.sql remove_card_payments.sql points.sql points_tender.sql; do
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
- **Semantic colours are contrast-tuned — don't lighten them.** `--good #047857` / `--warn #92400e` /
  `--bad #b91c1c` in `admin/assets/admin.css` and the matching `Good`/`Warn`/`Bad` in
  `ui/theme/Theme.kt` are the -700/-800 shades, picked so they pass WCAG AA (4.5:1) **both** as text on
  a light tint (the `.tag--good/warn/bad` badges) **and** as fills under white text. The old -600 shades
  measured ~3:1 and failed. Both surfaces are kept in sync deliberately.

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
  **reward** (`rewards` catalog, `accounts/redeem`). Points and funds never mix balances.
- **Coin payments** (staff-facing name for spending points at checkout) are **off by default** and
  gated by two settings — see "Coin payments" below. With the switch off, `accounts/spend_points`
  returns `403 points_not_spendable`, exactly as it did while the feature didn't exist.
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

## Coin payments (points as a tender)

Staff can charge a sale to a customer's points instead of their money. **Staff-facing copy always
says "coins"; every wire, DB and identifier name stays `points_*`.** Two switches, both seeded
**off** by `db/points_tender.sql` and edited in admin **Settings → "Coin payments"**:

| Setting | Meaning |
|---|---|
| `points_tender_enabled` | The real gate. Off ⇒ `accounts/spend_points` 403s. |
| `points_partial_enabled` | May one sale split across coins *and* the tag's money? Off = the coins must cover the whole sale. |
| `cents_per_point` | What one coin is worth (pre-existing key, promoted into this section). |

- Both flags **fail closed** — `points_tender_enabled()` / `points_partial_enabled()` in
  `api/_settings.php` treat a missing row as *false*, unlike `tab_limit_cents()`/`cents_per_point()`,
  which fall back to permissive defaults. A kill-switch must never fail open.
- The truthy set is `FLAG_TRUE = ['1','true','on','yes']` in `api/_settings.php` and **the identical
  set in `Session.kt`**. A mismatch between them shows staff a button the API then refuses.
- **The switch is enforced server-side on every call.** The app's cached copy of the flag only hides
  the button; a device holding a stale "on" still gets a 403.
- **Rate maths, integer cents only.** N coins are worth `N * cents_per_point`. Coins needed to cover
  a total are rounded **up** (`intdiv(total + rate - 1, rate)`) so they never leave a stray cent owed.
  `transactions.points_value_cents` **freezes** the value at sale time, so changing the rate later
  cannot re-price history.
- **`accounts/spend_points`** debits points and writes a `points_ledger` `spend` row; it writes **no**
  `transactions` row (the sale header arrives later via `sync/transactions` under the same client
  UUID, exactly like `accounts/charge`). **Idempotent by `transaction_id`** — a replay returns the
  original result with `already: true`. Declines follow the house convention: hard input errors are
  `json_err` 4xx, business declines are **HTTP 200 `{ok:false, error}`** — `tag_not_found`,
  `tag_inactive`, `insufficient_points`, `partial_not_allowed`, `points_exceed_total`.
- **A sale is two independent legs, coins first, then money**, both under one `transaction_id`. The
  client **skips the charge call entirely when the remainder is 0** — `charge.php` hard-400s on a
  zero amount. There is no "unspend" endpoint, so a failure between legs is recovered by retrying
  with the same id (both endpoints are idempotent).
- **`payment_type`**: `'points'` when coins covered the whole sale, `'split'` when coins + money.
  `total_cents` is **never** reduced by the coin portion — every revenue query sums it.
- **`accounts/void` reverses both legs of a sale**, and accepts `points_ledger_id` as an alternative
  to `ledger_id` (a coins-only sale has no `tag_ledger` row to point at). Coins come back as a
  `points_ledger` `adjustment` row — the enum has no `'refund'` member — and the credit is
  idempotent per leg, so voiding twice never pays twice.
- **Reporting splits by what actually paid, not by the label.** In `api/reports/daily.php` and
  `admin/export.php` the tag arm is `total_cents - points_value_cents` for `rfid`/`split` and the
  coin arm sums `points_value_cents`, so **cash + tag + coins = gross**. Bucketing a split sale's
  whole total into either arm silently breaks reconciliation.
- **"Redeemed Points"** (`admin/_redeemed_points.php`) stays `type='redeem'` only — reward
  redemptions, never coin payments.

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
  `ledger` **additionally returns the tag's loyalty history**: `points_entries[]`
  (`id/type/points_delta/points_after/label/staff/created_at`, where `label` is the reward or activity
  name) + `total_points_entries`. That slice is capped at 200 **independently of `?limit=`**, so one
  `ledger` call feeds the merged **Transactions** list on the Top-up screen (money + points, newest-first).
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
  `accounts/spend_points` (any-staff, idempotent by `transaction_id`) pays for a sale with coins —
  gated by `points_tender_enabled`, `403 points_not_spendable` while off. See "Coin payments" above.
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
— the profile: a circular **photo** beside the name (`customer_avatar()` lives in `_admin_bootstrap.php`,
shared with the roster; falls back to initials), editable name/email/phone (highlight+confirm),
active/contactable toggles, a **one-tag** panel (link/Remove a spare tag), a customer-scoped
**"Redeemed Points"** window, and a **Transactions** panel per linked tag. The shared per-tag panel
(`_tag_detail.php`) is **read-only** and renders **one merged "Transactions" table**: the money ledger and
the points ledger interleaved newest-first (money rows in `$`, points rows in `pts`, each carrying its own
running balance in the shared "Balance after" column). There is no separate **Money / Points / History**
split any more. It's `include`d by both `customer.php` (assigned tags, hidden `back_id`) and the `?tag=`
drill-down (unassigned tags, hidden `back_tag`). The tag's **active toggle renders only on the drill-down** —
`customer.php` sets `$hide_tag_toggle = true` because the profile's Status card already has an Active
toggle, so the tag one was a duplicate there. The only tag mutation left is `toggle_tag` (POST to
`customers.php`, redirects via `back_id`/`back_tag`), alongside the existing
`update`/`toggle_*`/`link_tag`/`unlink_tag`. `activities.php`/`rewards.php` — loyalty catalogs.
`settings.php` — a generic business k/v list (`cents_per_point`, receipt header/footer, …), two dedicated
**dollars** editors (`$`-prefixed) — **"Open-ticket cap"** (stored as `tab_limit_cents`) and the
top-up-denominations editor — plus the **"Export report"** section (below). Plus
`items.php`/`categories.php`/`modifiers.php` (menu) and `users.php` (staff).

`index.php` — the **Dashboard**: a "gross sales today" hero, an at-a-glance stat row (Active Items,
Categories, Sales Today, **Open Tickets** — the *all-time* total owed, a snapshot that deliberately ignores
the period filter so money owed is never hidden), a page-level **Period** bar (`?tp=`
day/week/month/year/all), one **Transactions** feed, then Quick Actions. The feed **merges sales and point
redemptions into a single time-ordered table** (When · Type · Customer · Tag UID · Detail · Amount): a sale
carries a **Paid** or **Owed** badge (*owed* = the sale's tag charge left the balance negative — join
`tag_ledger.balance_after_cents < 0` by `transaction_id`) and shows `$`; a redemption carries a
**Redeemed** badge and shows `−N pts`. `?act=all|sales|redeem` narrows by activity type; **10 rows** show by
default with a **"See more"** toggle (`?all=1`). Each source is queried capped at the display limit and
merged in PHP, so the merged top-N is the true newest set. Rows link to the profile. The separate
**Open Tickets** and **Redeemed Points** windows are **gone** — open tickets surface as the **Owed** rows
plus the top-row stat. `_redeemed_points.php` (the shared Redeemed Points partial) still backs
`rewards.php` and the customer profile; it takes optional `$rp_customer_id` (scope to one customer, which
also drops the redundant Customer column) and `$rp_since` (period lower bound), and its table sits in an
`overflow-x` wrapper with a 10-row + "See more" (`?rp_all=1`) toggle. A red **"Open ticket · … owed"** badge
also shows on `customer.php` / `_tag_detail.php` whenever a tag's `balance_cents < 0`, and the merged ledger
shows the **itemized lines** per charge row (joins `transaction_items` like `ledger.php`), matching the app.

**Export report** (`admin/export.php`) — a shared, admin-gated **CSV download endpoint** (no HTML; it sends
its download headers before any output). Params: `?type=transactions|summary`, `?tp=`
day/week/month/year/all (same window logic as the dashboard), `?st=` all/paid/owed (transactions only).
**transactions** = one row per sale (Date/Cashier/Customer/Tag UID/Method/Status/Total/Owed/Reference);
**summary** = period totals (transactions, gross, cash, tag, tax, tips, discounts) plus **by-cashier** and
**by-item** breakdowns. Reached from **Settings → "Export report"** (period + status selects, one button per
type). The dashboard's old inline `?export=csv` button was removed when this moved to Settings.

## Android client

MVVM, one `ui/<feature>/` folder per screen with a matching `*Vm.kt`. **Keyboard/insets:** the app
is edge-to-edge (`enableEdgeToEdge`, manifest `adjustResize`); `MainActivity` insets the root by
`WindowInsets.navigationBars.union(WindowInsets.ime)` so the soft keyboard never covers content — so
any screen with input fields must be **scrollable** (`verticalScroll`/`LazyColumn`) and needs no
per-screen `imePadding`. Retrofit + Moshi in
`api/Api.kt`, Room in `db/Db.kt` (offline sale queue only — the local parked-ticket store was removed),
DataStore (token, server URL, currency, denominations, `cents_per_point`, **`tab_limit_cents`**,
`points_tender_enabled`, `points_partial_enabled`) in
`data/Session.kt`. Dependencies are hand-wired in a ServiceLocator in `App.kt` — no DI framework.
NFC reader-mode is in `nfc/Nfc.kt` (`NfcReaderEffect`), armed on the top-up and checkout screens.

**Background sync (`data/SyncManager.kt`).** An app-scoped loop, started/stopped by
`ProcessLifecycleOwner` in `App.kt`, polls `sync/version` every ~7 s while the app is foregrounded,
re-pulls `/catalog` into Room (and settings into DataStore) when the `catalog` token changes, and
flushes any queued offline sales each tick. So menu/prices/settings stay fresh across devices with no
manual refresh — the POS screen's first-load `refresh()` is now just an empty-cache safety net, and the
POS top bar surfaces **Refresh Catalog** directly (Sales History moved into the ⋮ overflow menu).

**Offline detection + banner.** `SyncManager` also derives `offline: StateFlow<Boolean>` by `combine`-ing
two private inputs (never write the result from two places — that races): `transportUp`, fed by a
`ConnectivityManager.registerDefaultNetworkCallback` (seeded from `activeNetwork` in `start()`,
unregistered in `stop()`), and `serverReachable`, set from each `sync/version` poll. Transport-absence
**hard-overrides** the poll, so a stale in-flight 200 can't paint "online". The poll verdict is a *total*
rule: success → reachable; a transport `IOException` (**excluding** Moshi's `JsonEncodingException`, which
extends it) → unreachable after **2 consecutive** failures; **anything the server actually answered**
(`HttpException` 401/500, unparseable body) → still reachable. So an expired token or a broken backend is
**not** "offline" — offline means *transport unreachable*, full stop. `serverReachable` resets to unknown on
logout and on a base-URL change (it collects `session.baseUrlFlow`), and `pokeNow()` wakes the existing loop
through a conflated `Channel` (it never spawns a second tick). The default is optimistic, so there's no
cold-start / login-screen flash. `ui/common/ConnectionBanner.kt` renders a collapsing amber strip in
`MainActivity` **above `AppNav()`**, so it appears on every screen; tapping it pokes a re-check. While
offline the **server-only actions are disabled** — Charge (checkout), Add Credit / Add Points / Redeem
(top-up), and assign-customer — each with a plain inline reason. `ApiClient`'s **connect timeout is 5 s**
(not 15) so an outage surfaces quickly. Staff-facing copy is deliberately plain — no "server" / "sync" /
"backend" wording — and tag-read failures no longer leak the raw `Failed to connect to <ip>:<port>` string:
a connection failure shows **nothing** (the banner already says it), any other cause shows
"Couldn't read the tag. Please try again."

Key flows:
- **Top-up screen** (`ui/topup/`) — tap a tag → shows money balance (or **Open ticket**, red)
  **and points balance**, then one **collapsible "Transactions"** list that **merges** the money ledger
  (`ledger`'s `entries`) and the points history (`points_entries`) into a single time-ordered stream,
  newest-first (`TxItem.Money`/`TxItem.Points`, a UI-only sealed type in `TopUpScreen.kt`). Expanded by
  default; the header is tap-to-toggle at ≥48 dp and resets when a different tag is tapped. The preview
  shows the **10 most-recent** merged rows — exact, because the initial `ledger` call returns the top-10
  money and top-200 points, so the union's newest 10 are the true newest 10 — and **"See more"**
  (`seeMoreActivity`, limit 1000) re-fetches and re-merges the full history; points stay server-capped at
  200. A three-way **`TagMode`** toggle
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
  **over the cap** is blocked from charging (red warning) — the guard is **`overCapBlocks`**, not `overCap`,
  because coins never touch the money balance, so a sale the coins cover in full is still allowed; a tag with
  **no customer** shows a **"Not Assigned"** prompt to Assign (customer picker → `customers/assign`) or Enroll
  before it can be charged. (Checkout itself is a single charge — the old checkout "Add to open ticket" button
  is gone; the separate **Park Ticket** flow lives on the POS cart, below.) The `pendingSaleId` (charge
  `transaction_id`) is reset when the scanned tag changes, so a lost-response retry can't replay onto a
  different tag. The body scrolls with the pay button pinned at the bottom.
  When **coin payments** are on and the tapped tag holds coins, a **"Pay with coins"** panel appears: with
  splitting off it is one all-or-nothing action (offered only when the coins cover the whole sale); with
  splitting on staff type a coin count, capped at `maxCoins`, and the panel shows the live split. `runSale()`
  then spends the coins **first** and charges only the remainder under the **same `saleId`**, skipping
  `charge` entirely at a zero remainder. `CheckoutVm.committedCoins` (reset on every tag change) holds what
  was actually taken, so a retry after a failed money leg re-offers the same count instead of billing the
  full total on top of coins already spent.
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
  **Coins on a park:** when the tag holds coins the tap **stops on a coin-split step** (`choosingCoins`)
  instead of charging straight away, and only the **remainder** is parked. Two ordering rules matter here:
  the **cap is checked before any coins are spent** (a park refused afterwards would strand them), and it is
  tested against the **remainder**, not the pre-coins total. If the coins go through but the remainder then
  trips the cap, the error says so plainly rather than claiming nothing was charged.
- **Local parked-cart system was removed earlier.** The old per-device "Park" flow (Room `tickets`/`ticket_lines`,
  `TicketDao`/`TicketRepo`, `PosVm` park methods, `TicketResumeBridge`, `CartBridge.ticketId`, the POS
  **Park** button/dialog) is **gone** — an open ticket is now purely the server-side tab (the new Park Ticket
  above is a fresh, server-backed flow, not the old local one). `AppDb` is **version 8** — v8 added
  `SaleEntity.pointsSpent`/`pointsValueCents` via a **real `MIGRATION_7_8`** (registered in `App.kt`), not the
  destructive fallback: the unsynced sale queue lives only on the device, so a bare version bump would lose
  sales outright. **Every future schema change needs its own migration for the same reason.** (The v7 bump
  **dropped** the `tickets`/`ticket_lines` tables and, having no migration, wiped local Room data. v6 added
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
- `db/points_tender.sql` — coin payments: the `points_tender_enabled` /
  `points_partial_enabled` switches (both seeded **off**), `'points'` on the
  `transactions.payment_type` enum, `transactions.points_spent`/`points_value_cents`, and
  `ix_ledger_tx` on `tag_ledger.transaction_id`.

Seed files are re-runnable (`ON DUPLICATE KEY UPDATE`); `schema.sql` is not necessarily.
**Seed a switch with `ON DUPLICATE KEY UPDATE k = k`, never `v = VALUES(v)`** — the latter
re-flips an operator's setting every time the migration is re-run.

### Credit-card payments were removed

`transactions.payment_type` is now `ENUM('cash','split','other','rfid','points')` — **no `'card'`**
(`'points'`/`'split'` are coin payments, added later; see "Coin payments").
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
- **Never commit a database dump.** `backup_*.sql` / `*.sql.gz` are gitignored: a `mysqldump` of
  `getquick_native` is a full plaintext snapshot — customer names/emails/phones, `users.pin_hash`,
  and live `auth_tokens` (30-day TTL). Keep backups outside the repo; once in git history they're
  effectively permanent.

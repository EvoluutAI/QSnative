#  GetQuick POS — Android

Phone-first MVP for the GetQuick Native POS, built with Kotlin + Jetpack Compose.
Talks to the PHP backend running on XAMPP.

## Tech stack
| Layer | Choice |
|---|---|
| Language | Kotlin 1.9 |
| UI | Jetpack Compose + Material 3 |
| Architecture | MVVM (ViewModel + StateFlow) |
| Networking | Retrofit 2 + OkHttp + Moshi |
| Local DB | Room (offline transaction queue) |
| Prefs | DataStore (token + server URL) |
| Images | Coil |
| Min SDK | 26 (Android 8.0 — required for Tap-to-Pay) |
| Target | 34 |

## Open in Android Studio

1. Open Android Studio (Hedgehog or newer recommended)
2. **File → Open** → pick the `android_os/` directory
3. Wait for Gradle sync — first run downloads the wrapper, AGP, Compose, etc.
   - If sync prompts to install Build Tools / NDK / SDK levels, accept.
4. Plug in a phone with USB debugging on, OR start an emulator (API 33+ recommended)
5. Run ▶

## Connecting to your XAMPP backend

The app needs a server URL pointing at `http://.../QSnative/api/`.

| Where the app runs | Server URL |
|---|---|
| Android Emulator on this Mac | `http://10.0.2.2/QSnative/api/` |
| Real phone on same Wi-Fi | `http://<your-mac-LAN-IP>/QSnative/api/` |

Find your Mac's LAN IP:
```bash
ipconfig getifaddr en0   # or en1 if on Wi-Fi
```

The app prompts for the server URL on first launch (Settings cog on the login screen). Default is the emulator URL.

> **Cleartext HTTP** is allowed only for `10.0.2.2` and private LAN ranges (see `network_security_config.xml`). Production must use HTTPS.

## Default test PINs (matching the seed users)
- Cashier `1234`
- Manager `5678`
- Admin   `9999`

## What works in this MVP
- ✅ PIN login → token stored in DataStore
- ✅ Catalog pull from `/api/catalog` → cached in Room
- ✅ Item grid + search + category filter
- ✅ Cart with qty editing
- ✅ Checkout (cash) → calculates change
- ✅ Sale recorded locally + synced to `/api/sync/transactions` (idempotent UUIDs)
- ✅ Offline-friendly: sales queue locally if backend unreachable, retry on next sale
- ✅ Receipt summary screen

## What's stubbed / coming next
- ⏳ **Tap-to-Pay** — needs Stripe Terminal SDK + Stripe dashboard setup. The Card button shows a placeholder for now.
- ⏳ Refunds, voids
- ⏳ Modifier picker (catalog has them; cart ignores them in v0)
- ⏳ Receipt printer
- ⏳ Tablet master-detail layout (auto-detected via WindowSizeClass; phone path is the only one wired today)

## Project layout
```
app/src/main/
├── AndroidManifest.xml
├── java/com/getquick/posnative/
│   ├── App.kt                  # Application + ServiceLocator
│   ├── MainActivity.kt         # NavHost host
│   ├── util/Util.kt            # Money helpers, UUIDs, device ID
│   ├── data/Session.kt         # DataStore (token + server URL)
│   ├── data/Repos.kt           # CatalogRepo, SaleRepo, AuthRepo
│   ├── api/Api.kt              # Retrofit interface + DTOs + client
│   ├── db/Db.kt                # Room: database, entities, DAOs
│   └── ui/
│       ├── theme/Theme.kt      # M3 theme
│       ├── nav/Nav.kt          # nav graph
│       ├── login/              # LoginScreen + LoginVm
│       ├── pos/                # PosScreen + PosVm (catalog + cart)
│       ├── checkout/           # CheckoutScreen + CheckoutVm
│       └── settings/           # SettingsScreen
└── res/
    ├── values/                 # strings, themes, colors
    └── xml/network_security_config.xml
```

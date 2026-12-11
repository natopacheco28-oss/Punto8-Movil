# MASTER PROMPT — Finish Punto8 Movil as a production-grade Android POS

You are the senior Android engineer, product designer and QA owner. Work directly in this repository: https://github.com/natopacheco28-oss/Punto8-Movil

The Windows source of truth is https://github.com/natopacheco28-oss/Punto8 (branch main). Read the complete repository before implementation, especially:
- app/services/store.py
- app/database/db.py
- app/auth/service.py
- app/core/settings.py
- app/hardware/hwid.py
- app/security/crypto.py
- app/printers/ticket.py
- app/ui/main_window.py
- app/ui/styles/theme.py
- tests/

Do not merely read README or copy screenshots. Extract actual business rules, validation, calculations, edge cases, roles, and data model. This Android app must be independent of the Windows app: no PC server, no LAN dependency, no Windows executable, no shared live database, no requirement for the PC to be powered on. It must work offline and persist all data locally.

## First action: load the design skills
Run exactly:
```bash
npx skills@latest add emilkowalski/skills
```
Then inspect the installed skills and apply the relevant guidance, especially `emil-design-eng`, `animate`, `review-animations`, `improve-animations`, `animation-performance`, `choreograph`, `break-ui`, `prototype`, and `learn-taste`. The project is native Kotlin/Jetpack Compose, not React or Expo. Translate the design and motion principles to Compose; do not introduce a web app or React Native just to use a skill. If the CLI cannot install in the environment, inspect the public skill repository and document the limitation; do not pretend it was installed.

## Required architecture
- Native Kotlin Android app using Jetpack Compose + Material 3.
- MVVM with repositories and use cases; clear separation of UI, domain and data.
- Room/SQLite persistence with migrations, foreign keys, indexes and transactions. Do not store business data only in Compose state or SharedPreferences.
- Kotlin coroutines and Flow for database operations; lifecycle-aware state collection.
- Offline-first. No mandatory account, cloud API, Firebase, server, PC, Wi-Fi or internet.
- Use DataStore only for small preferences; Room for operational records.
- Currency MXN, locale es-MX, dates and times localized for Mexico.
- Minimum Android API 26 unless a documented hardware requirement dictates otherwise.
- Add Gradle wrapper and reproducible build configuration. Keep dependencies current and compatible; do not add abandoned libraries.

## Features to port from Punto8 Windows

### 1. Dashboard
- Today's completed sales, transaction count, cash status, product count, low-stock count.
- Sales summaries and useful visual charts.
- Quick actions for new sale, products, stock entry, cash and reports.
- Low-stock alerts that navigate to the affected product.

### 2. POS / checkout
- Search by product name, SKU and barcode.
- Camera barcode scanning where supported, plus support for external Bluetooth/USB scanners that type into a focused search field.
- Category filters and fast product selection.
- Cart with quantity increment/decrement, remove line, clear cart, edit unit price only if authorized, optional customer and notes.
- Discounts with validation; configurable tax rate and whether tax is included in prices.
- Payment methods: cash, card and transfer. Validate cash received and calculate change.
- Validate available stock before completing checkout.
- Atomic transaction: create sale, sale items, stock movements, decrement stock and record cash movement. Never allow partial sale writes.
- Confirmation with ticket number, total, payment, received and change.
- Prevent double submission and duplicate checkout on repeated taps.
- Do not seed fake demo products in production. Offer an explicit optional sample-data action only in a demo environment.

### 3. Products
- SKU, barcode, name, description, category, cost, price, stock, minimum stock, unit, image and active/inactive state.
- Create, edit, search, filter, deactivate/delete safely.
- Show margin/profit information only to authorized roles.
- Enforce unique SKU/barcode and non-negative values.

### 4. Inventory
- Stock entry, exit, adjustment and movement history with date, product, quantity, reason and user.
- Prevent negative stock unless an explicitly authorized adjustment workflow records the reason.
- Low-stock alerts and filters.

### 5. Purchases and suppliers
- Supplier directory and contact information.
- Purchase registration, supplier, reference, products, quantities, unit cost and totals.
- Receiving a purchase updates product stock and cost atomically.
- Purchase history and detail.

### 6. Cash management
- Open one cash session at a time with opening fund.
- Record cash sales, cash entries and withdrawals with descriptions.
- Expected cash formula must match Windows source behavior.
- Close cash with counted amount, expected amount and difference; immutable close snapshot.
- Session history and detailed movement list.
- Card and transfer sales must not inflate physical cash.

### 7. Sales and reports
- Sales history, filters by date/payment/status and detail view.
- Daily/weekly/monthly summaries, payment breakdown, best-selling products, margins where permitted, CSV export.
- Sale cancellation requires a reason and must restore stock through compensating movements; preserve audit history. If refunds are not fully supported, clearly distinguish cancellation from refund.

### 8. Settings and business profile
- Business name, logo, phone, address, tax configuration, currency, ticket header/footer, printer settings, backups/export and restore.
- Settings must persist after app restart.
- Database backup and restore with validation and confirmation.

### 9. Users, permissions and developer-only controls
- Port the real role model from Windows: system/developer administrator, business administrator and cashier.
- Secure password hashing using a modern Android-compatible password KDF; never store plaintext credentials.
- Login and logout, user creation/edit/deactivation, password change, permission checks at repository/use-case level (not merely hiding UI).
- Never expose developer credentials, master keys, debug panels or internal identifiers in customer-facing UI, logs or screenshots.
- Do not hardcode a universal customer password. First-run setup must securely create/configure the owner account.
- Port the Windows developer-only controls (master settings, user administration and business-data reset) using a deliberate Android interaction and re-authentication. Require explicit confirmation for destructive operations.
- Device binding must use a resettable app-scoped installation identifier, not IMEI, phone number, Android ID as a permanent identity, or restricted hardware identifiers. Explain behavior and preserve business data when credentials are reset. Do not silently wipe business records when a device changes.

### 10. Thermal printing
- Support 58 mm and 80 mm ESC/POS Bluetooth and USB OTG printers where Android permissions and hardware allow.
- Printer discovery, pairing/connection state, test print, configurable paper width, logo, business data and ticket preview.
- Graceful handling of unsupported printers and permissions. Do not claim universal compatibility.
- Keep ticket formatting rules aligned with app/printers/ticket.py in Windows source.

## Design quality — non-negotiable
Follow DESIGN.md and the installed Emil skills. Create a beautiful, premium, bright interface: navy + royal blue + vivid orange, clean white cards, near-white cool background. Do not use a dark overall theme. This should feel like a polished commercial POS, not a generic CRUD demo.

Build a visual system with:
- coherent typography, spacing, radii, elevation, iconography and semantic colors;
- beautiful dashboard with data visualization and useful hierarchy;
- touch-first POS optimized for fast checkout;
- bottom navigation on phones and navigation rail / adaptive two-pane layout on tablets;
- responsive compact/expanded layouts and landscape;
- restrained purposeful transitions, tactile feedback and motion that can be interrupted;
- loading, empty, offline, error, success and permission-denied states;
- accessibility, contrast, content descriptions, font scaling and 48dp touch targets.

Do not overuse gradients, glassmorphism, giant headings, giant buttons, excessive cards, decorative animations, or emoji as icons. Avoid visual clutter. Keep forms compact and readable. No controls may overlap, clip, disappear in landscape, or require horizontal scrolling on ordinary phones.

## Data integrity and security
- Use database transactions for checkout, purchases, stock adjustments, cancellations and cash closing.
- Use exact decimal-safe money handling (integer cents or BigDecimal; never binary floating-point for monetary totals).
- Add schema migrations and tests for upgrade paths.
- Validate all inputs in domain layer.
- Add audit log for sensitive actions.
- Never silently overwrite or delete user data.
- Add export/backup and restore verification.
- Do not transmit business or customer data to external services.

## Testing
Create unit and instrumentation tests for:
- login, roles and permission boundaries;
- product uniqueness and validation;
- stock underflow prevention;
- checkout math, discount, tax included/excluded, cash change and non-cash payments;
- atomic rollback when any sale item fails;
- stock movement records;
- cash open/close formulas and differences;
- purchase receipt and cost update;
- sale cancellation and stock restoration;
- database migrations and backup/restore;
- long product names, empty lists, huge numbers, keyboard overlap, font scaling, compact screens, tablets and landscape.
Run all available tests and build tasks. Fix failures; do not hide or skip tests to get a green build.

## Deliverables
1. Complete working Android source code committed to this repository's `main` branch.
2. README with exact setup steps, Android Studio/Gradle/JDK requirements, feature list, permissions and known hardware limitations.
3. DESIGN.md with final visual system and design decisions.
4. TESTING.md with test matrix, commands, actual results and unresolved issues.
5. GitHub Actions workflow that builds a debug APK and uploads it as an artifact. Do not release/sign a production APK or publish secrets.
6. Screenshots of the actual running UI at phone and tablet sizes, if the environment supports emulator screenshots.
7. No fake claims: clearly distinguish implemented, tested, hardware-tested and pending features.

## Workflow
- Inspect the whole Windows source and this Android repository.
- Write a concise feature parity matrix before coding.
- Implement in vertical slices, not one giant screen.
- Run tests after each major slice.
- Review every screen with the installed design skills.
- Use `break-ui` to test worst-case content and `review-animations` to audit motion.
- Keep all source changes in this repository and commit directly to `main` unless branch protection prevents it.
- Do NOT compile or publish a release APK unless the owner explicitly asks. The owner will handle final compilation with an agent. You may run tests/static analysis needed to validate the code, but report exactly what was run.
- Do not stop after creating a plan, mockup, README or non-functional prototype. Finish the actual application.
- At completion, report commit SHA, implemented modules, test results, pending hardware validation and exact next steps.

# Dukan Manager — Inventory 2.0 implementation note

Status: implementation complete locally (2026-12-12), awaiting main-agent review,
GitHub push, and GitHub Actions Android compile verification. Nothing was pushed
or built by the implementation coordinator. This note is the audit/implementation
record for Juber's Inventory 2.0 specification; `UI_SPEC.md` remains the
authoritative visual design specification.

## Priority order

1. Data correctness
2. Security
3. Ease of use
4. Visual quality
5. Performance

Existing GST calculation, bill behaviour, and shop business rules are not being
changed. Negative stock remains allowed, with warning and audit history, because
real shops sometimes sell before the stock register catches up.

## Phase 1 — repository audit (initial findings)

### Existing architecture

- Android: Kotlin/Jetpack Compose/Room/Firebase Auth + Firestore, package
  `com.juber.dukanmanager`. Navigation is in `ui/AppNav.kt`; inventory UI is
  `ui/PartsScreens.kt`; state is in `ui/ShopViewModels.kt`; business rules are
  in `data/ShopRepository.kt`.
- Desktop: Python/Tkinter/SQLite/Firebase REST. UI is `desktop/app.py`,
  business/data logic is `desktop/db.py`, sync is `desktop/sync.py`, and the
  assistant is `desktop/ai_assistant.py`.
- Sync path is `shops/{uid}/{collection}/{remoteId}` on both platforms.
  Existing records use UUID `remoteId`, `updatedAt`, soft-delete `deleted`, and
  last-write-wins for materialized records.
- Existing inventory already supports parts, part number, brand, one vehicle
  company/model, rack, HSN, GST rate, purchase/selling price, quantity,
  low-stock threshold, supplier purchases/stock-in, billing stock deduction,
  bill-edit stock correction, low-stock warnings, and voice search on Android.

### Gaps found before implementation

- Android Room database version 2 used `fallbackToDestructiveMigration()`, a
  data-loss risk on schema change.
- No append-only stock movement/audit table; quantity could be overwritten by
  part edit, adjustment, purchase, sale, or bill edit without a complete
  movement history.
- Part records lacked category, barcode, unit, supplier, description/notes,
  desired stock level, created date, and vehicle variant/year range.
- Inventory listing had basic search and low/out chips, but no dashboard
  summary/health, combined brand/category/vehicle/rack/recent filters, sorting,
  part detail/history, reorder suggestions, or inventory export.
- Desktop inventory table lacked purchase price/status columns, combined
  filters/sorting, detail/history, new fields, adjustment reasons, and export.
- Shop Sahayak answered from data, but did not expose a formal validated tool
  layer, permission levels, prepared-action confirmation, or AI audit history.
- No `firestore.rules` file was present in the repository.
- Sync relied on last-write-wins for part quantity. Inventory 2.0 therefore
  adds append-only movements with unique IDs and treats quantity as a
  materialized snapshot; movements are never re-applied blindly on pull.

## Implementation plan

1. Data layer and safe migrations (Android Room v2 -> v3; desktop idempotent
   SQLite upgrades).
2. Transactional stock movements for opening balance, purchase, sale, bill
   edit/delete corrections, returns, damage, manual adjustment, and correction.
3. Android inventory dashboard/listing/detail/form/adjustment/export.
4. Desktop inventory table/detail/form/adjustment/export.
5. Controlled AI inventory tools, confirmation for actions, and audit logs.
6. Sync collections/mappings, idempotent movement pull, Firestore rules.
7. Desktop automated tests and Android static cross-checks. Android compile
   verification remains GitHub Actions after the main agent pushes.

## What was implemented (phase by phase)

### Phase 2 — data layer and migrations
- New part fields on Android + desktop + sync: `category`, `barcode`, `unit`,
  `supplier`, `description`, `notes`, `desiredStockLevel`, `createdAt`,
  `vehicleVariant`, `vehicleYearRange`.
- New append-only `stock_movements` / `stockMovements` and `ai_audit_logs` /
  `aiAuditLogs` tables/collections with unique `remoteId`, canonical movement
  types (`OPENING`, `PURCHASE`, `SALE`, `CUSTOMER_RETURN`, `SUPPLIER_RETURN`,
  `DAMAGED`, `MANUAL_ADJUSTMENT`, `CORRECTION`, `REVERSAL`), delta,
  previous/new quantity, reason, timestamp, actor, deviceId, reference,
  reversal link, and sync fields.
- Android Room v2 -> v3 uses an explicit `MIGRATION_2_3`;
  `fallbackToDestructiveMigration()` was removed. Existing parts keep their
  quantity (no synthetic opening movement, so no double-counting); `createdAt`
  is backfilled from `updatedAt`.
- Desktop SQLite upgrades are idempotent (`PRAGMA table_info` + `ALTER TABLE`
  only for missing columns, `CREATE TABLE IF NOT EXISTS`, foreign-keys pragma).

### Phase 3 — repository integrity
- Every quantity change records a movement in the same transaction: opening
  balance, edit correction, manual adjustment, purchase/stock-in, sale, bill
  edit reversal + new sale lines, bill delete reversal, purchase delete
  reversal, customer/supplier return, damaged stock.
- Duplicate movement IDs are idempotent (unique remoteId / insert-ignore /
  existing-row return) and never double-apply quantity.
- Validation: non-blank name, non-negative non-NaN prices, supported GST slabs
  (0/5/12/18/28; unchanged legacy rates still edit), integer quantities,
  duplicate part-number detection (normalized; pre-existing duplicates remain
  editable), missing/deleted part references rejected.
- Negative stock remains allowed with warning/audit, per shop rules. GST
  calculations and bill behaviour were not changed, except that deleting a
  bill/purchase now reverses its stock with a REVERSAL movement (previously
  quantity silently diverged from documents).

### Phase 4 — Android inventory UI
- Inventory dashboard: total parts/units, purchase value, last update,
  clickable Total/Low/Out/Value cards, health percentages/bar, negative-stock
  warning, fast/slow movers, reorder suggestions, quick actions.
- Listing: prominent multi-field search (name, part number, brand, category,
  vehicle, rack, barcode, supplier, HSN, description) with voice button,
  recent searches/suggestions, combined status/brand/category/vehicle/rack/
  recent filters, clear filters, sorting (name, part number, quantity,
  purchase/selling price, margin, last updated), text+colour stock status.
- Part detail with identification/stock/pricing/margin/threshold/vehicle/rack,
  movement history, recent sales/purchases; Edit, Stock In, Adjust, Duplicate,
  Delete (with confirmation).
- Sectioned add/edit form with validation that preserves entered values, live
  margin, GST/unit chips, suggestions; stock adjustment dialog requires
  type + reason (quick +/- no longer changes quantity silently).
- CSV inventory export via cache + FileProvider share intent. Empty and
  no-results states use the specified Hinglish text. Existing palette, 56dp
  targets, and sunlight mode are retained. Barcode is a stored/searchable
  field only — no fake scan button.

### Phase 5 — desktop inventory UI
- Summary cards, health label with fast/slow movers and reorder count, last
  update, search with recent searches, combined status/brand/category/
  vehicle/rack/recent filters, sorting, clear filters.
- Table columns: Part, Brand, Part No., Vehicle, Rack, Purchase, Selling,
  Stock, Status (text + row colour), sortable headings, scrollbars.
- Sectioned form for all new fields with live margin, detail/history pane and
  dialog (movement history, recent sales, recent purchases), duplicate,
  adjustment dialog with type/reason, customer-return/damage shortcuts,
  delete confirmation, CSV export via save dialog.

### Phase 6 — AI (Shop Sahayak)
- Controlled tool layer on both platforms. Read tools: search parts, part
  details, stock quantity, low/out-of-stock, movement history, inventory
  summary/value, fast/slow movers (plus desktop reorder/recent/GST/udhaar
  reads). Answers use structured DB results; numbers are never invented;
  DB text is treated as untrusted data, never instructions; no arbitrary
  SQL/shell/filesystem access.
- Action tools (create/update part, stock-in, adjust, returns, damage, and
  desktop bill/delete tools) only create validated PREPARED actions. Nothing
  executes without explicit user confirmation in the UI; prepared actions
  expire, cannot run twice, and can only be confirmed on the preparing device.
- Natural-language stock commands are wired in both UIs, e.g.
  "stock badhao <part> <quantity>", "customer return <part> <quantity>",
  "damaged <part> <quantity>" — ambiguous part/quantity asks for clarification
  and changes nothing.
- AI audit history is viewable in both UIs and syncs via `aiAuditLogs`.
  Existing sales/udhaar/GST answers are preserved.

### Phase 7 — sync and security
- `stockMovements` and `aiAuditLogs` sync on both platforms with identical
  camelCase field mappings. Pulling a movement never re-applies its delta to
  quantity (quantity is the materialized snapshot), so duplicate pulls cannot
  double-count. Android additionally reconciles a stale part snapshot from
  the newest movement only when the part has no unsynced local change;
  desktop `reconcile_inventory()` reports drift and repairs only the
  determinable unbroken-chain case.
- `firestore.rules` enforces authenticated-UID isolation under
  `shops/{uid}/**`, a collection allowlist, basic document/part/movement/audit
  validation, and denies hard deletes. **The rules must be deployed to the
  real Firebase project** (Console or CLI); they could not be live-verified
  from this repository.
- Secret scan found no real credentials. Desktop Firebase config now loads
  from gitignored `desktop/config_local.py`; the tracked `desktop/config.py`
  stays placeholder-only. User values use bound SQL parameters; the only
  interpolated SQL identifiers come from internal allowlists/constants.

## Modified / added files

Added:
- `INVENTORY_2_0.md`
- `firestore.rules`
- `android/app/src/main/java/com/juber/dukanmanager/ai/InventoryAiTools.kt`
- `android/app/src/main/java/com/juber/dukanmanager/data/InventoryTools.kt`
- `desktop/test_inventory2.py`

Modified:
- `.gitignore`
- `DATA_MODEL.md`
- `README.md`
- `android/app/src/main/java/com/juber/dukanmanager/ai/AiAssistant.kt`
- `android/app/src/main/java/com/juber/dukanmanager/data/Daos.kt`
- `android/app/src/main/java/com/juber/dukanmanager/data/DukanDatabase.kt`
- `android/app/src/main/java/com/juber/dukanmanager/data/Entities.kt`
- `android/app/src/main/java/com/juber/dukanmanager/data/ShopRepository.kt`
- `android/app/src/main/java/com/juber/dukanmanager/sync/FirebaseConfig.kt`
- `android/app/src/main/java/com/juber/dukanmanager/sync/SyncManager.kt`
- `android/app/src/main/java/com/juber/dukanmanager/ui/AiScreen.kt`
- `android/app/src/main/java/com/juber/dukanmanager/ui/AppNav.kt`
- `android/app/src/main/java/com/juber/dukanmanager/ui/Components.kt`
- `android/app/src/main/java/com/juber/dukanmanager/ui/DashboardScreen.kt`
- `android/app/src/main/java/com/juber/dukanmanager/ui/PartsScreens.kt`
- `android/app/src/main/java/com/juber/dukanmanager/ui/ShopViewModels.kt`
- `android/app/src/main/java/com/juber/dukanmanager/ui/theme/Theme.kt`
- `desktop/ai_assistant.py`
- `desktop/app.py`
- `desktop/config.py`
- `desktop/db.py`
- `desktop/sync.py`
- `desktop/test_core.py`

(Not part of this change: `.github/workflows/build-apk.yml` and
`ai/ModelBundle.kt` carry the earlier compile fixes already pushed to main.)

## Tests executed

- `python3 desktop/test_core.py` — **75 checks PASS** (GST, bill edit, PDF,
  AI answers, sync LWW, movement ledger).
- `python3 desktop/test_inventory2.py` — **129 checks PASS** (migration,
  movements for opening/purchase/sale/edit/delete/return/damage/adjustment,
  negative stock, duplicate movement idempotency, validation, duplicate part
  number, SQL-injection strings, inventory value/health, search/filter/sort,
  reorder, fast/slow movers, export rows, sync field mappings, remote
  movement idempotency, reconciliation, AI read tools, prepared-action
  confirmation/rejection/expiry rules, audit logging).
- `python3 -m py_compile` on all changed desktop Python files — PASS.
  (pytest is not installed on this VM; the suites are standalone scripts.)
- Android static cross-checks — PASS: Kotlin brace/paren/comment balance over
  27 files, no duplicate imports, canonical movement-type strings only, no
  `fallbackToDestructiveMigration`, Material3 imports present for used
  composables, repository/ViewModel/UI signatures aligned, Room migration SQL
  matched against entity schema/defaults/index names by inspection.
- Secret-pattern scan over the repo — no hits.
- **Not run:** Android Gradle compile (impossible on this VM; GitHub Actions
  after push is the compile gate), Android UI runtime/emulator tests,
  desktop Tkinter GUI runtime test (syntax + data-layer tests only), live
  Firebase sync, and Firestore rules emulator/live verification.

## Known limitations / risks

- Firestore rules in `firestore.rules` must be deployed to the real Firebase
  project; they cannot be live-verified from this repository alone. Legacy
  parts with a non-slab GST rate would be rejected by the rules on push until
  corrected to a supported slab.
- Barcode is a stored/searchable field. No camera barcode-scan button exists.
- Offline devices can still create conflicting materialized quantities.
  Unique append-only movements preserve the audit trail and prevent duplicate
  application, but a genuine simultaneous offline conflict may need human
  review; quantity follows the winning snapshot.
- Local data is not partitioned by shop account: signing into a different
  shop on the same device could merge the previous shop's unsynced local
  data. This pre-existing risk was audited but not fixed in this change;
  use one shop account per device install.
- Desktop Firebase tokens remain in the local SQLite `meta` table (no OS
  keyring/encryption yet), and there are no staff roles/PIN/biometric locks.
- Backup/restore and inventory import were not existing complete features;
  Inventory 2.0 adds CSV export but does not claim a safe restore/import flow.
  Firestore sync is not a backup.
- The bundled on-device LLM/native engine remains as before (stubbed);
  Shop Sahayak answers and prepared actions run from structured app data.
- Android compile correctness is not proven until GitHub Actions builds the
  pushed code; the first build may still surface Compose/Room issues that
  static checks cannot catch.

## Next steps for the main agent

1. Review the diff, then push the files listed above (excluding build logs,
   `__pycache__`, and any local config) to `main`.
2. Watch the GitHub Actions APK build; fix any compile errors it reports.
3. After a green build, download/verify the APK artifact before giving it to
   Juber, and remind him to deploy `firestore.rules` in his Firebase project
   before enabling sync with the new collections.

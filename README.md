# DukanManager

**Vehicle spare parts dukaan ka management app** — ye wahi dukaan hai jo Juber ke
vehicle-diagnosis garage ki parts-shop hai: parts ka stock, supplier se kharid (stock-in),
GST wale bill, gaadiyon ke record, aur graahakon ka udhaar khata.

Do variants, **ek hi data, ek hi email login**:

| Variant | Tech | Kahan hai |
|---|---|---|
| Android | Kotlin + Jetpack Compose + Room | `android/` |
| Windows Desktop | Python + Tkinter + SQLite (sirf standard library) | `desktop/` |

Dono **offline-first** hain — bina internet sab chalta hai; internet milne par
Firebase (Email/Password Auth + Cloud Firestore) se auto-sync ho jata hai.
**Ek email = ek dukaan** — phone aur PC par wahi email, wahi data.

> **DayManager se rishta:** DayManager garage ke **job cards** ka app hai;
> DukanManager usi garage ki **parts-shop / billing** side hai. Job cards yahan
> duplicate nahi hain — dono app apne-apne kaam ke hain.

UI design ka source: [`UI_SPEC.md`](UI_SPEC.md) (dark navy `#0B1426` / surface
`#14213D` / neon green `#39FF88`, 56dp touch targets, amount-hero totals,
centre BILL FAB, Sunlight mode). Data model ka source: [`DATA_MODEL.md`](DATA_MODEL.md).

---

## Features (v1, dono variants)

- **Dukaan profile (Settings):** dukaan ka naam, malik, pata, phone, **GSTIN** —
  naam + GSTIN har bill/PDF par print hota hai. Profile bhi sync hoti hai.
- **Parts stock:** part naam, part number/code, brand, gaadi compatibility
  (company + model), rack/location, **HSN code + GST rate (default 18%, per-part editable)**,
  kharid/bech keemat, quantity, low-stock warning. Khoj naam/number/brand/gaadi se +
  **voice search (mic)** Android par.
- **Stock-in / kharid:** supplier ka naam, quantity, per-piece keemat → stock badhta hai,
  cost price update hoti hai, aur **input GST** record hota hai (GST credit ke liye).
- **GST billing (is category ke repos me aam taur par nahi milta — yahi iski khaasiyat hai):**
  - Hisaab ka kram: line total → discount (**₹ flat ya %**, tax se pehle) → taxable value → GST.
  - State ke andar: **CGST + SGST** (aadha-aadha). Dusre state: **IGST** (pura).
  - Keemat **GST-samet ya GST-bina** — dono mode bill par chun sakte ho.
  - Bill par: dukaan GSTIN, graahak GSTIN (optional), **HSN-wise tax breakup**, round-off,
    grand total, aur **munafa (profit)** = taxable bikri − beché parts ki laagat.
  - **Stock kam ho to bill rukta nahi** — amber chetaavni aati hai, stock minus me ja sakta hai
    (asli dukaanon me aisa hi hota hai — UI_SPEC ka niyam).
- **Bill ke do roop:**
  1. **Editable record** — bill hamesha app ke database me zinda record hai; kholkar
     **edit** ho sakta hai (stock/GST/udhaar teeno dobara ginte hain). *Koi 24h lock nahi hai.*
  2. **PDF (tax invoice)** — bill bante hi aur har edit ke baad device par PDF banta hai:
     Android par `Bills/` folder me + WhatsApp share; desktop par app ke saath `Bills/` folder me.
     Naam: `Bill_<billNumber>_<yyyy-MM-dd>.pdf` — edit par wahi file overwrite hoti hai.
     Layout: dukaan naam/GSTIN header, bill no/taarikh, graahak + gaadi, lines (HSN),
     GST breakup, discount, round-off, **grand total shabdon me**.
- **Gaadiyon ke record (Vehicles):** number plate, company + model, malik (customer).
  Bill gaadi se link hota hai → har gaadi ka poora record: kab kaun se parts lage,
  saare bills, taarikh, rakam.
- **Graahak + udhaar khata:** naam, phone (Android par tap-to-call), GSTIN, gaadi;
  har graahak ka balance ledger se gina jata hai (UDHAAR − PAYMENT). Bill ka bacha
  hua hissa apne aap udhaar me jata hai; vasuli ek tap me.
- **Reports:** daily sales report (bikri, cash, udhaar, vasuli, munafa, GST jama) +
  **monthly GST summary (GSTR-style):** sales par GST collected − kharid par GST paid
  = **net GST payable**, mahine ki bikri aur munafa ke saath.
- **Shop Sahayak (on-device AI):** chhota GGUF model (Qwen2.5-0.5B class) app ke saath
  **bundled/pre-installed** — koi alag download nahi. App apne data ka compact summary
  banakar deta hai (dukaan profile, aaj ki sale, stock, low stock, graahak + udhaar,
  gaadiyon ke record, mahine ka GST) — AI numbers khud nahi banata; data me na ho to
  saaf kehta hai. Model/native runtime na ho tab bhi sahayak data se seedha jawab deta hai
  (UI me saaf likha aata hai ki jawab kis raaste se aaya).

## Inventory 2.0

Inventory dashboard (total/low/out/value + health), combined search/filter/sort,
part detail + stock movement history, sectioned add/edit form, reason ke saath
stock adjustment/returns/damage, duplicate part, CSV export, reorder suggestions,
append-only stock movement audit, aur pushti-wale AI actions ke saath audit history
— Android aur desktop dono par. Poora record: `INVENTORY_2_0.md`; data/sync niyam:
`DATA_MODEL.md`; Firestore rules: `firestore.rules` (deploy karna zaroori hai).

## Architecture

```
Android (Room/SQLite) ──┐
                        ├──► Cloud Firestore: shops/{uid}/<collection>/{remoteId}
Desktop (SQLite) ───────┘         ▲
                                  └── Firebase Auth (Email/Password) — ek email = ek dukaan
```

- **Identity:** har record ka `remoteId` (UUID) hi sync pehchan hai; local ID device se bahar nahi jata.
- **Conflict:** last-write-wins (`updatedAt` bada = jeeta). Delete hamesha soft.
- **Android sync:** Room → Firestore SDK (push `synced=false`, pull `updatedAt > lastPull`).
- **Desktop sync:** SQLite → Firestore **REST API** (stdlib `urllib`); Firestore field naam
  Android jaise hi camelCase hain, taaki dono ke documents bilkul ek jaise hon.
- **GST hisaab ek jagah:** Android `data/GstCalculator.kt`, desktop `desktop/gst.py` —
  dono line-to-line ek jaise (DATA_MODEL.md ka kram).
- Poora data model: [`DATA_MODEL.md`](DATA_MODEL.md).

## Setup

### 1. Firebase project (sync ke liye — bina iske app Local mode me chalega)

Asli credentials repo me **nahi** hain (aur hone bhi nahi chahiye). Apna project banao:

1. [Firebase Console](https://console.firebase.google.com) → **Add project** (naam kuch bhi, jaise `dukan-manager`).
2. Project me **Authentication** → Sign-in method → **Email/Password** enable karo.
3. **Firestore Database** → Create database (production mode).
4. Firestore **Rules** me repo root ki **`firestore.rules`** file ka poora content
   lagao aur Publish karo (Console → Firestore Database → Rules; ya Firebase CLI se
   deploy karo). Ye rules har dukaan ko sirf apne `shops/{uid}/**` data tak seemit
   rakhte hain, collection allowlist + basic validation lagate hain, aur hard delete
   band rakhte hain. **Rules deploy kiye bina sync surakshit nahi hai** — ye step
   chhodna mat.
5. **Android app jodo:** Project settings → Add app → Android, package name
   `com.juber.dukanmanager` → `google-services.json` download karke
   **`android/app/google-services.json`** me rakho (file `.gitignore` me hai).
   App agle build se apne aap Firebase mode me aa jayega (plugin tabhi lagta hai jab file maujood ho).
6. **Desktop (Web) config:** Project settings → Add app → Web → mili config ko
   **`desktop/config_local.py`** naam ki nayi file me rakho (ye file `.gitignore`
   me hai, repo me kabhi nahi jayegi):
   ```python
   FIREBASE_WEB_CONFIG = {"apiKey": "...", "authDomain": "...",
                          "projectId": "...", "appId": "..."}
   ```
   Tracked `desktop/config.py` me asli config **mat** daalo.
7. Dono devices par **ek hi email** se pehli baar Sign-up karo, phir hamesha Login.
   Wahi email = wahi dukaan ka data, phone aur PC dono par.

### 2. Android build / chalana

- Android Studio me `android/` folder kholo → Run. (Ya GitHub Codespace/Android Studio
  Cloud me build karo.)
- **Note:** is dev VM par Gradle build nahi chalta (ek permission block ki wajah se),
  isiliye code ka static cross-check kiya gaya hai — pehla asli build Android Studio me hoga.
- APK ka size bundled AI model ki wajah se ~400 MB zyada hoga (neeche dekho).

### 3. Desktop chalana (Windows)

```
cd desktop
python dukan_manager.py
```
- Python 3.10+ chahiye; **koi `pip install` nahi** — sab standard library hai (Tkinter sath aata hai).
- Shortcuts: **F2** naya bill, **F3** stock search, **F4** graahak, **F9** bill save, **F10** PDF kholo/print.
- Pehli baar "Sample data daalo" se demo data dekh sakte ho (Home screen par button).

### 4. AI model bundling (pre-installed AI ke liye)

Model **app ke saath** aata hai — user ko kuch download nahi karna:

**Android**
1. HuggingFace `Qwen/Qwen2.5-0.5B-Instruct-GGUF` se `qwen2.5-0.5b-instruct-q4_k_m.gguf`
   (~400 MB) lo.
2. Use **`android/app/src/main/assets/ai/`** me isi naam se rakho aur wahan ki
   `.placeholder` file hata do. (`app/build.gradle.kts` me `gguf` ke liye noCompress pehle se hai.)
3. **Install size ~400 MB badh jayega — ye jaan-boojh ka faisla hai** (AI pehle din se taiyaar chahiye tha).
4. llama.cpp native library: llama.cpp ko Android NDK se compile karke `libdukan_llama.so`
   `app/src/main/jniLibs/<abi>/` me rakho — JNI bridge ke TODO `android/.../ai/LlamaEngine.kt` me likhe hain.
   Jab tak ye step nahi hota, Shop Sahayak data se seedha jawab deta hai (bilkul sahi numbers ke saath).

**Desktop**
1. Wahi `.gguf` file **`desktop/models/`** folder me rakho.
2. llama.cpp ka `llama-cli` binary PATH par ya `desktop/models/` me rakho —
   `desktop/ai_assistant.py` ka `LlamaCppEngine` use apne aap utha lega.

**Honest note:** 0.5B model Realme P1 Pro class phone par ~20+ tok/s ka design target hai;
bohot purane phones par dheema chalega, desktop par tez. Model sirf dukaan ke diye
summary se jawab deta hai — internet ki zaroorat nahi, data device se bahar nahi jata.

## Implement hai vs stub hai (sachchai ki table)

| Cheez | Sthiti |
|---|---|
| Android: parts/stock-in/billing(GST)/customers/vehicles/udhaar/reports/profile | ✅ Poora code (static cross-check pass; Gradle build is VM par blocked — pehla build Android Studio me) |
| Android: bill PDF (tax invoice) + WhatsApp share + edit par regenerate | ✅ `android.graphics.pdf` se, FileProvider share |
| Android: Firebase sync (Auth + Firestore) | ✅ Code poora; asli project upar wale steps se judेगा (abhi placeholder) |
| Android: Sunlight mode, voice search, BILL FAB, amount-hero | ✅ UI_SPEC ke hisaab se |
| Android: llama.cpp JNI | ⚠️ Structure + TODO taiyaar; `.so` compile karke jodna baaki — tab tak data-seedha jawab |
| Desktop: data layer (GST, edit, reports, GST summary) | ✅ `python test_core.py` — saare checks PASS |
| Desktop: GUI (sidebar, 3-column bill, F-keys) | ✅ Basic-par-saaf Tkinter; is VM par display nahi, isiliye sirf compile-check hua hai |
| Desktop: bill PDF | ✅ Haath ka likha basic PDF (Helvetica — ₹ ki jagah "Rs." chhapta hai) |
| Desktop: Firestore REST sync | ✅ Code poora; asli Web config padne par chalega |
| Desktop: llama.cpp | ⚠️ `llama-cli` milte hi chalega; abhi data-seedha jawab |
| GSTR-1 JSON export, Bluetooth printer, staff roles (UI_SPEC me hain) | ❌ v1 me nahi — aane wale version ke liye |

## v1 ke niyam (yaad rakhna)

- Bill/purchase **delete (soft)** karne par stock wapas nahi aata — galti sudharne ke liye
  bill ko **edit** karo (edit par stock sahi ho jata hai), delete sirf galat entry hatane ke liye hai.
- Bill number device par chalne wala kram hai (dikhane ke liye); sync ki pehchan `remoteId` hai.
- Do devices ek saath offline bill banayein to stock quantity me halka antar aa sakta hai
  (last-write-wins) — bill/purchase records hamesha sahi rehte hain, hisaab unhi se banta hai.
- Monthly GST summary **hisaab ke liye** hai — asal GSTR filing CA/portal se hi karo.

## GitHub note

Repo `dukan-manager` banane/push karne ke liye Muse ke GitHub App ko is repo ki
permission chahiye. Agar push par `403 Resource not accessible by integration` aaye to
Juber ko ek step karna hai: https://github.com/settings/installations/186568593 par
jaakar **dukan-manager** repo ko app ki access list me jodna — uske baad push ho jayega.

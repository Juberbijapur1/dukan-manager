# DATA_MODEL.md — DukanManager ka shared data model

**DukanManager ek vehicle spare parts ki dukaan ke liye hai** — yahi dukaan Juber ke
vehicle-diagnosis garage ki parts-shop hai. (Job cards DayManager app me hain; yahan sirf
parts, stock-in, billing, gaadiyon ke record aur udhaar hai — koi duplication nahi.)

Dono variants (Android aur Windows desktop) **ek hi data model** istemal karte hain,
taaki ek email account se login karne par dono ka data Cloud Firestore me sync ho jaye.
Ye file dono ke liye single source of truth hai — model badlo to pehle yahan badlo,
phir dono codebases me.

## Pehchan (identity) ka niyam

- Har record ke **do** ID hain:
  - **Local ID** — device ke database ka apna primary key (Android Room: `Long` auto-generate;
    Desktop SQLite: `INTEGER` auto-increment). Ye ID **kabhi device se bahar nahi jata**.
  - **remoteId** — ek UUID string jo record bante hi generate hota hai.
    Yahi Firestore document ka ID hai aur yahi doosre records se judne (link) ke kaam aata hai.
- Cross-record links hamesha **remoteId** se hote hain (bill → customer, bill → vehicle,
  billItem → part, purchase → part, ledger → customer, vehicle → customer),
  taaki sync ke baad bhi rishte sahi rahein.

## Sync ke niyam (dono variants ke liye ek jaise)

1. **Offline-first:** Local database hi sach ka source hai. Har feature bina internet chalta hai.
2. Har record me teen sync fields hain:
   - `updatedAt` — last change ka epoch millis. Conflict ho to **jo naya (bada updatedAt) wahi jeet-ta hai** (last-write-wins).
   - `deleted` — soft delete flag. Record delete nahi hota, `deleted = true` ho jata hai taaki doosre device par bhi gayab ho jaye.
   - `synced` — local-only flag (Firestore me **nahi** jata). `false` matlab ye change abhi cloud par bhejna baaki hai.
3. **Push:** `synced = false` wale records Firestore me `set` (merge) hote hain, phir `synced = true`.
4. **Pull:** Pichli pull ke baad badle hue documents (`updatedAt > lastPullAt`) local me apply hote hain —
   local wala purana ho to overwrite, local naya ho to rehne do (aur agle push me cloud update hoga).
   (Desktop v1 me pull poori collection padhta hai; niyam wahi last-write-wins hai.)
5. **Inventory 2.0:** `parts.quantity` materialized snapshot hai aur last-write-wins se sync
   hoti hai, lekin har quantity badlav `stockMovements` me append-only movement ke roop me
   bhi likha jata hai (unique `remoteId`). Movement pull par quantity par delta **dobara
   nahi lagta** — movement sirf record hota hai (idempotent), isliye re-pull/duplicate se
   stock do baar nahi badalta. Do devices ek saath offline badlav karein to quantity ek
   snapshot ki jeetegi, par dono movement histories surakshit rahengi aur chain ka tod
   audit me dikhega; desktop `reconcile_inventory()` drift report karta hai aur sirf
   determinable unbroken-chain case me repair karta hai.

## Firestore structure

Ek email = ek dukaan = ek Firebase Auth user. Saara data us user ke neeche:

```
shops/{uid}/shopProfile/profile      (ek hi document — dukaan ki profile)
shops/{uid}/parts/{remoteId}
shops/{uid}/purchases/{remoteId}
shops/{uid}/bills/{remoteId}
shops/{uid}/billItems/{remoteId}
shops/{uid}/customers/{remoteId}
shops/{uid}/vehicles/{remoteId}
shops/{uid}/ledger/{remoteId}
shops/{uid}/stockMovements/{remoteId}   (Inventory 2.0, append-only)
shops/{uid}/aiAuditLogs/{remoteId}      (Inventory 2.0, append-only)
```

Firestore rules repo root ki `firestore.rules` me hain — real Firebase project me
deploy karna zaroori hai (Console → Firestore → Rules, ya Firebase CLI). Rules sirf
authenticated UID ko usi ke `shops/{uid}/**` tak seemit rakhte hain, collection
allowlist + basic field validation lagate hain, aur hard delete band rakhte hain
(app ke delete soft-delete hain).

Firestore document ke fields bilkul neeche wale table jaise hain (`synced` field document me nahi jata).

---

## 0. shopProfile — dukaan ki profile (ek hi record)

Settings me bhari jati hai; **dukaan ka naam aur GSTIN har bill par print** hota hai.
AI assistant ko bhi yahi profile pata hoti hai (uske context me jati hai).

Is record ka remoteId hamesha fixed `"profile"` hai — isiliye dono devices par ek hi document banta hai.
Default (pehli baar): shopName = **"Apni Dukaan"** (placeholder — Settings me asli naam bharna hai).

| Field | Type | Matlab |
|---|---|---|
| remoteId | string (doc ID) | Hamesha `"profile"` |
| shopName | string | Dukaan ka naam (bill par print) |
| ownerName | string | Malik ka naam |
| address | string | Dukaan ka pata (bill par print) |
| phone | string | Dukaan ka phone (bill par print) |
| gstin | string | Dukaan ka GSTIN (bill par print; khali ho to bill bina GSTIN ke banta hai) |
| updatedAt | number (millis) | Last change |
| deleted | bool | Profile delete nahi hoti; field sirf ek-roopta ke liye hai |

## 1. parts — spare parts ka stock

| Field | Type | Matlab |
|---|---|---|
| remoteId | string (doc ID) | UUID |
| name | string | Part ka naam (jaise "Brake Pad Set — Front") |
| partNumber | string | Part number / OEM code (jaise "BP-2041") |
| brand | string | Brand (jaise "Bosch", "Mahindra Genuine", "SKF") |
| vehicleCompany | string | Kis company ki gaadi ke liye (jaise "Mahindra") |
| vehicleModel | string | Kis model ke liye (jaise "Bolero") — universal part ho to khali chalega |
| rackLocation | string | Dukaan me kahan rakha hai (jaise "Rack A-2") — optional |
| hsnCode | string | GST ke liye HSN code (jaise "8708") — optional par GST bill ke liye zaroori |
| gstRate | number | Is part par GST % — **default 18**; kuch items par 28 bhi hota hai, per-part badal sakte ho |
| price | number | Bechne ki keemat (₹ per piece) |
| costPrice | number | Aakhiri kharid keemat (₹ per piece) — purchase aane par update hoti hai |
| quantity | number (int) | Stock me kitne bache |
| lowStockAt | number (int) | Is quantity par ya neeche ho to low-stock warning (default 2) |
| category | string | Category (jaise "Brakes", "Filters") — Inventory 2.0 |
| barcode | string | Barcode (stored/searchable; camera scan abhi nahi) |
| unit | string | Gin-ti ki ikai ("piece"/"set"/"pair"/"litre"), default "piece" |
| supplier | string | Aakhiri/usual supplier (stock-in par update hota hai) |
| description | string | Vivaran |
| notes | string | Notes |
| desiredStockLevel | number (int) | Reorder target level; 0 = set nahi |
| createdAt | number (millis) | Part kab bana (purane records me migration updatedAt se bharta hai) |
| vehicleVariant | string | Gaadi ka variant (jaise "LX", "ZX Diesel") |
| vehicleYearRange | string | Kis saal ke model ke liye (jaise "2018-2022") |
| updatedAt | number (millis) | Last change |
| deleted | bool | Soft delete |

## 2. purchases — stock-in (supplier se kharid)

Jab supplier se parts aate hain to ek purchase entry banti hai aur part ka stock
**utni hi quantity se badh** jata hai; part ki `costPrice` is kharid keemat se update hoti hai.

GST: kharid par diya gaya GST **input tax credit** hai. `purchasePrice` ko **GST ke bina (exclusive)**
base keemat mana jata hai, aur `gstAmount = quantity × purchasePrice × gstRate / 100`.

| Field | Type | Matlab |
|---|---|---|
| remoteId | string (doc ID) | UUID |
| supplierName | string | Supplier / distributor ka naam |
| partRemoteId | string \| null | Kis part ki kharid hai |
| partName | string | Kharid ke samay ka part naam (snapshot) |
| quantity | number (int) | Kitne piece aaye |
| purchasePrice | number | Per-piece kharid keemat, GST ke bina (₹) |
| gstRate | number | Is kharid par GST % (part ke gstRate se default aata hai) |
| gstAmount | number | Diya gaya input GST = quantity × purchasePrice × gstRate / 100 (₹) |
| totalCost | number | quantity × purchasePrice (₹) — base cost, GST alag se gstAmount me hai |
| createdAt | number (millis) | Kharid ka samay |
| updatedAt | number (millis) | Last change |
| deleted | bool | Soft delete (galat entry) |

## 3. bills — bane hue sale bill (GST ke saath)

### GST hisaab ka kram (dono variants me ek jaisa — `GstCalculator` / `gst.py`)

1. **Line total** = har line ka `price × quantity`. `subtotal` = sab lines ka yog.
2. Keemat ka mode: bill par `priceIncludesGst` —
   - `false` (GST ke bina keemat): line ki taxable base = line total.
   - `true` (GST samet keemat): line ki taxable base = line total ÷ (1 + gstRate/100).
3. **Discount pehle, tax baad me:** discount (`discountType` = `"FLAT"` ₹ ya `"PERCENT"` %)
   kul taxable base par lagta hai aur har line me usi anupaat me bant-ta hai.
   `discount` field me **asal laga hua ₹ discount** store hota hai.
4. **Taxable value** = discount ke baad ki line base ka yog. Har line ka GST = us line ki
   taxable base × us part ka gstRate / 100.
5. Bikri ki jagah (`saleType`):
   - `"INTRA"` (state ke andar): GST aadha **CGST** + aadha **SGST**.
   - `"INTER"` (dusre state me): pura **IGST**.
6. **Round-off:** grand total = taxable value + GST, najdeeki rupee tak round;
   antar `roundOff` me store hota hai. `total` hi final grand total hai.
7. **Munafa (profit):** `costTotal` = har line ke part ki bill-samay ki `costPrice × quantity` ka yog;
   `profit = taxableValue − costTotal`.

| Field | Type | Matlab |
|---|---|---|
| remoteId | string (doc ID) | UUID |
| billNumber | number (int) | Device par chalne wala kram (1, 2, 3...) — sirf dikhane ke liye; sync identity remoteId hi hai |
| customerRemoteId | string \| null | Graahak ka remoteId, walk-in ho to null |
| customerName | string | Bill ke samay ka graahak naam (snapshot) |
| customerGstin | string | Graahak ka GSTIN (snapshot, ho to) |
| vehicleRemoteId | string \| null | Vehicles record se link — kis gaadi ke liye bill bana |
| vehicleNumber | string | Bill par gaadi number (jaise "MH 12 AB 1234") — snapshot |
| vehicleModel | string | Bill par gaadi model (jaise "Mahindra Bolero") — snapshot |
| shopGstin | string | Bill ke samay ki dukaan GSTIN (profile se snapshot) |
| subtotal | number | Bina discount kul (₹, entered prices par) |
| discountType | string | `"FLAT"` ya `"PERCENT"` |
| discount | number | Asal laga discount (₹) |
| priceIncludesGst | bool | Entered keemat GST samet thi ya bina |
| saleType | string | `"INTRA"` (CGST+SGST) ya `"INTER"` (IGST) |
| taxableValue | number | Discount ke baad, GST se pehle ki keemat (₹) |
| cgstAmount | number | INTRA ho to GST ka aadha |
| sgstAmount | number | INTRA ho to GST ka aadha |
| igstAmount | number | INTER ho to pura GST |
| gstTotal | number | cgst + sgst + igst (₹) |
| roundOff | number | Round karne ka antar (₹, +/−) |
| total | number | **Grand total** = taxableValue + gstTotal + roundOff (₹) |
| costTotal | number | Beché parts ki kul kharid-laagat (₹) |
| profit | number | taxableValue − costTotal (₹) |
| paidAmount | number | Turant diye gaye paise (₹) |
| createdAt | number (millis) | Bill banne ka samay |
| updatedAt | number (millis) | Last change |
| deleted | bool | Soft delete (galat bill) |

Payment type paidAmount se banta hai: `paidAmount >= total` → Cash/pura bhugtan,
`paidAmount == 0` → pura Udhaar, beech me → Partial (baki udhaar).
Bill bante hi: har item ka stock ghat-ta hai, aur agar kuch udhaar bacha hai to
customer ke liye ek `UDHAAR` ledger entry (billRemoteId ke saath) banta hai.

## 4. billItems — bill ki lines (HSN-wise tax breakup inhi se banta hai)

| Field | Type | Matlab |
|---|---|---|
| remoteId | string (doc ID) | UUID |
| billRemoteId | string | Kis bill ki line hai |
| productRemoteId | string \| null | Part ka remoteId (field ka naam purana hai; matlab part hi hai). Part delete ho jaye to bhi bill sahi dikhe isliye snapshot neeche hai |
| productName | string | Bill ke samay ka part naam (snapshot) |
| hsnCode | string | Part ka HSN (snapshot) |
| gstRate | number | Part ka GST % (snapshot) |
| price | number | Bill ke samay ki per-piece keemat, jaise enter ki gayi (snapshot) |
| costPrice | number | Bill ke samay ki per-piece kharid keemat (snapshot — profit ke liye) |
| quantity | number (int) | Kitne liye |
| lineTotal | number | price × quantity (entered prices par) |
| taxableAmount | number | Is line ki discount-ke-baad taxable base (₹) |
| taxAmount | number | Is line par laga GST (₹) |
| updatedAt | number (millis) | Last change |
| deleted | bool | Soft delete |

**HSN-wise breakup** (bill par dikhta hai): billItems ko (hsnCode, gstRate) se group karo →
har group ka taxableAmount yog aur taxAmount yog. Bill entity par store nahi hota, gin kar banta hai.

## 5. customers — graahak

| Field | Type | Matlab |
|---|---|---|
| remoteId | string (doc ID) | UUID |
| name | string | Graahak ka naam |
| phone | string | Mobile (tap-to-call ke liye) |
| gstin | string | Graahak ka GSTIN (optional; ho to bill par print hota hai) |
| vehicleNumber | string | Graahak ki (main) gaadi ka number — purani suvidha; asal record ab `vehicles` me hai |
| vehicleModel | string | Graahak ki gaadi (company + model) |
| address | string | Pata (optional) |
| notes | string | Note (optional) |
| updatedAt | number (millis) | Last change |
| deleted | bool | Soft delete |

## 6. vehicles — gaadiyon ke record

Har gaadi ka apna record: number plate, company + model, aur malik (customer).
Bill banate waqt gaadi link ho jati hai (`bills.vehicleRemoteId`), isiliye har gaadi ka
**poora record** gin kar banta hai: us gaadi ke saare bills, unki lines (kaun se parts lage),
taarikhen aur rakam — kuch alag se store nahi hota.

| Field | Type | Matlab |
|---|---|---|
| remoteId | string (doc ID) | UUID |
| vehicleNumber | string | Number plate (jaise "MH 12 AB 1234") |
| company | string | Company (jaise "Mahindra") |
| model | string | Model (jaise "Bolero") |
| customerRemoteId | string \| null | Malik (graahak) ka remoteId |
| customerName | string | Malik ka naam (snapshot) |
| notes | string | Note (optional) |
| updatedAt | number (millis) | Last change |
| deleted | bool | Soft delete |

## 7. ledger — udhaar khata

Graahak ka baki (balance) kabhi store nahi hota — hamesha ledger se **gin** kar nikala jata hai:

`balance = SUM(UDHAAR amounts) − SUM(PAYMENT amounts)`

| Field | Type | Matlab |
|---|---|---|
| remoteId | string (doc ID) | UUID |
| customerRemoteId | string | Kis graahak ka khata |
| type | string | `"UDHAAR"` (bakaya badha) ya `"PAYMENT"` (bakaya ghata) |
| amount | number | Hamesha positive (₹); sign type se banta hai |
| note | string | Vivaran (jaise "Bill #12 ka udhaar", "Cash vasuli") |
| billRemoteId | string \| null | Bill se bana udhaar ho to us bill ka remoteId |
| createdAt | number (millis) | Entry ka samay |
| updatedAt | number (millis) | Last change |
| deleted | bool | Soft delete |

## Reports (gin kar bante hain, store nahi hote)

**Daily sales report** — ek din (local timezone, subah 12 baje se) ke liye:
- **Kul bikri** = us din ke non-deleted bills ke `total` ka sum
- **Cash aaya** = `paidAmount` ka sum
- **Udhaar gaya** = `total − paidAmount` ka sum
- **Bill count** = bills ki sankhya
- **Vasuli (purana udhaar wapas)** = us din ki `PAYMENT` ledger entries ka sum
- **Munafa (profit)** = us din ke bills ke `profit` ka sum
- **GST jama hua** = us din ke bills ke `gstTotal` ka sum

**Monthly GST summary (GSTR-style)** — ek mahine ke liye:
- **GST collected (sales par)** = us mahine ke bills ke `gstTotal` ka sum (output tax)
- **GST paid (kharid par)** = us mahine ke purchases ke `gstAmount` ka sum (input tax credit)
- **Net GST payable** = collected − paid (negative ho to credit aage jayega)
- Saath me mahine ki kul bikri, kul munafa aur bill count bhi dikhta hai.

## Bill ke do roop (record + PDF)

Har bill **do roop** me rehta hai:

1. **Editable record (app ke andar):** bill hamesha ek live database record hai
   (Room/SQLite + Firestore sync). Bill kholkar **edit** ho sakta hai — edit par
   purani lines ka stock wapas, nayi lines ka stock kam, GST hisaab dobara
   (GstCalculator), aur udhaar ledger entry naye hisaab se badli jati hai.
   Bill number aur asal taarikh nahi badalti; `updatedAt` badal jata hai.
2. **PDF record (device par):** bill bante hi — aur har edit ke baad dobara —
   ek **tax invoice PDF** device storage me banta hai:
   - Android: `DukanManager/Bills` folder (app ke external files / Documents) +
     WhatsApp share intent se bheja ja sakta hai.
   - Desktop: app ke saath wale `Bills` folder me.
   - File naam: `Bill_<billNumber>_<yyyy-MM-dd>.pdf` — edit par **wahi file overwrite**
     hoti hai, taaki device wali copy hamesha app record se mile.
   - PDF ka layout: dukaan naam/GSTIN header, bill number + taarikh, graahak + gaadi,
     lines (HSN ke saath), HSN-wise GST breakup (CGST/SGST ya IGST), discount,
     round-off, aur **grand total shabdon me (in words)**.

PDF sirf ek copy hai — **sach hamesha database record hai**; PDF kabhi bhi record se
dobara ban sakta hai.

## 8. stockMovements — stock audit ledger (Inventory 2.0)

Har quantity badlav ek movement hai, usi transaction me jisme quantity badli:
opening balance, purchase, sale, bill edit/delete reversal, purchase delete
reversal, customer/supplier return, damaged, manual adjustment, correction.
Movement kabhi edit nahi hota; sudhaar REVERSAL/CORRECTION entry se hota hai.

| Field | Type | Matlab |
|---|---|---|
| remoteId | string (doc ID) | UUID — duplicate application ki rok |
| partRemoteId | string | Kis part ka movement |
| partName | string | Us samay ka part naam (Android bhejta hai; desktop local rakhta hai) |
| type | string | OPENING / PURCHASE / SALE / CUSTOMER_RETURN / SUPPLIER_RETURN / DAMAGED / MANUAL_ADJUSTMENT / CORRECTION / REVERSAL |
| delta | number (int) | Quantity badlav (+/-); newQuantity = previousQuantity + delta |
| previousQuantity | number (int) | Badlav se pehle |
| newQuantity | number (int) | Badlav ke baad (negative allowed — sale block nahi hoti) |
| reason | string | Wajah |
| timestamp | number (millis) | Movement kab hua |
| actor | string | Kisne kiya ("owner", "ai", ...) |
| deviceId | string | Kis device se (per-install UUID) |
| referenceType | string | PART / PURCHASE / BILL / MANUAL |
| referenceId | string \| null | Jude record ka remoteId |
| reversalOfRemoteId | string \| null | REVERSAL ho to asal movement ka remoteId |
| updatedAt / deleted | number / bool | Sync fields (soft-delete; history bani rehti hai) |

## 9. aiAuditLogs — AI action audit (Inventory 2.0)

Shop Sahayak seedha stock nahi badalta: action pehle PREPARED hota hai, malik ki
pushti ke baad hi chalta hai. Har kadam yahan likha jata hai aur sync hota hai.
Prepared action sirf usi device par confirm ho sakta hai jahan taiyaar hua tha.

| Field | Type | Matlab |
|---|---|---|
| remoteId | string (doc ID) | UUID |
| action | string | Tool naam (adjust_stock, create_part, ...) |
| status | string | PREPARED / CONFIRMED / EXECUTED / REJECTED / FAILED / UNCONFIRMED / EXPIRED |
| summary | string | Insaan ke padhne layak saar |
| details | string | Parameters/result ka saar (koi secret nahi) |
| partRemoteId | string \| null | Juda part |
| actor / deviceId | string | Kisne / kis device se |
| timestamp / updatedAt / deleted | number / number / bool | Sync fields |

## AI assistant ka data (context sync nahi hota; audit sync hota hai)

On-device AI (chhota GGUF model, app ke saath bundled) ko app apne data ka ek
**compact summary (context)** banakar deta hai — model numbers khud nahi banata:
dukaan profile (naam, malik, GSTIN), aaj ki bikri, stock/low-stock ki haalat,
graahakon ke naam + udhaar balance, aur gaadiyon ke record (number/model, malik,
haal ke parts/bills). Context har sawal par taza banta hai; ye data device se bahar nahi jata.

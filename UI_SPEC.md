# DukanManager — UI/UX Design Specification

_Source: UI spec obtained by Juber from Claude (2026-12-04), adopted as the authoritative UI design for DukanManager. Where this spec conflicts with Juber's own explicit requirements, Juber's requirements win — in particular: bills remain EDITABLE in the app (no hard 24h lock); an edited bill regenerates its PDF._

## 0. Design Principles

- **Sunlight first.** Every text/background pair meets WCAG AAA (7:1+) where possible. Avoid thin fonts, grey-on-navy, and translucent overlays.
- **Thumb-first, grease-tolerant.** Minimum touch target 56dp; primary actions 64dp. Never rely on small icons alone.
- **Tap over type.** Search is the only text input in common flows. Quantity, discount, and payment use steppers, chips, and a numeric keypad.
- **Amounts are the hero.** On billing and ledger screens, rupee totals are the largest, boldest, highest-contrast element.
- **Hinglish labels, short.** One or two words. Numbers always use Indian grouping (₹1,25,000).

---

## 1. Colour Palette

Refined from dark navy + neon green. The navy is deepened slightly and text is pushed to near-white so it survives direct sunlight on cheap phone panels.

| Role | Name | Hex | Use |
|---|---|---|---|
| Background | Navy Deep | `#0B1426` | App background |
| Surface | Navy Card | `#14213D` | Cards, list rows, sheets |
| Surface Raised | Navy Lift | `#1C2E50` | Pressed states, input fields, bottom bar |
| Divider | Navy Line | `#2A3F66` | Separators, outlines |
| Accent Primary | Neon Green | `#39FF88` | Primary buttons, active tab, totals highlight |
| Accent Pressed | Green Deep | `#22C46A` | Pressed/active state of primary |
| Accent on-color | Ink | `#06100A` | Text placed on green buttons |
| Text Primary | Ivory White | `#F5F8FF` | Headings, amounts, part names |
| Text Secondary | Mist | `#B8C7E0` | Labels, metadata (min. 7:1 on Surface) |
| Text Disabled | Slate | `#6B7FA3` | Disabled only, never for info |
| Warning (low stock) | Amber | `#FFB020` | Low stock badges, "udhaar due soon" |
| Error / Overdue | Signal Red | `#FF4D5E` | Out of stock, overdue udhaar, delete |
| Info / Credit | Cyan | `#4DD8FF` | GST breakup chips, AI assistant accent |
| Success | Neon Green | `#39FF88` | Payment received, bill saved |

**Contrast checks (on Surface `#14213D`):**
- Ivory `#F5F8FF`: ~15:1 ✅
- Mist `#B8C7E0`: ~9:1 ✅
- Neon Green `#39FF88`: ~12:1 ✅
- Amber `#FFB020`: ~9:1 ✅
- Signal Red `#FF4D5E`: ~5.6:1. Use only with an icon or bold weight, never as small body text.

**Sunlight mode (toggle in Settings):** Background `#F4F7FC`, Surface `#FFFFFF`, Text `#0B1426`, Accent `#00A852`. Offer as an option for outdoor-heavy users. Default stays dark.

---

## 2. Typography

**Font:** Noto Sans (Latin + Devanagari, same metrics, fully legible for Hinglish and Hindi labels). Use **Noto Sans Devanagari** for Hindi-script labels if the owner switches language. For numerals, enable tabular figures (`tnum`) so amounts align in columns.

| Token | Size / Line | Weight | Use |
|---|---|---|---|
| `amount-hero` | 40sp / 46sp | Bold 700 | Grand total on New Bill, Home sales total |
| `amount-large` | 28sp / 34sp | Bold 700 | Udhaar balance, bill totals in list headers |
| `amount-row` | 20sp / 26sp | SemiBold 600 | Line-item amounts, list row prices |
| `heading-1` | 24sp / 30sp | Bold 700 | Screen titles |
| `heading-2` | 20sp / 26sp | SemiBold 600 | Section titles, card titles |
| `body-lg` | 18sp / 26sp | Medium 500 | Part names, customer names |
| `body` | 16sp / 22sp | Regular 400 | Secondary text, metadata |
| `label` | 14sp / 18sp | SemiBold 600 | Field labels, chips (never below 14sp) |
| `button` | 18sp | Bold 700 | All button text, uppercase off |

**Rule:** Nothing below 14sp. Labels above fields, not placeholders (placeholders vanish in sunlight).

---

## 3. Component Rules

### Buttons
- **Primary (CTA):** Height 56dp, min width 160dp, radius 14dp, fill `#39FF88`, text `#06100A`, pressed `#22C46A`.
- **BILL FAB (centre tab):** 68dp circle, fill `#39FF88`, icon `₹` + "BILL" label beneath, lifted 12dp above bar with a 4dp Navy Deep ring.
- **Secondary:** Height 52dp, outline 2dp `#39FF88`, text `#39FF88`.
- **Destructive:** Height 52dp, fill `#FF4D5E`, text `#FFFFFF`. Always behind a confirm sheet.
- **Icon button:** 56×56dp hit area, icon 28dp.

### Stepper (quantity)
- Buttons 56×56dp for − and +. Value in `amount-row` centred between them. Long-press to type.

### Cards
- Surface `#14213D`, radius 16dp, padding 16dp, no shadow (shadows vanish in sun). Border 1dp `#2A3F66`.

### List rows
- Min height 72dp. Layout: left = name (`body-lg`) + sub-line (`body`, Mist: part number · brand · rack). Right = amount (`amount-row`) + stock chip. Full row tappable.
- Row separator: 1dp `#2A3F66`, inset 16dp.

### Chips
- Height 40dp, radius 20dp. Selected = fill green, ink text. Unselected = outline Divider, Mist text.

### Search bar
- Height 56dp, sticky at top, radius 14dp, fill `#1C2E50`, border 2dp `#2A3F66`; focused border turns `#39FF88`.
- Mic icon on the right for voice search (Hindi/English). Essential for greasy hands.
- Search is **instant**, starts after 1 character, matches part name, part number, brand, rack, and vehicle model.
- Show up to 20 results, then "aur dikhaao" (show more).
- Keyboard: Show a number-friendly key row when query is numeric.

### Bottom navigation

- Height 72dp (+ safe area). Fill `#14213D`, top border 1dp `#2A3F66`.
- 4 side tabs: icon 26dp + label 14sp below. Active = green icon + label; inactive = Mist.
- Centre BILL FAB as described above.

### Empty states
- Centred illustration (simple line icon, 96dp, Mist), a heading in Hinglish, one primary button.
- Examples: Stock empty → "Pehla part jodo" + [+ Part Add Karo]. No udhaar → "Abhi koi udhaar nahi" + [Customer Jodo]. No bills today → "Aaj abhi koi bill nahi" + [BILL Banao].

### Feedback
- Success: green snackbar, 4s, with Undo where reversible.
- Error: red snackbar, stays until dismissed, plain Hinglish reason.
- Haptic tap on every add-to-bill and save.

---

## 4. Screen Specifications

### 4.1 Home / Dashboard

**Purpose:** Glance at the day, one-tap into the 3 things they do most.

**Layout (top to bottom):**
1. **Header (64dp):** Shop name (`heading-2`), date (`body`, Mist), right: AI assistant button (see below).
2. **AI entry card (full width, 72dp):** Cyan outline, left icon of a sparkle/chat, text "Shop se kuch bhi poocho" (Mist), right arrow. Tapping opens AI Assistant. This is the always-visible entry point.
3. **Hero sales card:** Label "Aaj Ki Sale" (`label`, Mist). Value `amount-hero` in Ivory, e.g. ₹18,450. Under it: "Bills: 12 · Cash ₹6,200 · Udhaar ₹12,250" (`body`).
4. **Quick actions (2×2 grid, each 96dp tall):** "Naya Bill", "Stock Dekho", "Udhaar Khata", "Parts Order". Icon 32dp + label `label`.
5. **Alerts strip:** Amber card "Kam Stock: 7 parts" → tap for filtered list. Red card "Udhaar Overdue: ₹42,300 (5 log)" → tap for Customers filtered.
6. **Recent bills (last 5):** Compact rows, bill no., customer, amount right-aligned.

### 4.2 Stock List

**Top:** Search bar (sticky). Below it, horizontal chip row: `Sab` · `Kam Stock` · `Out of Stock` · `Brand` ▾ · `Vehicle` ▾ · `Rack` ▾.

**Rows (72dp each):**
- Line 1: Part name (`body-lg`).
- Line 2: `#Part No · Brand · Rack B3` (`body`, Mist).
- Line 3 (vehicle compatibility): "Bolero, Scorpio" in Cyan `body`, truncated to one line.
- Right: selling price `amount-row` (₹ 850). Below it, stock chip: "Stock 12" in Mist, or "Kam: 2" in Amber pill, or "Nahi hai" in Red pill.

**FAB:** Single green `+ Part` button, bottom right, 60dp, above bottom bar.

**Sort:** Tap header label to cycle name / stock / price.

### 4.3 Part Detail / Edit

**Header:** Part name (`heading-1`), part number below (`body`). Right: Edit icon (toggles edit mode).

**Blocks (cards):**
1. **Stock card:** Large stock number (`amount-large`, unit "pcs") with stepper ±. "Stock sudharo" button for bulk adjust with reason chip (Purchase / Damage / Count).
2. **Pricing card:** Purchase price, Selling price, Margin shown as "Munafa 28%" in Green. Each field is a numeric keypad input, label above, 56dp tall.
3. **Identification card:** Name, Part No., Brand (dropdown with recently used first), HSN code (auto-filled from category; editable), GST rate chip row (5 · 12 · 18 · 28%).
4. **Location card:** Rack chip picker (A1–F9 grid) plus free text.
5. **Vehicle compatibility:** Chips of vehicle models. "+ Gaadi Jodo" opens a searchable vehicle picker. Chips can be removed with ×.
6. **History:** Last 10 movements (sold, purchased, adjusted) as a timeline list.

**Bottom sticky bar:** [Save] primary, full width, 56dp.

### 4.4 New Bill (the most important screen)

**Goal:** Build a GST bill in under 60 seconds with gloves-on tapping.

**Structure: a single scrollable screen with a sticky bottom summary. No multi-page wizard.**

**Step 1: Customer (top, 64dp row)**
- Tap-to-pick customer. Recent customers appear as chips; tap one to select. "Naya Customer" opens a sheet with name + phone only.
- Selected customer shows name, and a small chip with their current udhaar balance in Amber if non-zero.
- Vehicle (optional): "Gaadi" chip picker. Selecting a vehicle filters part suggestions to compatible parts. This is the single biggest speed-up for the mechanic.

**Step 2: Add parts**
- Sticky search bar directly below customer.
- Typing filters instantly. Results show as a list of compact cards (not dense rows): name, part no., rack, price, stock chip. Tap the card to add 1 unit.
- Once added, the item moves into the cart with quantity stepper visible.
- **Barcode/QR scan** icon on the search bar, for parts that have labels.
- **Recently sold** chips above results for repeat parts.

**Step 3: Cart (line items)**
Each line item is a card, 88dp tall:
- Line 1: Part name (`body-lg`) and delete ×.
- Line 2: Stepper (qty), then rate (`body`), then line total right-aligned in `amount-row`.
- Line 3 (small, Cyan, `body`): "CGST 9% · SGST 9%" for that line, or "IGST 18%" if inter-state.
- Tap the card to edit rate or discount on that line (opens bottom sheet).

**Step 4: Discount**
- A row labelled "Discount" with two chips: `%` and `₹`, and a numeric input. Applies to the whole bill by default; "Line par" toggle to apply per line.

**Step 5: Summary (sticky bottom panel, always visible while scrolling)**

Layout inside a Surface Raised card, 16dp padding:

```
Subtotal            ₹ 4,200
Discount (5%)      −₹   210
Taxable value       ₹ 3,990
CGST 9%             ₹   359
SGST 9%             ₹   359
──────────────────────────
GRAND TOTAL      ₹ 4,708      ← amount-hero, Ivory, bold
```

- Grand total is **always** `amount-hero` (40sp), the largest text on the screen.
- GST breakup is collapsed by default to 2 lines (CGST/SGST or IGST), with a "Breakup" tap to expand HSN-wise table. Keep the summary short so it doesn't cover the cart.
- Panel height ~ 180dp collapsed.

**Step 6: Payment and save**
- Payment mode chips: `Cash` · `UPI` · `Card` · `Udhaar`. Selecting Udhaar requires a customer (blocked otherwise, with a clear message).
- Partial payment: "Kitna mila?" numeric field; remainder auto-goes to udhaar.
- Two buttons side by side, bottom edge:
  - `Save` (secondary, 56dp, left)
  - `Bill Print / Share` (primary, 64dp, right, takes 60% width).

**Rules:**
- Adding a part never clears the search; the user can keep adding.
- Auto-save draft every change; if app closes, resume the draft on reopen.
- Stock below zero is allowed with an Amber warning, not blocked (real shops sell from memory).

### 4.5 Bill History

- Search bar (bill no., customer name, vehicle number). Date chips: `Aaj` · `Kal` · `Is Hafte` · `Custom`.
- Rows (72dp): Bill no. + time (`body`, Mist). Customer name (`body-lg`). Right: total (`amount-row`) and payment chip (Cash/UPI/Udhaar in Green/Cyan/Amber).
- Tap = bill detail: items, GST breakup, print/share/edit buttons. Edit is locked after 24h, with a clear message. **[Juber override: bills stay editable; editing regenerates the PDF.]**

### 4.6 Customers + Udhaar Khata

**Top:** Summary card: "Total Udhaar" `amount-large` in Red if overdue exists, else Ivory. Below: "Is mahine collect karna" in Amber.

**Filter chips:** `Sab` · `Udhaar Wale` · `Overdue` · `Clear`.

**Customer row (72dp):**
- Name (`body-lg`), vehicle/phone as sub-line.
- Right: balance `amount-row`. Red if overdue, Ivory if within term, Green "Clear" if zero.

**Customer detail (ledger):**
- Header card: name, phone (tap to call), balance `amount-hero`-size if balance >0. This is the big number a customer glances at.
- Two giant buttons side by side (64dp): **`Paisa Liya`** (green, receives payment) and **`Udhaar Diya`** (outline, adds new bill). Payment entry is one numeric keypad screen with quick chips ₹500 · ₹1,000 · ₹2,000 · Poora.
- Ledger list: date, description (bill no. or "Payment"), debit/credit amounts. Credit rows in Green, debit rows in Ivory. Running balance on right.
- Share udhaar statement via WhatsApp button (outline, 52dp).

### 4.7 Vehicle Record

Vehicle is identified by registration number, with model and owner.

**Header card:** Reg. number as large chip (`heading-2`), model, owner name, last visit date.

**Tabs (chips):** `Parts` · `Bills` · `Kaam` (service notes).

- **Parts:** Parts this vehicle has used, with last-fitted date and next due hint if known. Tap to re-add to cart.
- **Bills:** Chronological bills for this vehicle, same rows as Bill History.
- **Kaam:** Simple notes list (date, description, odometer optional).

**Primary button at bottom:** `Naya Bill Is Gaadi Par` (primary, full width).

### 4.8 Purchases

**Top:** Button `+ Naya Purchase` (primary, full width, 56dp).

**List of purchase bills:** Supplier name, invoice no., date, total (`amount-row`), and "Stock Mein Daalo" status chip (Green when stock added, Amber when pending).

**New Purchase:** Mirrors New Bill layout (search parts, quantity, purchase price per unit). Step-based is not needed; use the same single-screen pattern. Summary shows Total Purchase and GST Input Credit separately.

**Supplier picker:** Recent suppliers as chips; "Naya Supplier" opens name + GSTIN field.

### 4.9 Reports + GST Summary

**Top:** Month selector with left/right arrows (`heading-2`, e.g. "Nov 2026"), 64dp arrows.

**Summary cards (stacked, each full width):**
1. **Sales:** `amount-large` total, comparison vs last month as "▲ 12%" in Green or "▼ 4%" in Red.
2. **Purchases:** `amount-large` total.
3. **Profit (estimated):** `amount-large`, Green if positive.
4. **GST Payable:** output CGST+SGST+IGST minus input credit, `amount-large`, in a bordered Cyan card.

**Charts:** One simple bar chart (daily sales) with bars in Green and the average line in Mist. No pie charts (hard to read in sun).

**GST table:** Rate-wise breakup (5%, 12%, 18%, 28%) with taxable value, CGST, SGST, IGST columns. Table cells use `body` with `amount-row` for numbers. Horizontally scrollable on phone.

**Export row:** `PDF` · `Excel` · `GSTR-1 JSON` as three outline buttons (52dp).

### 4.10 AI Assistant Chat

**Purpose:** Answer questions from the shop's own data. Examples: "Aaj kitna bika?", "Mahindra Bolero ka clutch plate kitna stock mein hai?", "Ramesh ka udhaar kitna hai?"

**Header:** Title "Shop Sahayak" (`heading-2`), subtitle "Aapke data se jawab" (`body`, Mist). Small cyan "On-device" badge to build trust.

**Input:** Bottom docked text field, 56dp, with mic button (large, 56dp) on the right. Voice is the primary method for greasy hands. Send button appears when text is present.

**Message bubbles:**
- User: right-aligned, fill `#1C2E50`, text Ivory.
- Assistant: left-aligned, Surface card, Cyan left border 3dp.
- Answers with numbers render amounts as `amount-row` inline, so ₹ values stand out.

**Results inside answers:** Tappable result cards (part, customer, bill) that open the matching screen. This turns answers into navigation.

**Suggested prompts (chips above input, on empty state):**
- "Aaj ki sale"
- "Kam stock kya hai?"
- "Udhaar wale log"
- "Is mahine GST kitna?"

**Empty state:** Mic icon in Cyan at centre (96dp), "Bolo ya likho" heading, the suggestion chips below.

### 4.11 Settings / Shop Profile

**Sections as list rows (each 64dp, chevron right):**
1. **Dukaan ki Jaankari:** Shop name, address, GSTIN, phone, logo. Shown on bills.
2. **Bill Settings:** Bill number prefix, default GST type (CGST+SGST / IGST), HSN default, print paper size (58mm / A4), footer text.
3. **Printer:** Paired Bluetooth printer status (green dot = connected), test print button.
4. **Display:** Theme toggle `Dark` / `Sunlight`. Font size slider (Normal / Bada / Sabse Bada). Language `Hinglish` / `Hindi` / `English`.
5. **Backup:** Last backup time, Backup Now (primary), Restore (secondary, with confirm).
6. **Staff:** Add worker, role chips (Owner / Counter / Mechanic). Mechanics see Stock and Vehicle only, no reports.
7. **Account:** Logout, app version.

**Font size note:** Scaling text up shifts layouts. Test at 1.3× so the bill summary still fits.

---

## 5. Desktop App (Windows)

**Breakpoint:** Window ≥ 1024dp. Below that, use the mobile layout.

**Navigation:** Left sidebar 240dp, fill `#0E1A30`, with the same five destinations as icon+label rows (Home, Stock, Naya Bill, Customers, Reports) plus AI Sahayak and Settings at the bottom. The BILL FAB becomes a full-width green "Naya Bill (F2)" button at the top of the sidebar. The bottom bar is removed.

**New Bill on desktop: three-column layout, the key adaptation:**
- **Left (flex, ~40%):** Search results grid (3 columns of part cards), with customer and vehicle pickers stacked on top.
- **Centre (flex, ~35%):** Cart with line items in full rows.
- **Right (fixed 340dp):** Sticky summary panel with grand total at `amount-hero`, GST breakup always expanded, payment and save buttons.

**Keyboard shortcuts (critical on desktop):**
- `F2` new bill, `F3` search stock, `F4` customer, `F9` save, `F10` print, `Ctrl+Enter` add highlighted part.
- Search field auto-focused on screen open.
- Number keys in quantity field, Tab cycles through fields.

**Tables:** Stock, Bills, Ledger, and GST use dense data tables (row height 48dp, body 15sp). Sortable column headers, sticky header, column resize.

**Window behaviour:** Min window 900×600. Summary panel never collapses. Dialogs centred, max width 560dp.

**Mouse vs touch:** Hover states on all rows and buttons (Surface Raised). Right-click context menu on rows: Edit, Duplicate, Print, Delete.

**Printing:** Desktop has direct A4 and thermal printer dialogs. Bill preview is a full-window overlay.

---

## 6. Five Design Mistakes to Avoid

1. **Light grey text on navy.** It looks elegant indoors and disappears in the sun. Keep labels Mist `#B8C7E0` or brighter, and never put information in Slate `#6B7FA3`.

2. **Tiny icon-only buttons and dense tables on the phone.** Greasy thumbs miss 32dp targets. Every action needs a 56dp minimum and, where ambiguous, a text label. Don't cram stock rows with four columns on mobile; use the two-line row.

3. **Making the grand total small or buried.** A mechanic checks "kitna hua?" with a glance. If the total is below the fold, or the same size as line-item text, they scroll and lose their place. Keep the sticky summary and the 40sp total always visible.

4. **Forcing typing and English.** Typing "Mahindra Bolero clutch plate" on a greasy screen fails. Offer voice search, vehicle pre-filter, recent-part chips, and Hinglish labels. A wizard that asks for the GST rate, then the HSN, then the discount, one screen at a time, slows the bill down; keep it on one screen.

5. **Blocking the sale.** Real shops sell before the stock register catches up. Hard-blocking on zero stock or a missing customer for cash sales causes the owner to abandon the app. Warn in Amber, let them save, and log the mismatch for later review. Likewise, don't hide Udhaar behind several confirmations; make the Udhaar payment mode one tap, with a clear customer-required message only where it's actually needed.

"""DukanManager Desktop — SQLite data layer.

Android (Room) wala hi data model hai — dekho repo root ki DATA_MODEL.md.
Saare "kaam ke niyam" (bill banana, stock-in, udhaar) Android ke ShopRepository
jaise hi yahan hain, taaki dono variants ka vyavhaar ek jaisa rahe.

Sirf Python standard library (sqlite3) — koi bahari dependency nahi.
"""

import sqlite3
import time
import uuid
from datetime import datetime, time as dtime, timedelta

import gst as gst_calc

TABLES = ("shop_profile", "parts", "purchases", "bills", "bill_items",
          "customers", "vehicles", "ledger")

PROFILE_REMOTE_ID = "profile"


def now_ms() -> int:
    return int(time.time() * 1000)


def new_remote_id() -> str:
    return str(uuid.uuid4())


def connect(db_path: str) -> sqlite3.Connection:
    conn = sqlite3.connect(db_path)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA foreign_keys = ON")
    init_db(conn)
    return conn


def init_db(conn: sqlite3.Connection) -> None:
    conn.executescript(
        """
        CREATE TABLE IF NOT EXISTS shop_profile (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            remote_id TEXT UNIQUE NOT NULL,
            shop_name TEXT DEFAULT 'Apni Dukaan',
            owner_name TEXT DEFAULT '',
            address TEXT DEFAULT '',
            phone TEXT DEFAULT '',
            gstin TEXT DEFAULT '',
            updated_at INTEGER NOT NULL,
            deleted INTEGER DEFAULT 0,
            synced INTEGER DEFAULT 0
        );
        CREATE TABLE IF NOT EXISTS parts (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            remote_id TEXT UNIQUE NOT NULL,
            name TEXT NOT NULL,
            part_number TEXT DEFAULT '',
            brand TEXT DEFAULT '',
            vehicle_company TEXT DEFAULT '',
            vehicle_model TEXT DEFAULT '',
            rack_location TEXT DEFAULT '',
            hsn_code TEXT DEFAULT '',
            gst_rate REAL DEFAULT 18,
            price REAL DEFAULT 0,
            cost_price REAL DEFAULT 0,
            quantity INTEGER DEFAULT 0,
            low_stock_at INTEGER DEFAULT 2,
            updated_at INTEGER NOT NULL,
            deleted INTEGER DEFAULT 0,
            synced INTEGER DEFAULT 0
        );
        CREATE TABLE IF NOT EXISTS purchases (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            remote_id TEXT UNIQUE NOT NULL,
            supplier_name TEXT NOT NULL,
            part_remote_id TEXT,
            part_name TEXT DEFAULT '',
            quantity INTEGER DEFAULT 0,
            purchase_price REAL DEFAULT 0,
            gst_rate REAL DEFAULT 18,
            gst_amount REAL DEFAULT 0,
            total_cost REAL DEFAULT 0,
            created_at INTEGER NOT NULL,
            updated_at INTEGER NOT NULL,
            deleted INTEGER DEFAULT 0,
            synced INTEGER DEFAULT 0
        );
        CREATE TABLE IF NOT EXISTS customers (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            remote_id TEXT UNIQUE NOT NULL,
            name TEXT NOT NULL,
            phone TEXT DEFAULT '',
            gstin TEXT DEFAULT '',
            vehicle_number TEXT DEFAULT '',
            vehicle_model TEXT DEFAULT '',
            address TEXT DEFAULT '',
            notes TEXT DEFAULT '',
            updated_at INTEGER NOT NULL,
            deleted INTEGER DEFAULT 0,
            synced INTEGER DEFAULT 0
        );
        CREATE TABLE IF NOT EXISTS vehicles (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            remote_id TEXT UNIQUE NOT NULL,
            vehicle_number TEXT NOT NULL,
            company TEXT DEFAULT '',
            model TEXT DEFAULT '',
            customer_remote_id TEXT,
            customer_name TEXT DEFAULT '',
            notes TEXT DEFAULT '',
            updated_at INTEGER NOT NULL,
            deleted INTEGER DEFAULT 0,
            synced INTEGER DEFAULT 0
        );
        CREATE TABLE IF NOT EXISTS bills (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            remote_id TEXT UNIQUE NOT NULL,
            bill_number INTEGER DEFAULT 0,
            customer_remote_id TEXT,
            customer_name TEXT DEFAULT 'Walk-in',
            customer_gstin TEXT DEFAULT '',
            vehicle_remote_id TEXT,
            vehicle_number TEXT DEFAULT '',
            vehicle_model TEXT DEFAULT '',
            shop_gstin TEXT DEFAULT '',
            subtotal REAL DEFAULT 0,
            discount_type TEXT DEFAULT 'FLAT',
            discount REAL DEFAULT 0,
            price_includes_gst INTEGER DEFAULT 0,
            sale_type TEXT DEFAULT 'INTRA',
            taxable_value REAL DEFAULT 0,
            cgst_amount REAL DEFAULT 0,
            sgst_amount REAL DEFAULT 0,
            igst_amount REAL DEFAULT 0,
            gst_total REAL DEFAULT 0,
            round_off REAL DEFAULT 0,
            total REAL DEFAULT 0,
            cost_total REAL DEFAULT 0,
            profit REAL DEFAULT 0,
            paid_amount REAL DEFAULT 0,
            created_at INTEGER NOT NULL,
            updated_at INTEGER NOT NULL,
            deleted INTEGER DEFAULT 0,
            synced INTEGER DEFAULT 0
        );
        CREATE TABLE IF NOT EXISTS bill_items (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            remote_id TEXT UNIQUE NOT NULL,
            bill_remote_id TEXT NOT NULL,
            product_remote_id TEXT,
            product_name TEXT DEFAULT '',
            hsn_code TEXT DEFAULT '',
            gst_rate REAL DEFAULT 0,
            price REAL DEFAULT 0,
            cost_price REAL DEFAULT 0,
            quantity INTEGER DEFAULT 1,
            line_total REAL DEFAULT 0,
            taxable_amount REAL DEFAULT 0,
            tax_amount REAL DEFAULT 0,
            updated_at INTEGER NOT NULL,
            deleted INTEGER DEFAULT 0,
            synced INTEGER DEFAULT 0
        );
        CREATE TABLE IF NOT EXISTS ledger (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            remote_id TEXT UNIQUE NOT NULL,
            customer_remote_id TEXT NOT NULL,
            type TEXT NOT NULL DEFAULT 'UDHAAR',
            amount REAL DEFAULT 0,
            note TEXT DEFAULT '',
            bill_remote_id TEXT,
            created_at INTEGER NOT NULL,
            updated_at INTEGER NOT NULL,
            deleted INTEGER DEFAULT 0,
            synced INTEGER DEFAULT 0
        );
        CREATE TABLE IF NOT EXISTS meta (
            key TEXT PRIMARY KEY,
            value TEXT
        );
        """
    )
    conn.commit()


# ---------------- meta (sync state: uid, tokens, last_pull) ----------------

def get_meta(conn, key, default=None):
    row = conn.execute("SELECT value FROM meta WHERE key = ?", (key,)).fetchone()
    return row["value"] if row else default


def set_meta(conn, key, value):
    conn.execute(
        "INSERT INTO meta (key, value) VALUES (?, ?) "
        "ON CONFLICT(key) DO UPDATE SET value = excluded.value",
        (key, value),
    )
    conn.commit()


# ---------------- generic helpers ----------------

def _rows(conn, sql, params=()):
    return [dict(r) for r in conn.execute(sql, params).fetchall()]


def _row(conn, sql, params=()):
    r = conn.execute(sql, params).fetchone()
    return dict(r) if r else None


def soft_delete(conn, table, remote_id):
    assert table in TABLES
    conn.execute(
        f"UPDATE {table} SET deleted = 1, synced = 0, updated_at = ? WHERE remote_id = ?",
        (now_ms(), remote_id),
    )
    conn.commit()


# ---------------- shop profile (ek hi record) ----------------

def get_profile(conn):
    """Profile na ho to placeholder ('Apni Dukaan') bana kar do."""
    row = _row(conn, "SELECT * FROM shop_profile LIMIT 1")
    if row:
        return row
    ts = now_ms()
    conn.execute(
        """INSERT INTO shop_profile (remote_id, shop_name, owner_name, address, phone,
           gstin, updated_at, deleted, synced)
           VALUES (?, 'Apni Dukaan', '', '', '', '', ?, 0, 0)""",
        (PROFILE_REMOTE_ID, ts),
    )
    conn.commit()
    return _row(conn, "SELECT * FROM shop_profile LIMIT 1")


def save_profile(conn, profile):
    ts = now_ms()
    conn.execute(
        """UPDATE shop_profile SET shop_name=?, owner_name=?, address=?, phone=?,
           gstin=?, updated_at=?, synced=0 WHERE remote_id=?""",
        (
            profile.get("shop_name", "Apni Dukaan"), profile.get("owner_name", ""),
            profile.get("address", ""), profile.get("phone", ""),
            profile.get("gstin", ""), ts, PROFILE_REMOTE_ID,
        ),
    )
    conn.commit()
    return get_profile(conn)


# ---------------- parts ----------------

def list_parts(conn, include_deleted=False):
    where = "" if include_deleted else "WHERE deleted = 0"
    return _rows(conn, f"SELECT * FROM parts {where} ORDER BY name ASC")


def get_part(conn, remote_id):
    return _row(conn, "SELECT * FROM parts WHERE remote_id = ?", (remote_id,))


def save_part(conn, part):
    """part: dict. remote_id ho to update, warna naya banta hai. Bana record wapas."""
    ts = now_ms()
    if part.get("remote_id"):
        conn.execute(
            """UPDATE parts SET name=?, part_number=?, brand=?, vehicle_company=?,
               vehicle_model=?, rack_location=?, hsn_code=?, gst_rate=?, price=?,
               cost_price=?, quantity=?, low_stock_at=?, updated_at=?, synced=0
               WHERE remote_id=?""",
            (
                part["name"], part.get("part_number", ""), part.get("brand", ""),
                part.get("vehicle_company", ""), part.get("vehicle_model", ""),
                part.get("rack_location", ""), part.get("hsn_code", ""),
                float(part.get("gst_rate", 18)), float(part.get("price", 0)),
                float(part.get("cost_price", 0)), int(part.get("quantity", 0)),
                int(part.get("low_stock_at", 2)), ts, part["remote_id"],
            ),
        )
        rid = part["remote_id"]
    else:
        rid = new_remote_id()
        conn.execute(
            """INSERT INTO parts (remote_id, name, part_number, brand, vehicle_company,
               vehicle_model, rack_location, hsn_code, gst_rate, price, cost_price,
               quantity, low_stock_at, updated_at, deleted, synced)
               VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,0,0)""",
            (
                rid, part["name"], part.get("part_number", ""), part.get("brand", ""),
                part.get("vehicle_company", ""), part.get("vehicle_model", ""),
                part.get("rack_location", ""), part.get("hsn_code", ""),
                float(part.get("gst_rate", 18)), float(part.get("price", 0)),
                float(part.get("cost_price", 0)), int(part.get("quantity", 0)),
                int(part.get("low_stock_at", 2)), ts,
            ),
        )
    conn.commit()
    return get_part(conn, rid)


def adjust_stock(conn, remote_id, delta):
    part = get_part(conn, remote_id)
    if not part:
        return None
    # Stock minus me ja sakta hai (UI spec: sale kabhi block nahi — sirf amber chetaavni).
    new_qty = part["quantity"] + delta
    conn.execute(
        "UPDATE parts SET quantity = ?, updated_at = ?, synced = 0 WHERE remote_id = ?",
        (new_qty, now_ms(), remote_id),
    )
    conn.commit()
    return get_part(conn, remote_id)


def low_stock(conn):
    return _rows(
        conn,
        "SELECT * FROM parts WHERE deleted = 0 AND quantity <= low_stock_at ORDER BY quantity ASC",
    )


# ---------------- purchases (stock-in) ----------------

def record_purchase(conn, supplier_name, part_remote_id, quantity, purchase_price, gst_rate=None):
    """Purchase entry + part ka stock badhana + cost_price update — ek transaction me.
    GST input credit ke liye: gst_amount = qty x price x rate% (gst.py)."""
    part = get_part(conn, part_remote_id)
    if not part:
        raise ValueError("Part nahi mila")
    if gst_rate is None:
        gst_rate = float(part.get("gst_rate") or 18)
    ts = now_ms()
    rid = new_remote_id()
    total = quantity * purchase_price
    gst_amount = gst_calc.purchase_gst(quantity, purchase_price, gst_rate)
    with conn:
        conn.execute(
            """INSERT INTO purchases (remote_id, supplier_name, part_remote_id, part_name,
               quantity, purchase_price, gst_rate, gst_amount, total_cost, created_at,
               updated_at, deleted, synced)
               VALUES (?,?,?,?,?,?,?,?,?,?,?,0,0)""",
            (rid, supplier_name, part_remote_id, part["name"], quantity,
             purchase_price, gst_rate, gst_amount, total, ts, ts),
        )
        conn.execute(
            "UPDATE parts SET quantity = quantity + ?, cost_price = ?, updated_at = ?, synced = 0 "
            "WHERE remote_id = ?",
            (quantity, purchase_price, ts, part_remote_id),
        )
    return _row(conn, "SELECT * FROM purchases WHERE remote_id = ?", (rid,))


def list_purchases(conn):
    return _rows(conn, "SELECT * FROM purchases WHERE deleted = 0 ORDER BY created_at DESC")


# ---------------- customers ----------------

def list_customers(conn):
    return _rows(conn, "SELECT * FROM customers WHERE deleted = 0 ORDER BY name ASC")


def get_customer(conn, remote_id):
    return _row(conn, "SELECT * FROM customers WHERE remote_id = ?", (remote_id,))


def save_customer(conn, customer):
    ts = now_ms()
    if customer.get("remote_id"):
        conn.execute(
            """UPDATE customers SET name=?, phone=?, gstin=?, vehicle_number=?, vehicle_model=?,
               address=?, notes=?, updated_at=?, synced=0 WHERE remote_id=?""",
            (
                customer["name"], customer.get("phone", ""), customer.get("gstin", ""),
                customer.get("vehicle_number", ""), customer.get("vehicle_model", ""),
                customer.get("address", ""), customer.get("notes", ""),
                ts, customer["remote_id"],
            ),
        )
        rid = customer["remote_id"]
    else:
        rid = new_remote_id()
        conn.execute(
            """INSERT INTO customers (remote_id, name, phone, gstin, vehicle_number, vehicle_model,
               address, notes, updated_at, deleted, synced)
               VALUES (?,?,?,?,?,?,?,?,?,0,0)""",
            (
                rid, customer["name"], customer.get("phone", ""), customer.get("gstin", ""),
                customer.get("vehicle_number", ""), customer.get("vehicle_model", ""),
                customer.get("address", ""), customer.get("notes", ""), ts,
            ),
        )
    conn.commit()
    return get_customer(conn, rid)


# ---------------- vehicles ----------------

def list_vehicles(conn):
    return _rows(conn, "SELECT * FROM vehicles WHERE deleted = 0 ORDER BY vehicle_number ASC")


def get_vehicle(conn, remote_id):
    return _row(conn, "SELECT * FROM vehicles WHERE remote_id = ?", (remote_id,))


def save_vehicle(conn, vehicle):
    ts = now_ms()
    if vehicle.get("remote_id"):
        conn.execute(
            """UPDATE vehicles SET vehicle_number=?, company=?, model=?,
               customer_remote_id=?, customer_name=?, notes=?, updated_at=?, synced=0
               WHERE remote_id=?""",
            (
                vehicle["vehicle_number"], vehicle.get("company", ""),
                vehicle.get("model", ""), vehicle.get("customer_remote_id"),
                vehicle.get("customer_name", ""), vehicle.get("notes", ""),
                ts, vehicle["remote_id"],
            ),
        )
        rid = vehicle["remote_id"]
    else:
        rid = new_remote_id()
        conn.execute(
            """INSERT INTO vehicles (remote_id, vehicle_number, company, model,
               customer_remote_id, customer_name, notes, updated_at, deleted, synced)
               VALUES (?,?,?,?,?,?,?,?,0,0)""",
            (
                rid, vehicle["vehicle_number"], vehicle.get("company", ""),
                vehicle.get("model", ""), vehicle.get("customer_remote_id"),
                vehicle.get("customer_name", ""), vehicle.get("notes", ""), ts,
            ),
        )
    conn.commit()
    return get_vehicle(conn, rid)


def bills_for_vehicle(conn, vehicle_remote_id):
    return _rows(
        conn,
        "SELECT * FROM bills WHERE deleted = 0 AND vehicle_remote_id = ? ORDER BY created_at DESC",
        (vehicle_remote_id,),
    )


# ---------------- ledger / udhaar ----------------

def add_ledger_entry(conn, customer_remote_id, entry_type, amount, note="", bill_remote_id=None):
    ts = now_ms()
    rid = new_remote_id()
    conn.execute(
        """INSERT INTO ledger (remote_id, customer_remote_id, type, amount, note,
           bill_remote_id, created_at, updated_at, deleted, synced)
           VALUES (?,?,?,?,?,?,?,?,0,0)""",
        (rid, customer_remote_id, entry_type, float(amount), note, bill_remote_id, ts, ts),
    )
    conn.commit()
    return _row(conn, "SELECT * FROM ledger WHERE remote_id = ?", (rid,))


def ledger_for_customer(conn, customer_remote_id):
    return _rows(
        conn,
        "SELECT * FROM ledger WHERE deleted = 0 AND customer_remote_id = ? ORDER BY created_at DESC",
        (customer_remote_id,),
    )


def customer_balance(conn, customer_remote_id):
    row = conn.execute(
        """SELECT COALESCE(SUM(CASE WHEN type = 'UDHAAR' THEN amount ELSE -amount END), 0) AS bal
           FROM ledger WHERE deleted = 0 AND customer_remote_id = ?""",
        (customer_remote_id,),
    ).fetchone()
    return float(row["bal"])


def all_balances(conn):
    rows = conn.execute(
        """SELECT customer_remote_id, COALESCE(SUM(CASE WHEN type = 'UDHAAR' THEN amount ELSE -amount END), 0) AS bal
           FROM ledger WHERE deleted = 0 GROUP BY customer_remote_id"""
    ).fetchall()
    return {r["customer_remote_id"]: float(r["bal"]) for r in rows}


def total_outstanding(conn):
    row = conn.execute(
        """SELECT COALESCE(SUM(CASE WHEN type = 'UDHAAR' THEN amount ELSE -amount END), 0) AS bal
           FROM ledger WHERE deleted = 0"""
    ).fetchone()
    return float(row["bal"])


# ---------------- billing ----------------

def _prepare_lines(conn, lines):
    """lines: [(part_remote_id, qty)] -> gst.calculate_bill ke input dicts + part rows."""
    prepared = []
    for part_remote_id, qty in lines:
        part = get_part(conn, part_remote_id)
        if not part:
            raise ValueError("Ek part nahi mila — bill ruka")
        prepared.append({
            "name": part["name"], "hsn_code": part["hsn_code"] or "",
            "gst_rate": float(part["gst_rate"] or 0), "unit_price": float(part["price"]),
            "unit_cost": float(part["cost_price"]), "quantity": qty,
            "_part": part,
        })
    return prepared


def _insert_bill_lines(conn, bill_rid, prepared, calc, ts):
    for item, result in zip(prepared, calc["lines"]):
        part = item["_part"]
        conn.execute(
            """INSERT INTO bill_items (remote_id, bill_remote_id, product_remote_id,
               product_name, hsn_code, gst_rate, price, cost_price, quantity, line_total,
               taxable_amount, tax_amount, updated_at, deleted, synced)
               VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,0,0)""",
            (new_remote_id(), bill_rid, part["remote_id"], part["name"],
             part["hsn_code"] or "", float(part["gst_rate"] or 0), float(part["price"]),
             float(part["cost_price"]), item["quantity"], result["line_total"],
             result["taxable_amount"], result["tax_amount"], ts),
        )
        conn.execute(
            "UPDATE parts SET quantity = quantity - ?, updated_at = ?, synced = 0 "
            "WHERE remote_id = ?",
            (item["quantity"], ts, part["remote_id"]),
        )


def _insert_udhaar(conn, customer, bill_number, bill_rid, amount, ts):
    conn.execute(
        """INSERT INTO ledger (remote_id, customer_remote_id, type, amount, note,
           bill_remote_id, created_at, updated_at, deleted, synced)
           VALUES (?,?,?,?,?,?,?,?,0,0)""",
        (new_remote_id(), customer["remote_id"], "UDHAAR", amount,
         f"Bill #{bill_number} ka udhaar", bill_rid, ts, ts),
    )


def create_bill(conn, lines, customer=None, discount_type="FLAT", discount_value=0.0,
                paid_amount=None, sale_type="INTRA", price_includes_gst=False,
                vehicle=None, vehicle_number="", vehicle_model=""):
    """lines: [(part_remote_id, quantity), ...]. GST hisaab gst.calculate_bill se
    (Android GstCalculator jaisa hi). Header+lines save, stock ghatana,
    bacha udhaar ledger me (graahak ho tab)."""
    if not lines:
        raise ValueError("Bill ke liye kam se kam ek part chahiye")
    ts = now_ms()
    prepared = _prepare_lines(conn, lines)
    calc = gst_calc.calculate_bill(prepared, discount_type, discount_value,
                                   sale_type, price_includes_gst)
    total = calc["grand_total"]
    paid = total if paid_amount is None else min(max(paid_amount, 0.0), total)

    row = conn.execute("SELECT COALESCE(MAX(bill_number), 0) AS m FROM bills").fetchone()
    bill_number = row["m"] + 1
    bill_rid = new_remote_id()
    profile = get_profile(conn)
    cust_rid = customer["remote_id"] if customer else None
    cust_name = customer["name"] if customer else "Walk-in"
    cust_gstin = customer.get("gstin", "") if customer else ""
    veh_rid = vehicle["remote_id"] if vehicle else None
    v_number = vehicle_number or (vehicle["vehicle_number"] if vehicle else "") \
        or (customer["vehicle_number"] if customer else "")
    v_model = vehicle_model or (
        " ".join(x for x in [vehicle.get("company", ""), vehicle.get("model", "")] if x)
        if vehicle else ""
    ) or (customer["vehicle_model"] if customer else "")

    with conn:
        conn.execute(
            """INSERT INTO bills (remote_id, bill_number, customer_remote_id, customer_name,
               customer_gstin, vehicle_remote_id, vehicle_number, vehicle_model, shop_gstin,
               subtotal, discount_type, discount, price_includes_gst, sale_type, taxable_value,
               cgst_amount, sgst_amount, igst_amount, gst_total, round_off, total, cost_total,
               profit, paid_amount, created_at, updated_at, deleted, synced)
               VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,0,0)""",
            (bill_rid, bill_number, cust_rid, cust_name, cust_gstin, veh_rid, v_number,
             v_model, profile["gstin"], calc["subtotal"], discount_type,
             calc["discount_amount"], 1 if price_includes_gst else 0, sale_type,
             calc["taxable_value"], calc["cgst_amount"], calc["sgst_amount"],
             calc["igst_amount"], calc["gst_total"], calc["round_off"], total,
             calc["cost_total"], calc["profit"], paid, ts, ts),
        )
        _insert_bill_lines(conn, bill_rid, prepared, calc, ts)
        udhaar = total - paid
        if udhaar > 0 and customer:
            _insert_udhaar(conn, customer, bill_number, bill_rid, udhaar, ts)
    return _row(conn, "SELECT * FROM bills WHERE remote_id = ?", (bill_rid,))


def update_bill(conn, bill_remote_id, lines, customer=None, discount_type="FLAT",
                discount_value=0.0, paid_amount=None, sale_type="INTRA",
                price_includes_gst=False, vehicle=None, vehicle_number="",
                vehicle_model=""):
    """Bill EDIT — Android updateBill jaisa: purani lines ka stock wapas + soft-delete,
    purani udhaar entry soft-delete, naya GST hisaab, nayi lines + udhaar.
    Bill number/taarikh nahi badalti."""
    original = _row(conn, "SELECT * FROM bills WHERE remote_id = ?", (bill_remote_id,))
    if not original:
        raise ValueError("Bill nahi mila")
    if not lines:
        raise ValueError("Bill ke liye kam se kam ek part chahiye")
    ts = now_ms()
    prepared = _prepare_lines(conn, lines)
    calc = gst_calc.calculate_bill(prepared, discount_type, discount_value,
                                   sale_type, price_includes_gst)
    total = calc["grand_total"]
    paid = total if paid_amount is None else min(max(paid_amount, 0.0), total)
    profile = get_profile(conn)
    cust_rid = customer["remote_id"] if customer else original["customer_remote_id"]
    cust_name = customer["name"] if customer else original["customer_name"]
    cust_gstin = customer.get("gstin", "") if customer else original["customer_gstin"]
    veh_rid = vehicle["remote_id"] if vehicle else original["vehicle_remote_id"]
    v_number = vehicle_number or original["vehicle_number"]
    v_model = vehicle_model or original["vehicle_model"]

    with conn:
        for old in bill_items(conn, bill_remote_id):
            if old["product_remote_id"]:
                conn.execute(
                    "UPDATE parts SET quantity = quantity + ?, updated_at = ?, synced = 0 "
                    "WHERE remote_id = ?",
                    (old["quantity"], ts, old["product_remote_id"]),
                )
            conn.execute(
                "UPDATE bill_items SET deleted = 1, synced = 0, updated_at = ? WHERE remote_id = ?",
                (ts, old["remote_id"]),
            )
        conn.execute(
            "UPDATE ledger SET deleted = 1, synced = 0, updated_at = ? "
            "WHERE bill_remote_id = ? AND deleted = 0",
            (ts, bill_remote_id),
        )
        conn.execute(
            """UPDATE bills SET customer_remote_id=?, customer_name=?, customer_gstin=?,
               vehicle_remote_id=?, vehicle_number=?, vehicle_model=?, shop_gstin=?,
               subtotal=?, discount_type=?, discount=?, price_includes_gst=?, sale_type=?,
               taxable_value=?, cgst_amount=?, sgst_amount=?, igst_amount=?, gst_total=?,
               round_off=?, total=?, cost_total=?, profit=?, paid_amount=?,
               updated_at=?, synced=0 WHERE remote_id=?""",
            (cust_rid, cust_name, cust_gstin, veh_rid, v_number, v_model,
             profile["gstin"], calc["subtotal"], discount_type, calc["discount_amount"],
             1 if price_includes_gst else 0, sale_type, calc["taxable_value"],
             calc["cgst_amount"], calc["sgst_amount"], calc["igst_amount"],
             calc["gst_total"], calc["round_off"], total, calc["cost_total"],
             calc["profit"], paid, ts, bill_remote_id),
        )
        _insert_bill_lines(conn, bill_remote_id, prepared, calc, ts)
        udhaar = total - paid
        cust_row = customer or (get_customer(conn, cust_rid) if cust_rid else None)
        if udhaar > 0 and cust_row:
            _insert_udhaar(conn, cust_row, original["bill_number"], bill_remote_id, udhaar, ts)
    return _row(conn, "SELECT * FROM bills WHERE remote_id = ?", (bill_remote_id,))


def get_bill(conn, remote_id):
    return _row(conn, "SELECT * FROM bills WHERE remote_id = ?", (remote_id,))


def list_bills(conn, from_ms=None, to_ms=None):
    if from_ms is not None and to_ms is not None:
        return _rows(
            conn,
            "SELECT * FROM bills WHERE deleted = 0 AND created_at >= ? AND created_at < ? "
            "ORDER BY created_at DESC",
            (from_ms, to_ms),
        )
    return _rows(conn, "SELECT * FROM bills WHERE deleted = 0 ORDER BY created_at DESC")


def bill_items(conn, bill_remote_id):
    return _rows(
        conn,
        "SELECT * FROM bill_items WHERE deleted = 0 AND bill_remote_id = ? ORDER BY id ASC",
        (bill_remote_id,),
    )


# ---------------- report ----------------

def day_range(day_millis):
    dt = datetime.fromtimestamp(day_millis / 1000)
    start = datetime.combine(dt.date(), dtime.min)
    end = start + timedelta(days=1)
    return int(start.timestamp() * 1000), int(end.timestamp() * 1000)


def daily_report(conn, day_millis):
    from_ms, to_ms = day_range(day_millis)
    bills = list_bills(conn, from_ms, to_ms)
    row = conn.execute(
        """SELECT COALESCE(SUM(amount), 0) AS s FROM ledger
           WHERE deleted = 0 AND type = 'PAYMENT' AND created_at >= ? AND created_at < ?""",
        (from_ms, to_ms),
    ).fetchone()
    return {
        "total_sales": sum(b["total"] for b in bills),
        "cash_received": sum(b["paid_amount"] for b in bills),
        "udhaar_given": sum(max(0.0, b["total"] - b["paid_amount"]) for b in bills),
        "bill_count": len(bills),
        "payments_received": float(row["s"]),
        "profit": sum(b["profit"] for b in bills),
        "gst_collected": sum(b["gst_total"] for b in bills),
        "bills": bills,
    }


def month_range(any_millis):
    dt = datetime.fromtimestamp(any_millis / 1000)
    start = datetime(dt.year, dt.month, 1)
    if dt.month == 12:
        end = datetime(dt.year + 1, 1, 1)
    else:
        end = datetime(dt.year, dt.month + 1, 1)
    return int(start.timestamp() * 1000), int(end.timestamp() * 1000)


def monthly_gst_report(conn, any_millis):
    """GSTR-style mahine ka summary: sales par GST (output) - kharid par GST (input)."""
    from_ms, to_ms = month_range(any_millis)
    bills = list_bills(conn, from_ms, to_ms)
    purchases = _rows(
        conn,
        "SELECT * FROM purchases WHERE deleted = 0 AND created_at >= ? AND created_at < ?",
        (from_ms, to_ms),
    )
    collected = sum(b["gst_total"] for b in bills)
    paid = sum(p["gst_amount"] for p in purchases)
    return {
        "gst_collected": collected,
        "gst_paid": paid,
        "net_payable": collected - paid,
        "total_sales": sum(b["total"] for b in bills),
        "profit": sum(b["profit"] for b in bills),
        "bill_count": len(bills),
    }


# ---------------- sync support ----------------

def get_unsynced(conn, table):
    assert table in TABLES
    return _rows(conn, f"SELECT * FROM {table} WHERE synced = 0")


def mark_synced(conn, table, remote_id):
    assert table in TABLES
    conn.execute(f"UPDATE {table} SET synced = 1 WHERE remote_id = ?", (remote_id,))
    conn.commit()


def apply_remote(conn, table, record):
    """Cloud se aaya record local me lagao — last-write-wins (updated_at bada = jeeta).
    record: DATA_MODEL ke fields wala dict (remote_id lazmi). Local `id` nahi badalta."""
    assert table in TABLES
    rid = record["remote_id"]
    local = _row(conn, f"SELECT * FROM {table} WHERE remote_id = ?", (rid,))
    if local and local["updated_at"] >= record.get("updated_at", 0):
        return False
    cols = [k for k in record.keys() if k != "id"]
    if local:
        assignments = ", ".join(f"{c} = ?" for c in cols if c != "remote_id")
        values = [record[c] for c in cols if c != "remote_id"]
        conn.execute(
            f"UPDATE {table} SET {assignments}, synced = 1 WHERE remote_id = ?",
            (*values, rid),
        )
    else:
        placeholders = ", ".join("?" for _ in cols)
        conn.execute(
            f"INSERT INTO {table} ({', '.join(cols)}, synced) VALUES ({placeholders}, 1)",
            tuple(record[c] for c in cols),
        )
    conn.commit()
    return True


# ---------------- sample data ----------------

def seed_samples(conn):
    if list_parts(conn):
        return
    get_profile(conn)  # placeholder profile ("Apni Dukaan") pakka karo
    brake = save_part(conn, {
        "name": "Brake Pad Set — Front", "part_number": "BP-2041", "brand": "Bosch",
        "vehicle_company": "Mahindra", "vehicle_model": "Bolero", "rack_location": "Rack A-2",
        "hsn_code": "8708", "gst_rate": 18.0,
        "price": 1450.0, "cost_price": 1150.0, "quantity": 6, "low_stock_at": 2,
    })
    save_part(conn, {
        "name": "Oil Filter", "part_number": "OF-118", "brand": "Mahindra Genuine",
        "vehicle_company": "Mahindra", "vehicle_model": "Scorpio", "rack_location": "Rack A-4",
        "hsn_code": "8421", "gst_rate": 18.0,
        "price": 320.0, "cost_price": 240.0, "quantity": 3, "low_stock_at": 5,
    })
    save_part(conn, {
        "name": "Headlight Bulb H4", "part_number": "HB-H4", "brand": "Philips",
        "vehicle_company": "", "vehicle_model": "", "rack_location": "Rack C-3",
        "hsn_code": "8539", "gst_rate": 28.0,
        "price": 450.0, "cost_price": 330.0, "quantity": 14, "low_stock_at": 4,
    })
    ramesh = save_customer(conn, {
        "name": "Ramesh Patil", "phone": "9876543210",
        "vehicle_number": "MH 12 AB 1234", "vehicle_model": "Mahindra Bolero",
        "address": "Gali No. 3", "notes": "Roz ka graahak",
    })
    save_vehicle(conn, {
        "vehicle_number": "MH 12 AB 1234", "company": "Mahindra", "model": "Bolero",
        "customer_remote_id": ramesh["remote_id"], "customer_name": ramesh["name"],
    })
    record_purchase(conn, "Sharma Auto Distributors", brake["remote_id"], 10, 1150.0)
    add_ledger_entry(conn, ramesh["remote_id"], "UDHAAR", 1450.0, "Brake pad ka udhaar")
    add_ledger_entry(conn, ramesh["remote_id"], "PAYMENT", 1000.0, "Cash vasuli")

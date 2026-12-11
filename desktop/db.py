"""DukanManager Desktop — SQLite data layer.

Android (Room) wala hi data model hai — dekho repo root ki DATA_MODEL.md.
Saare "kaam ke niyam" (bill banana, stock-in, udhaar) Android ke ShopRepository
jaise hi yahan hain, taaki dono variants ka vyavhaar ek jaisa rahe.

Sirf Python standard library (sqlite3) — koi bahari dependency nahi.
"""

import json
import math
import sqlite3
import time
import uuid
from datetime import datetime, time as dtime, timedelta

import gst as gst_calc

TABLES = ("shop_profile", "parts", "stock_movements", "purchases", "bills",
          "bill_items", "customers", "vehicles", "ledger", "ai_audit_logs")

PROFILE_REMOTE_ID = "profile"

# Inventory 2.0: supported GST slabs for parts/purchases (percent).
SUPPORTED_GST_RATES = (0.0, 5.0, 12.0, 18.0, 28.0)

# Canonical cross-platform stock-movement types (exact strings shared with
# Android/UI/Firestore). quantity_delta is always signed: positive = stock
# in, negative = stock out. Negative stock stays allowed (UI spec: a sale
# is never blocked, only warned about).
#   OPENING            new part's starting quantity (may be 0)
#   PURCHASE           stock-in from a supplier (delta > 0)
#   SALE               bill line sold, incl. new lines of an edited bill (< 0)
#   CUSTOMER_RETURN    customer gave stock back (delta > 0)
#   SUPPLIER_RETURN    stock sent back to supplier (delta < 0)
#   DAMAGED            damaged/lost stock written off (delta < 0)
#   MANUAL_ADJUSTMENT  manual +/- adjustment from the UI dialog
#   CORRECTION         quantity corrected via part edit / set-quantity
#   REVERSAL           undo of an earlier movement (bill edit/delete,
#                      purchase delete); reverses_remote_id points back
MOVEMENT_TYPES = (
    "OPENING", "PURCHASE", "SALE", "CUSTOMER_RETURN", "SUPPLIER_RETURN",
    "DAMAGED", "MANUAL_ADJUSTMENT", "CORRECTION", "REVERSAL",
)

# Aliases accepted by adjust_stock()/AI tools, mapped to canonical types.
MOVEMENT_TYPE_ALIASES = {
    "opening": "OPENING", "purchase": "PURCHASE", "sale": "SALE",
    "return": "CUSTOMER_RETURN", "customer_return": "CUSTOMER_RETURN",
    "supplier_return": "SUPPLIER_RETURN",
    "damage": "DAMAGED", "damaged": "DAMAGED", "loss": "DAMAGED",
    "adjustment": "MANUAL_ADJUSTMENT", "adjust": "MANUAL_ADJUSTMENT",
    "manual": "MANUAL_ADJUSTMENT", "manual_adjustment": "MANUAL_ADJUSTMENT",
    "correction": "CORRECTION", "correct": "CORRECTION",
    "reversal": "REVERSAL", "reverse": "REVERSAL",
}

# Extra part columns added by Inventory 2.0 (name -> SQL type/default for
# idempotent ALTER TABLE upgrades of pre-2.0 databases).
PART_EXTRA_COLUMNS = {
    "category": "TEXT DEFAULT ''",
    "barcode": "TEXT DEFAULT ''",
    "unit": "TEXT DEFAULT 'pcs'",
    "supplier": "TEXT DEFAULT ''",
    "description": "TEXT DEFAULT ''",
    "notes": "TEXT DEFAULT ''",
    "desired_stock_level": "INTEGER DEFAULT 0",
    "created_at": "INTEGER DEFAULT 0",
    "vehicle_variant": "TEXT DEFAULT ''",
    "vehicle_year_range": "TEXT DEFAULT ''",
}

PART_TEXT_FIELDS = (
    "name", "part_number", "brand", "vehicle_company", "vehicle_model",
    "vehicle_variant", "vehicle_year_range", "category", "barcode", "unit",
    "supplier", "description", "notes", "rack_location", "hsn_code",
)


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
    # Foreign keys are per-connection in SQLite; turn them on here too so a
    # caller-supplied connection gets the same guarantees as connect().
    conn.execute("PRAGMA foreign_keys = ON")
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
            category TEXT DEFAULT '',
            barcode TEXT DEFAULT '',
            unit TEXT DEFAULT 'pcs',
            supplier TEXT DEFAULT '',
            description TEXT DEFAULT '',
            notes TEXT DEFAULT '',
            desired_stock_level INTEGER DEFAULT 0,
            created_at INTEGER DEFAULT 0,
            vehicle_variant TEXT DEFAULT '',
            vehicle_year_range TEXT DEFAULT '',
            updated_at INTEGER NOT NULL,
            deleted INTEGER DEFAULT 0,
            synced INTEGER DEFAULT 0
        );
        CREATE TABLE IF NOT EXISTS stock_movements (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            remote_id TEXT UNIQUE NOT NULL,
            part_remote_id TEXT NOT NULL REFERENCES parts(remote_id),
            part_name TEXT DEFAULT '',
            movement_type TEXT NOT NULL,
            quantity_delta INTEGER NOT NULL DEFAULT 0,
            previous_quantity INTEGER NOT NULL DEFAULT 0,
            new_quantity INTEGER NOT NULL DEFAULT 0,
            reason TEXT DEFAULT '',
            actor TEXT DEFAULT 'user',
            device_id TEXT DEFAULT '',
            reference_type TEXT DEFAULT '',
            reference_remote_id TEXT,
            reverses_remote_id TEXT,
            reversed_by_remote_id TEXT,
            created_at INTEGER NOT NULL,
            updated_at INTEGER NOT NULL,
            deleted INTEGER DEFAULT 0,
            synced INTEGER DEFAULT 0
        );
        CREATE TABLE IF NOT EXISTS ai_audit_logs (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            remote_id TEXT UNIQUE NOT NULL,
            action TEXT NOT NULL DEFAULT '',
            status TEXT NOT NULL DEFAULT 'EXECUTED',
            summary TEXT DEFAULT '',
            details TEXT DEFAULT '{}',
            part_remote_id TEXT,
            actor TEXT DEFAULT 'ai',
            device_id TEXT DEFAULT '',
            prepared_action_id TEXT,
            expires_at INTEGER DEFAULT 0,
            executed_at INTEGER DEFAULT 0,
            created_at INTEGER NOT NULL,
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
    _migrate(conn)
    conn.commit()


def _table_columns(conn, table):
    # PRAGMA does not take bound parameters; `table` only ever comes from
    # our own TABLES constant, never from user input.
    assert table in TABLES or table == "meta"
    return {row[1] for row in conn.execute(f"PRAGMA table_info({table})")}


def _migrate(conn):
    """Idempotent Inventory 2.0 upgrade for pre-2.0 databases.

    Safe to run on every connect: missing part columns are added with
    defaults, created_at is backfilled from updated_at, and lookup indexes
    are created if absent. Existing rows/quantities are never rewritten
    (legacy stock simply has no OPENING movement; see reconcile_inventory).
    """
    existing = _table_columns(conn, "parts")
    for column, decl in PART_EXTRA_COLUMNS.items():
        if column not in existing:
            # Column name/decl come from the PART_EXTRA_COLUMNS constant.
            conn.execute(f"ALTER TABLE parts ADD COLUMN {column} {decl}")
    conn.execute(
        "UPDATE parts SET created_at = updated_at "
        "WHERE created_at IS NULL OR created_at = 0"
    )
    conn.execute(
        "UPDATE parts SET unit = 'pcs' WHERE unit IS NULL OR unit = ''"
    )
    conn.executescript(
        """
        CREATE INDEX IF NOT EXISTS idx_parts_deleted_qty
            ON parts(deleted, quantity);
        CREATE INDEX IF NOT EXISTS idx_parts_category
            ON parts(category);
        CREATE INDEX IF NOT EXISTS idx_parts_barcode
            ON parts(barcode);
        CREATE INDEX IF NOT EXISTS idx_parts_part_number
            ON parts(part_number);
        CREATE INDEX IF NOT EXISTS idx_movements_part_created
            ON stock_movements(part_remote_id, created_at);
        CREATE INDEX IF NOT EXISTS idx_movements_type_created
            ON stock_movements(movement_type, created_at);
        CREATE INDEX IF NOT EXISTS idx_movements_reference
            ON stock_movements(reference_remote_id);
        CREATE INDEX IF NOT EXISTS idx_ai_audit_action_created
            ON ai_audit_logs(action, created_at);
        CREATE INDEX IF NOT EXISTS idx_ai_audit_status
            ON ai_audit_logs(status);
        """
    )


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


# ---------------- validation (Inventory 2.0) ----------------

def _require_int(value, field, minimum=None):
    """Integer-only fields (quantities, thresholds). Rejects bools, 1.5,
    'abc', NaN. Integral floats / numeric strings are accepted."""
    if isinstance(value, bool) or value is None:
        raise ValueError(f"{field} ek poora number (integer) hona chahiye")
    if isinstance(value, float):
        if not math.isfinite(value) or value != int(value):
            raise ValueError(f"{field} ek poora number (integer) hona chahiye")
        value = int(value)
    elif isinstance(value, str):
        text = value.strip()
        try:
            value = int(text)
        except ValueError:
            raise ValueError(f"{field} ek poora number (integer) hona chahiye") from None
    elif not isinstance(value, int):
        raise ValueError(f"{field} ek poora number (integer) hona chahiye")
    if minimum is not None and value < minimum:
        raise ValueError(f"{field} {minimum} se kam nahi ho sakta")
    return value


def _require_money(value, field):
    if isinstance(value, bool) or value is None:
        raise ValueError(f"{field} sahi rakam honi chahiye")
    try:
        amount = float(value)
    except (TypeError, ValueError):
        raise ValueError(f"{field} sahi rakam honi chahiye") from None
    if not math.isfinite(amount) or amount < 0:
        raise ValueError(f"{field} negative nahi ho sakti")
    return amount


def _require_gst_rate(value, field="GST rate"):
    rate = _require_money(value, field)
    for supported in SUPPORTED_GST_RATES:
        if abs(rate - supported) < 1e-9:
            return supported
    allowed = ", ".join(f"{r:g}%" for r in SUPPORTED_GST_RATES)
    raise ValueError(f"{field} sirf in slabs me ho sakta hai: {allowed}")


def _clean_text(value, field=None, required=False, max_len=500):
    text = "" if value is None else str(value).strip()
    if required and not text:
        raise ValueError(f"{field or 'Naam'} lazmi hai")
    return text[:max_len]


def canonical_movement_type(value):
    if not value:
        return "MANUAL_ADJUSTMENT"
    key = str(value).strip().lower().replace(" ", "_").replace("-", "_")
    if key.upper() in MOVEMENT_TYPES:
        return key.upper()
    if key in MOVEMENT_TYPE_ALIASES:
        return MOVEMENT_TYPE_ALIASES[key]
    raise ValueError(f"Movement type galat hai: {value!r}")


def _device_id(conn, device_id=""):
    if device_id:
        return str(device_id)[:100]
    stored = get_meta(conn, "device_id")
    return stored if stored else "desktop"


# ---------------- stock movements (append-only ledger) ----------------

def get_movement(conn, remote_id):
    return _row(conn, "SELECT * FROM stock_movements WHERE remote_id = ?", (remote_id,))


def _insert_movement(conn, part, movement_type, delta, previous, new,
                     reason="", actor="user", device_id="",
                     reference_type="", reference_remote_id=None,
                     reverses_remote_id=None, movement_remote_id=None, ts=None):
    """Insert one movement row. Caller owns the transaction — this never
    commits, so quantity change + movement stay atomic."""
    ts = ts or now_ms()
    rid = movement_remote_id or new_remote_id()
    conn.execute(
        """INSERT INTO stock_movements (remote_id, part_remote_id, part_name,
           movement_type, quantity_delta, previous_quantity, new_quantity,
           reason, actor, device_id, reference_type, reference_remote_id,
           reverses_remote_id, reversed_by_remote_id, created_at, updated_at,
           deleted, synced)
           VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,NULL,?,?,0,0)""",
        (rid, part["remote_id"], part.get("name", ""), movement_type, delta,
         previous, new, _clean_text(reason, max_len=500),
         _clean_text(actor or "user", max_len=100) or "user",
         _device_id(conn, device_id), _clean_text(reference_type, max_len=50),
         reference_remote_id, reverses_remote_id, ts, ts),
    )
    if reverses_remote_id:
        conn.execute(
            "UPDATE stock_movements SET reversed_by_remote_id = ?, synced = 0, "
            "updated_at = ? WHERE remote_id = ?",
            (rid, ts, reverses_remote_id),
        )
    return get_movement(conn, rid)


def _apply_quantity_change(conn, part_remote_id, delta, movement_type,
                           reason="", actor="user", device_id="",
                           reference_type="", reference_remote_id=None,
                           reverses_remote_id=None, movement_remote_id=None,
                           ts=None):
    """Change a part's quantity AND record the movement. Caller owns the
    transaction. Idempotent on movement_remote_id: a duplicate returns the
    existing movement and does NOT apply the delta again. Returns the
    movement dict (or None for a zero non-OPENING no-op)."""
    movement_type = canonical_movement_type(movement_type)
    delta = _require_int(delta, "Quantity change")
    # Sign conventions for the directional types (delta is always signed).
    if movement_type in ("PURCHASE", "CUSTOMER_RETURN") and delta < 0:
        raise ValueError(f"{movement_type} ka delta positive hona chahiye")
    if movement_type in ("SALE", "SUPPLIER_RETURN", "DAMAGED") and delta > 0:
        raise ValueError(f"{movement_type} ka delta negative hona chahiye")
    if movement_remote_id:
        existing = get_movement(conn, movement_remote_id)
        if existing:
            return existing
    if delta == 0 and movement_type != "OPENING":
        return None
    part = get_part(conn, part_remote_id)
    if not part:
        raise ValueError("Part nahi mila")
    ts = ts or now_ms()
    previous = int(part["quantity"])
    new = previous + delta
    conn.execute(
        "UPDATE parts SET quantity = ?, updated_at = ?, synced = 0 WHERE remote_id = ?",
        (new, ts, part_remote_id),
    )
    return _insert_movement(
        conn, part, movement_type, delta, previous, new, reason=reason,
        actor=actor, device_id=device_id, reference_type=reference_type,
        reference_remote_id=reference_remote_id,
        reverses_remote_id=reverses_remote_id,
        movement_remote_id=movement_remote_id, ts=ts,
    )


def record_stock_movement(conn, part_remote_id, delta, movement_type="MANUAL_ADJUSTMENT",
                          reason="", actor="user", device_id="",
                          reference_type="", reference_remote_id=None,
                          reverses_remote_id=None, movement_remote_id=None):
    """Public, transactional quantity change + movement. Passing the same
    movement_remote_id twice applies the delta only once."""
    with conn:
        movement = _apply_quantity_change(
            conn, part_remote_id, delta, movement_type, reason=reason,
            actor=actor, device_id=device_id, reference_type=reference_type,
            reference_remote_id=reference_remote_id,
            reverses_remote_id=reverses_remote_id,
            movement_remote_id=movement_remote_id,
        )
    return movement


def movement_history(conn, part_remote_id=None, movement_type=None,
                     from_ms=None, to_ms=None, limit=100, offset=0):
    """Newest-first movement rows (with current part name joined in)."""
    limit = max(1, min(_require_int(limit, "Limit", minimum=1), 1000))
    offset = _require_int(offset, "Offset", minimum=0)
    where, params = ["m.deleted = 0"], []
    if part_remote_id:
        where.append("m.part_remote_id = ?")
        params.append(part_remote_id)
    if movement_type:
        where.append("m.movement_type = ?")
        params.append(canonical_movement_type(movement_type))
    if from_ms is not None:
        where.append("m.created_at >= ?")
        params.append(int(from_ms))
    if to_ms is not None:
        where.append("m.created_at < ?")
        params.append(int(to_ms))
    return _rows(
        conn,
        "SELECT m.*, COALESCE(p.name, m.part_name) AS current_part_name "
        "FROM stock_movements m LEFT JOIN parts p ON p.remote_id = m.part_remote_id "
        f"WHERE {' AND '.join(where)} ORDER BY m.created_at DESC, m.id DESC "
        "LIMIT ? OFFSET ?",
        (*params, limit, offset),
    )


def soft_delete(conn, table, remote_id, actor="user", device_id=""):
    """Soft-delete a record. Bills/purchases/bill-items also reverse their
    stock (with movements) so quantity never changes silently. Returns
    True if a live record was deleted, False if it was already gone."""
    assert table in TABLES
    if table == "bills":
        bill = get_bill(conn, remote_id)
        if not bill or bill["deleted"]:
            return False
        delete_bill(conn, remote_id, actor=actor, device_id=device_id)
        return True
    if table == "purchases":
        row = _row(conn, "SELECT * FROM purchases WHERE remote_id = ?", (remote_id,))
        if not row or row["deleted"]:
            return False
        delete_purchase(conn, remote_id, actor=actor, device_id=device_id)
        return True
    if table == "bill_items":
        row = _row(conn, "SELECT * FROM bill_items WHERE remote_id = ?", (remote_id,))
        if not row or row["deleted"]:
            return False
        with conn:
            if row["product_remote_id"] and get_part(conn, row["product_remote_id"]):
                _apply_quantity_change(
                    conn, row["product_remote_id"], int(row["quantity"]),
                    "REVERSAL", reason="Bill line hatayi gayi",
                    actor=actor, device_id=device_id,
                    reference_type="bill", reference_remote_id=row["bill_remote_id"],
                )
            conn.execute(
                "UPDATE bill_items SET deleted = 1, synced = 0, updated_at = ? "
                "WHERE remote_id = ?",
                (now_ms(), remote_id),
            )
        return True
    cur = conn.execute(
        f"UPDATE {table} SET deleted = 1, synced = 0, updated_at = ? "
        "WHERE remote_id = ? AND deleted = 0",
        (now_ms(), remote_id),
    )
    conn.commit()
    return cur.rowcount > 0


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
    if not remote_id:
        return None
    return _row(conn, "SELECT * FROM parts WHERE remote_id = ?", (remote_id,))


def part_stock_status(part):
    """'negative' | 'out' | 'low' | 'healthy' for one part dict."""
    qty = int(part.get("quantity") or 0)
    if qty < 0:
        return "negative"
    if qty == 0:
        return "out"
    if qty <= int(part.get("low_stock_at") or 0):
        return "low"
    return "healthy"


def _check_duplicate_part_number(conn, part_number, exclude_remote_id=None):
    number = _clean_text(part_number)
    if not number:
        return
    row = conn.execute(
        "SELECT remote_id, name FROM parts WHERE deleted = 0 "
        "AND LOWER(TRIM(part_number)) = LOWER(?) AND remote_id != ? LIMIT 1",
        (number, exclude_remote_id or ""),
    ).fetchone()
    if row:
        raise ValueError(
            f"Part number '{number}' pehle se '{row['name']}' par hai — duplicate nahi chalega"
        )


def _normalize_part(conn, part, existing):
    """Validate + fill defaults. On update, fields the caller did not send
    keep their stored values (old UI forms don't know the 2.0 fields)."""
    merged = dict(existing) if existing else {}
    for key, value in (part or {}).items():
        if key in PART_TEXT_FIELDS or key in (
                "gst_rate", "price", "cost_price", "quantity",
                "low_stock_at", "desired_stock_level"):
            merged[key] = value
    out = {}
    out["name"] = _clean_text(merged.get("name"), "Part ka naam", required=True)
    for field in PART_TEXT_FIELDS:
        if field == "name":
            continue
        out[field] = _clean_text(merged.get(field))
    if not out["unit"]:
        out["unit"] = "pcs"
    out["gst_rate"] = _require_gst_rate(
        merged.get("gst_rate", 18) if merged.get("gst_rate") is not None else 18)
    out["price"] = _require_money(merged.get("price", 0), "Bechne ki keemat")
    out["cost_price"] = _require_money(merged.get("cost_price", 0), "Kharid keemat")
    # Quantity may go negative on purpose (sale never blocks); it only has
    # to be a whole number.
    out["quantity"] = _require_int(merged.get("quantity", 0), "Quantity")
    out["low_stock_at"] = _require_int(
        merged.get("low_stock_at", 2), "Low stock level", minimum=0)
    desired = merged.get("desired_stock_level")
    if desired is None:
        desired = out["low_stock_at"] * 2
    out["desired_stock_level"] = _require_int(
        desired, "Desired stock level", minimum=0)
    _check_duplicate_part_number(
        conn, out["part_number"],
        exclude_remote_id=existing["remote_id"] if existing else None)
    return out


_PART_WRITE_COLUMNS = PART_TEXT_FIELDS + (
    "gst_rate", "price", "cost_price", "low_stock_at", "desired_stock_level")


def save_part(conn, part, actor="user", device_id="", reason=""):
    """part: dict. remote_id ho to update, warna naya banta hai. Bana record
    wapas. New part -> OPENING movement; quantity badli -> CORRECTION
    movement, dono usi transaction me. Unspecified fields on update keep
    their stored values. Raises ValueError on invalid/duplicate/missing."""
    part = dict(part or {})
    rid = part.get("remote_id")
    existing = get_part(conn, rid) if rid else None
    if rid and not existing:
        raise ValueError("Part nahi mila")
    values = _normalize_part(conn, part, existing)
    ts = now_ms()
    with conn:
        if existing:
            assignments = ", ".join(f"{c} = ?" for c in _PART_WRITE_COLUMNS)
            conn.execute(
                f"UPDATE parts SET {assignments}, updated_at = ?, synced = 0 "
                "WHERE remote_id = ?",
                (*[values[c] for c in _PART_WRITE_COLUMNS], ts, rid),
            )
            delta = values["quantity"] - int(existing["quantity"])
            if delta != 0:
                _apply_quantity_change(
                    conn, rid, delta, "CORRECTION",
                    reason=reason or "Part edit me quantity sudhari",
                    actor=actor, device_id=device_id,
                    reference_type="part", reference_remote_id=rid, ts=ts)
        else:
            rid = new_remote_id()
            columns = ("remote_id",) + _PART_WRITE_COLUMNS + (
                "quantity", "created_at", "updated_at", "deleted", "synced")
            placeholders = ", ".join("?" for _ in columns)
            conn.execute(
                f"INSERT INTO parts ({', '.join(columns)}) VALUES ({placeholders})",
                (rid, *[values[c] for c in _PART_WRITE_COLUMNS],
                 0, ts, ts, 0, 0),
            )
            _apply_quantity_change(
                conn, rid, values["quantity"], "OPENING",
                reason=reason or "Naya part — opening stock",
                actor=actor, device_id=device_id,
                reference_type="part", reference_remote_id=rid, ts=ts)
    return get_part(conn, rid)


def adjust_stock(conn, remote_id, delta, movement_type="MANUAL_ADJUSTMENT",
                 reason="", actor="user", device_id="",
                 reference_type="", reference_remote_id=None,
                 movement_remote_id=None):
    """Signed stock adjustment + movement, ek transaction me. Types:
    MANUAL_ADJUSTMENT / CORRECTION (any sign), CUSTOMER_RETURN (delta > 0),
    SUPPLIER_RETURN / DAMAGED (delta < 0). Negative stock allowed.
    Duplicate movement_remote_id = no double apply. Missing part raises."""
    if not get_part(conn, remote_id):
        raise ValueError("Part nahi mila")
    record_stock_movement(
        conn, remote_id, delta, movement_type=movement_type, reason=reason,
        actor=actor, device_id=device_id, reference_type=reference_type,
        reference_remote_id=reference_remote_id,
        movement_remote_id=movement_remote_id)
    return get_part(conn, remote_id)


def set_stock_quantity(conn, remote_id, new_quantity, reason="",
                       actor="user", device_id=""):
    """Set absolute quantity; the difference is recorded as CORRECTION."""
    part = get_part(conn, remote_id)
    if not part:
        raise ValueError("Part nahi mila")
    target = _require_int(new_quantity, "Quantity")
    delta = target - int(part["quantity"])
    if delta != 0:
        record_stock_movement(
            conn, remote_id, delta, movement_type="CORRECTION",
            reason=reason or "Stock gin kar quantity set ki",
            actor=actor, device_id=device_id,
            reference_type="part", reference_remote_id=remote_id)
    return get_part(conn, remote_id)


def record_customer_return(conn, remote_id, quantity, reason="",
                           actor="user", device_id="", reference_remote_id=None):
    qty = _require_int(quantity, "Return quantity", minimum=1)
    return adjust_stock(conn, remote_id, qty, "CUSTOMER_RETURN",
                        reason=reason or "Customer return", actor=actor,
                        device_id=device_id, reference_type="return",
                        reference_remote_id=reference_remote_id)


def record_supplier_return(conn, remote_id, quantity, reason="",
                           actor="user", device_id="", reference_remote_id=None):
    qty = _require_int(quantity, "Supplier return quantity", minimum=1)
    return adjust_stock(conn, remote_id, -qty, "SUPPLIER_RETURN",
                        reason=reason or "Supplier ko wapas bheja", actor=actor,
                        device_id=device_id, reference_type="supplier_return",
                        reference_remote_id=reference_remote_id)


def record_damaged(conn, remote_id, quantity, reason="",
                   actor="user", device_id=""):
    qty = _require_int(quantity, "Damaged quantity", minimum=1)
    return adjust_stock(conn, remote_id, -qty, "DAMAGED",
                        reason=reason or "Damaged stock hataya", actor=actor,
                        device_id=device_id, reference_type="damage")


def low_stock(conn):
    return _rows(
        conn,
        "SELECT * FROM parts WHERE deleted = 0 AND quantity <= low_stock_at ORDER BY quantity ASC",
    )


def out_of_stock(conn):
    return _rows(
        conn,
        "SELECT * FROM parts WHERE deleted = 0 AND quantity <= 0 ORDER BY quantity ASC, name ASC",
    )


# ---------------- inventory search / summary / analytics ----------------

_PART_SORTS = {
    "name": "name ASC", "quantity": "quantity ASC, name ASC",
    "quantity_desc": "quantity DESC, name ASC",
    "price": "price ASC, name ASC", "price_desc": "price DESC, name ASC",
    "cost_price": "cost_price ASC, name ASC",
    "value": "(quantity * cost_price) DESC, name ASC",
    "category": "category ASC, name ASC", "brand": "brand ASC, name ASC",
    "updated_at": "updated_at DESC", "created_at": "created_at DESC",
}


def _like_pattern(text):
    escaped = (str(text).replace("\\", "\\\\").replace("%", "\\%")
               .replace("_", "\\_"))
    return f"%{escaped}%"


def search_parts(conn, query="", category=None, brand=None, supplier=None,
                 vehicle_company=None, vehicle_model=None, stock_status=None,
                 sort_by="name", limit=None, offset=0, include_deleted=False):
    """Data API for the inventory UI: free-text search across name / part
    number / barcode / brand / category / vehicle / rack / supplier,
    exact (case-insensitive) filters, stock-status filter, whitelisted
    sort. All values are bound parameters."""
    where, params = [], []
    if not include_deleted:
        where.append("deleted = 0")
    if query:
        pattern = _like_pattern(str(query).strip())
        fields = ("name", "part_number", "barcode", "brand", "category",
                  "vehicle_company", "vehicle_model", "vehicle_variant",
                  "rack_location", "supplier", "hsn_code", "description")
        where.append("(" + " OR ".join(
            f"{f} LIKE ? ESCAPE '\\'" for f in fields) + ")")
        params.extend([pattern] * len(fields))
    for column, value in (("category", category), ("brand", brand),
                          ("supplier", supplier),
                          ("vehicle_company", vehicle_company),
                          ("vehicle_model", vehicle_model)):
        if value:
            where.append(f"LOWER({column}) = LOWER(?)")
            params.append(str(value).strip())
    if stock_status:
        status = str(stock_status).strip().lower()
        if status == "negative":
            where.append("quantity < 0")
        elif status == "out":
            where.append("quantity = 0")
        elif status == "low":
            where.append("quantity > 0 AND quantity <= low_stock_at")
        elif status in ("low_or_out", "reorder"):
            where.append("quantity <= low_stock_at")
        elif status == "healthy":
            where.append("quantity > low_stock_at")
        elif status == "in_stock":
            where.append("quantity > 0")
        else:
            raise ValueError(f"Stock status galat hai: {stock_status!r}")
    order = _PART_SORTS.get(str(sort_by or "name").lower())
    if order is None:
        raise ValueError(f"Sort galat hai: {sort_by!r}")
    sql = "SELECT * FROM parts"
    if where:
        sql += " WHERE " + " AND ".join(where)
    sql += f" ORDER BY {order}"
    if limit is not None:
        sql += " LIMIT ? OFFSET ?"
        params.append(max(1, min(_require_int(limit, "Limit", minimum=1), 1000)))
        params.append(_require_int(offset, "Offset", minimum=0))
    return _rows(conn, sql, params)


def inventory_value(conn):
    """Stock value. Asset value counts positive stock only; negative stock
    is reported separately as exposure instead of hiding inside the total."""
    row = conn.execute(
        """SELECT
             COALESCE(SUM(CASE WHEN quantity > 0 THEN quantity * cost_price ELSE 0 END), 0) AS value_cost,
             COALESCE(SUM(CASE WHEN quantity > 0 THEN quantity * price ELSE 0 END), 0) AS value_price,
             COALESCE(SUM(CASE WHEN quantity < 0 THEN -quantity * cost_price ELSE 0 END), 0) AS negative_cost,
             COALESCE(SUM(quantity), 0) AS total_units,
             COALESCE(SUM(CASE WHEN quantity > 0 THEN quantity ELSE 0 END), 0) AS positive_units,
             COALESCE(SUM(CASE WHEN quantity < 0 THEN -quantity ELSE 0 END), 0) AS negative_units
           FROM parts WHERE deleted = 0"""
    ).fetchone()
    value_cost = float(row["value_cost"])
    value_price = float(row["value_price"])
    return {
        "value_at_cost": round(value_cost, 2),
        "value_at_price": round(value_price, 2),
        "potential_margin": round(value_price - value_cost, 2),
        "negative_stock_value_at_cost": round(float(row["negative_cost"]), 2),
        "total_units": int(row["total_units"]),
        "positive_units": int(row["positive_units"]),
        "negative_units": int(row["negative_units"]),
    }


def inventory_summary(conn):
    parts = list_parts(conn)
    counts = {"negative": 0, "out": 0, "low": 0, "healthy": 0}
    categories = {}
    for part in parts:
        counts[part_stock_status(part)] += 1
        cat = (part.get("category") or "").strip() or "Uncategorised"
        bucket = categories.setdefault(cat, {
            "category": cat, "parts": 0, "units": 0, "value_at_cost": 0.0})
        bucket["parts"] += 1
        bucket["units"] += int(part["quantity"])
        if part["quantity"] > 0:
            bucket["value_at_cost"] += part["quantity"] * float(part["cost_price"])
    total = len(parts)
    health_score = round(100.0 * counts["healthy"] / total, 1) if total else 100.0
    if health_score >= 80:
        health_status = "good"
    elif health_score >= 50:
        health_status = "attention"
    else:
        health_status = "critical"
    summary = {
        "total_parts": total,
        "healthy_parts": counts["healthy"],
        "low_stock_parts": counts["low"],
        "out_of_stock_parts": counts["out"],
        "negative_stock_parts": counts["negative"],
        "health_score": health_score,
        "health_status": health_status,
        "categories": sorted(
            ({**b, "value_at_cost": round(b["value_at_cost"], 2)}
             for b in categories.values()),
            key=lambda b: -b["value_at_cost"]),
    }
    summary.update(inventory_value(conn))
    return summary


def _sales_velocity(conn, days):
    """Units sold per part in the last `days` (bill lines are the complete
    record, including pre-2.0 sales that have no movement rows)."""
    since = now_ms() - int(days) * 86_400_000
    rows = conn.execute(
        """SELECT bi.product_remote_id AS rid,
                  COALESCE(SUM(bi.quantity), 0) AS sold,
                  COALESCE(SUM(bi.line_total), 0) AS revenue,
                  COUNT(DISTINCT bi.bill_remote_id) AS bills,
                  MAX(b.created_at) AS last_sold_at
           FROM bill_items bi JOIN bills b ON b.remote_id = bi.bill_remote_id
           WHERE bi.deleted = 0 AND b.deleted = 0 AND b.created_at >= ?
             AND bi.product_remote_id IS NOT NULL
           GROUP BY bi.product_remote_id""",
        (since,),
    ).fetchall()
    return {r["rid"]: dict(r) for r in rows}


def reorder_suggestions(conn, days=30, cover_days=14):
    """Parts at/below low or desired level, with a suggested order qty:
    enough to reach the desired level (or 2x low level) and to cover
    `cover_days` of recent sales velocity, whichever is larger."""
    days = max(1, _require_int(days, "Days", minimum=1))
    velocity = _sales_velocity(conn, days)
    suggestions = []
    for part in list_parts(conn):
        qty = int(part["quantity"])
        desired = int(part.get("desired_stock_level") or 0)
        target = max(desired, int(part["low_stock_at"]) * 2)
        if qty > int(part["low_stock_at"]) and (not desired or qty >= desired):
            continue
        sold = int(velocity.get(part["remote_id"], {}).get("sold") or 0)
        avg_daily = sold / days
        velocity_target = math.ceil(avg_daily * cover_days)
        suggested = max(target - qty, velocity_target - qty, 1)
        suggestions.append({
            **part,
            "stock_status": part_stock_status(part),
            "suggested_order_qty": int(suggested),
            "sold_last_days": sold,
            "avg_daily_sales": round(avg_daily, 3),
            "days_of_stock_left": (round(qty / avg_daily, 1)
                                   if avg_daily > 0 and qty > 0 else None),
            "estimated_cost": round(suggested * float(part["cost_price"]), 2),
        })
    suggestions.sort(key=lambda s: (s["quantity"], -s["avg_daily_sales"]))
    return suggestions


def fast_movers(conn, days=30, limit=10):
    days = max(1, _require_int(days, "Days", minimum=1))
    velocity = _sales_velocity(conn, days)
    movers = []
    for part in list_parts(conn):
        stats = velocity.get(part["remote_id"])
        if not stats or not stats["sold"]:
            continue
        movers.append({
            **part, "sold_qty": int(stats["sold"]),
            "revenue": round(float(stats["revenue"]), 2),
            "bill_count": int(stats["bills"]),
            "last_sold_at": stats["last_sold_at"],
            "avg_daily_sales": round(int(stats["sold"]) / days, 3),
        })
    movers.sort(key=lambda m: (-m["sold_qty"], -m["revenue"]))
    return movers[:max(1, min(int(limit), 100))]


def slow_movers(conn, days=30, limit=10):
    """Dead/slow stock: least sold in the window, most capital stuck first."""
    days = max(1, _require_int(days, "Days", minimum=1))
    velocity = _sales_velocity(conn, days)
    movers = []
    for part in list_parts(conn):
        stats = velocity.get(part["remote_id"], {})
        sold = int(stats.get("sold") or 0)
        stuck = (max(int(part["quantity"]), 0) * float(part["cost_price"]))
        movers.append({
            **part, "sold_qty": sold,
            "revenue": round(float(stats.get("revenue") or 0), 2),
            "last_sold_at": stats.get("last_sold_at"),
            "stock_value_at_cost": round(stuck, 2),
        })
    movers.sort(key=lambda m: (m["sold_qty"], -m["stock_value_at_cost"]))
    return movers[:max(1, min(int(limit), 100))]


def recent_sales(conn, limit=10):
    limit = max(1, min(_require_int(limit, "Limit", minimum=1), 200))
    return _rows(
        conn,
        """SELECT b.*, COUNT(bi.id) AS item_count,
                  COALESCE(SUM(bi.quantity), 0) AS total_units
           FROM bills b LEFT JOIN bill_items bi
             ON bi.bill_remote_id = b.remote_id AND bi.deleted = 0
           WHERE b.deleted = 0
           GROUP BY b.remote_id ORDER BY b.created_at DESC LIMIT ?""",
        (limit,),
    )


def recent_purchases(conn, limit=10):
    limit = max(1, min(_require_int(limit, "Limit", minimum=1), 200))
    return _rows(
        conn,
        "SELECT * FROM purchases WHERE deleted = 0 "
        "ORDER BY created_at DESC LIMIT ?",
        (limit,),
    )


def export_inventory_rows(conn):
    """Flat dict rows for CSV/Excel export from the UI."""
    rows = []
    for part in list_parts(conn):
        qty = int(part["quantity"])
        rows.append({
            "name": part["name"], "part_number": part["part_number"],
            "barcode": part["barcode"], "category": part["category"],
            "brand": part["brand"], "vehicle_company": part["vehicle_company"],
            "vehicle_model": part["vehicle_model"],
            "vehicle_variant": part["vehicle_variant"],
            "vehicle_year_range": part["vehicle_year_range"],
            "supplier": part["supplier"], "rack_location": part["rack_location"],
            "unit": part["unit"], "hsn_code": part["hsn_code"],
            "gst_rate": part["gst_rate"], "price": part["price"],
            "cost_price": part["cost_price"], "quantity": qty,
            "low_stock_at": part["low_stock_at"],
            "desired_stock_level": part["desired_stock_level"],
            "stock_status": part_stock_status(part),
            "value_at_cost": round(max(qty, 0) * float(part["cost_price"]), 2),
            "value_at_price": round(max(qty, 0) * float(part["price"]), 2),
            "description": part["description"], "notes": part["notes"],
            "remote_id": part["remote_id"],
            "created_at": part["created_at"], "updated_at": part["updated_at"],
        })
    return rows


def export_movement_rows(conn, limit=1000):
    return [{
        "timestamp": m["created_at"], "part_name": m["current_part_name"],
        "part_remote_id": m["part_remote_id"], "type": m["movement_type"],
        "delta": m["quantity_delta"],
        "previous_quantity": m["previous_quantity"],
        "new_quantity": m["new_quantity"], "reason": m["reason"],
        "actor": m["actor"], "device_id": m["device_id"],
        "reference_type": m["reference_type"],
        "reference_id": m["reference_remote_id"],
        "reversal_of_remote_id": m["reverses_remote_id"],
        "remote_id": m["remote_id"],
    } for m in movement_history(conn, limit=limit)]


# ---------------- purchases (stock-in) ----------------

def record_purchase(conn, supplier_name, part_remote_id, quantity, purchase_price,
                    gst_rate=None, actor="user", device_id="", remote_id=None,
                    movement_remote_id=None):
    """Purchase entry + part ka stock badhana + cost_price update — ek
    transaction me, PURCHASE movement ke saath. GST input credit ke liye:
    gst_amount = qty x price x rate% (gst.py). Passing an existing
    remote_id returns that purchase without double-applying stock."""
    if remote_id:
        existing = _row(conn, "SELECT * FROM purchases WHERE remote_id = ?",
                        (remote_id,))
        if existing:
            return existing
    supplier_name = _clean_text(supplier_name, "Supplier ka naam", required=True)
    part = get_part(conn, part_remote_id)
    if not part or part["deleted"]:
        raise ValueError("Part nahi mila")
    quantity = _require_int(quantity, "Purchase quantity", minimum=1)
    purchase_price = _require_money(purchase_price, "Purchase price")
    if gst_rate is None:
        gst_rate = float(part.get("gst_rate") or 18)
    gst_rate = _require_gst_rate(gst_rate, "Purchase GST rate")
    ts = now_ms()
    rid = remote_id or new_remote_id()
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
            "UPDATE parts SET cost_price = ?, supplier = ?, updated_at = ?, synced = 0 "
            "WHERE remote_id = ?",
            (purchase_price, supplier_name, ts, part_remote_id),
        )
        _apply_quantity_change(
            conn, part_remote_id, quantity, "PURCHASE",
            reason=f"{supplier_name} se kharid", actor=actor,
            device_id=device_id, reference_type="purchase",
            reference_remote_id=rid, movement_remote_id=movement_remote_id,
            ts=ts)
    return _row(conn, "SELECT * FROM purchases WHERE remote_id = ?", (rid,))


def delete_purchase(conn, purchase_remote_id, actor="user", device_id=""):
    """Delete a purchase and reverse its stock (REVERSAL movement).
    Idempotent: deleting twice does not reverse twice."""
    purchase = _row(conn, "SELECT * FROM purchases WHERE remote_id = ?",
                    (purchase_remote_id,))
    if not purchase:
        raise ValueError("Purchase nahi mila")
    if purchase["deleted"]:
        return purchase
    ts = now_ms()
    with conn:
        part_rid = purchase["part_remote_id"]
        if part_rid and get_part(conn, part_rid):
            original = _row(
                conn,
                "SELECT remote_id FROM stock_movements WHERE reference_remote_id = ? "
                "AND movement_type = 'PURCHASE' ORDER BY created_at DESC, id DESC LIMIT 1",
                (purchase_remote_id,))
            _apply_quantity_change(
                conn, part_rid, -int(purchase["quantity"]), "REVERSAL",
                reason="Purchase entry hatayi gayi", actor=actor,
                device_id=device_id, reference_type="purchase",
                reference_remote_id=purchase_remote_id,
                reverses_remote_id=original["remote_id"] if original else None,
                ts=ts)
        conn.execute(
            "UPDATE purchases SET deleted = 1, synced = 0, updated_at = ? "
            "WHERE remote_id = ?",
            (ts, purchase_remote_id),
        )
    return _row(conn, "SELECT * FROM purchases WHERE remote_id = ?",
                (purchase_remote_id,))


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
        qty = _require_int(qty, "Bill quantity", minimum=1)
        part = get_part(conn, part_remote_id)
        if not part or part["deleted"]:
            raise ValueError("Ek part nahi mila — bill ruka")
        prepared.append({
            "name": part["name"], "hsn_code": part["hsn_code"] or "",
            "gst_rate": float(part["gst_rate"] or 0), "unit_price": float(part["price"]),
            "unit_cost": float(part["cost_price"]), "quantity": qty,
            "_part": part,
        })
    return prepared


def _insert_bill_lines(conn, bill_rid, prepared, calc, ts, actor="user",
                       device_id="", bill_number=None, edited=False):
    """Insert bill lines and take stock out with a SALE movement per line
    (same transaction as the bill). Negative stock stays allowed."""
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
        reason = f"Bill #{bill_number} bikri" if bill_number else "Bill bikri"
        if edited:
            reason += " (bill edit ke baad)"
        _apply_quantity_change(
            conn, part["remote_id"], -int(item["quantity"]), "SALE",
            reason=reason, actor=actor, device_id=device_id,
            reference_type="bill", reference_remote_id=bill_rid, ts=ts)


def _latest_sale_movement(conn, bill_remote_id, part_remote_id):
    return _row(
        conn,
        "SELECT remote_id FROM stock_movements WHERE reference_remote_id = ? "
        "AND part_remote_id = ? AND movement_type = 'SALE' "
        "AND reversed_by_remote_id IS NULL "
        "ORDER BY created_at DESC, id DESC LIMIT 1",
        (bill_remote_id, part_remote_id))


def _reverse_bill_stock(conn, bill_remote_id, ts, actor, device_id, reason):
    """Put every live bill line's stock back with REVERSAL movements."""
    for old in bill_items(conn, bill_remote_id):
        part_rid = old["product_remote_id"]
        if part_rid and get_part(conn, part_rid):
            original = _latest_sale_movement(conn, bill_remote_id, part_rid)
            _apply_quantity_change(
                conn, part_rid, int(old["quantity"]), "REVERSAL",
                reason=reason, actor=actor, device_id=device_id,
                reference_type="bill", reference_remote_id=bill_remote_id,
                reverses_remote_id=original["remote_id"] if original else None,
                ts=ts)
        conn.execute(
            "UPDATE bill_items SET deleted = 1, synced = 0, updated_at = ? "
            "WHERE remote_id = ?",
            (ts, old["remote_id"]),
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
                vehicle=None, vehicle_number="", vehicle_model="",
                actor="user", device_id="", bill_remote_id=None):
    """lines: [(part_remote_id, quantity), ...]. GST hisaab gst.calculate_bill se
    (Android GstCalculator jaisa hi). Header+lines save, SALE movements ke
    saath stock ghatana, bacha udhaar ledger me (graahak ho tab). Passing an
    existing bill_remote_id returns that bill without double-applying."""
    if bill_remote_id:
        existing = get_bill(conn, bill_remote_id)
        if existing:
            return existing
    if not lines:
        raise ValueError("Bill ke liye kam se kam ek part chahiye")
    if customer and customer.get("remote_id") and \
            not get_customer(conn, customer["remote_id"]):
        raise ValueError("Graahak nahi mila")
    if vehicle and vehicle.get("remote_id") and \
            not get_vehicle(conn, vehicle["remote_id"]):
        raise ValueError("Gaadi nahi mili")
    ts = now_ms()
    prepared = _prepare_lines(conn, lines)
    calc = gst_calc.calculate_bill(prepared, discount_type, discount_value,
                                   sale_type, price_includes_gst)
    total = calc["grand_total"]
    paid = total if paid_amount is None else min(max(paid_amount, 0.0), total)

    row = conn.execute("SELECT COALESCE(MAX(bill_number), 0) AS m FROM bills").fetchone()
    bill_number = row["m"] + 1
    bill_rid = bill_remote_id or new_remote_id()
    profile = get_profile(conn)
    cust_rid = customer["remote_id"] if customer else None
    cust_name = customer["name"] if customer else "Walk-in"
    cust_gstin = customer.get("gstin", "") if customer else ""
    veh_rid = vehicle["remote_id"] if vehicle else None
    v_number = vehicle_number or (vehicle["vehicle_number"] if vehicle else "") \
        or (customer.get("vehicle_number", "") if customer else "")
    v_model = vehicle_model or (
        " ".join(x for x in [vehicle.get("company", ""), vehicle.get("model", "")] if x)
        if vehicle else ""
    ) or (customer.get("vehicle_model", "") if customer else "")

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
        _insert_bill_lines(conn, bill_rid, prepared, calc, ts, actor=actor,
                           device_id=device_id, bill_number=bill_number)
        udhaar = total - paid
        if udhaar > 0 and customer:
            _insert_udhaar(conn, customer, bill_number, bill_rid, udhaar, ts)
    return _row(conn, "SELECT * FROM bills WHERE remote_id = ?", (bill_rid,))


def update_bill(conn, bill_remote_id, lines, customer=None, discount_type="FLAT",
                discount_value=0.0, paid_amount=None, sale_type="INTRA",
                price_includes_gst=False, vehicle=None, vehicle_number="",
                vehicle_model="", actor="user", device_id=""):
    """Bill EDIT — Android updateBill jaisa: purani lines ka stock REVERSAL
    movement se wapas + soft-delete, purani udhaar entry soft-delete, naya
    GST hisaab, nayi lines SALE movement ke saath + udhaar.
    Bill number/taarikh nahi badalti."""
    original = _row(conn, "SELECT * FROM bills WHERE remote_id = ?", (bill_remote_id,))
    if not original or original["deleted"]:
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
        _reverse_bill_stock(
            conn, bill_remote_id, ts, actor, device_id,
            f"Bill #{original['bill_number']} edit — purani line wapas")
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
        _insert_bill_lines(conn, bill_remote_id, prepared, calc, ts, actor=actor,
                           device_id=device_id,
                           bill_number=original["bill_number"], edited=True)
        udhaar = total - paid
        cust_row = customer or (get_customer(conn, cust_rid) if cust_rid else None)
        if udhaar > 0 and cust_row:
            _insert_udhaar(conn, cust_row, original["bill_number"], bill_remote_id, udhaar, ts)
    return _row(conn, "SELECT * FROM bills WHERE remote_id = ?", (bill_remote_id,))



def delete_bill(conn, bill_remote_id, actor="user", device_id=""):
    """Delete a bill: stock back via REVERSAL movements, lines + udhaar
    ledger soft-deleted, bill soft-deleted — one transaction. Idempotent:
    deleting an already-deleted bill does not reverse stock twice."""
    bill = get_bill(conn, bill_remote_id)
    if not bill:
        raise ValueError("Bill nahi mila")
    if bill["deleted"]:
        return bill
    ts = now_ms()
    with conn:
        _reverse_bill_stock(
            conn, bill_remote_id, ts, actor, device_id,
            f"Bill #{bill['bill_number']} hataya gaya — stock wapas")
        conn.execute(
            "UPDATE ledger SET deleted = 1, synced = 0, updated_at = ? "
            "WHERE bill_remote_id = ? AND deleted = 0",
            (ts, bill_remote_id),
        )
        conn.execute(
            "UPDATE bills SET deleted = 1, synced = 0, updated_at = ? "
            "WHERE remote_id = ?",
            (ts, bill_remote_id),
        )
    return get_bill(conn, bill_remote_id)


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
#
# Reconciliation model (Inventory 2.0):
# * parts.quantity is a materialized value synced last-write-wins by
#   updated_at, exactly as before.
# * stock_movements / ai_audit_logs are append-only ledgers synced by
#   remote_id. Pulling a movement NEVER changes parts.quantity — the
#   quantity already travelled with the part record — so a re-pull or a
#   duplicate movement can never double-apply stock.
# * If two devices change the same part offline, LWW keeps one quantity
#   while both devices' movements survive in the ledger. The ledger sum
#   then disagrees with quantity; that is a genuine conflict, not
#   something to auto-fix. reconcile_inventory() reports it and only
#   repairs the narrow determinable case (see its docstring).

def get_unsynced(conn, table):
    assert table in TABLES
    return _rows(conn, f"SELECT * FROM {table} WHERE synced = 0")


def mark_synced(conn, table, remote_id):
    assert table in TABLES
    conn.execute(f"UPDATE {table} SET synced = 1 WHERE remote_id = ?", (remote_id,))
    conn.commit()


def apply_remote(conn, table, record):
    """Cloud se aaya record local me lagao — last-write-wins (updated_at bada
    = jeeta). record: DATA_MODEL ke fields wala dict (remote_id lazmi).
    Local `id` nahi badalta. Unknown columns are ignored (a newer peer's
    extra fields must not crash sync, and column names never reach SQL
    unvalidated). Movements/audit rows are append-only: inserting one
    never touches parts.quantity, and re-applying the same remote_id is a
    no-op unless the remote copy is strictly newer."""
    assert table in TABLES
    if not record or not record.get("remote_id"):
        raise ValueError("Remote record me remote_id lazmi hai")
    rid = str(record["remote_id"])
    allowed = _table_columns(conn, table) - {"id", "synced", "remote_id"}
    cols = [k for k in record.keys() if k in allowed]
    values = {c: record[c] for c in cols}
    if table == "parts" and not values.get("unit"):
        values["unit"] = "pcs"
        if "unit" not in cols:
            cols.append("unit")
    if table == "parts" and not values.get("created_at"):
        values["created_at"] = values.get("updated_at") or now_ms()
        if "created_at" not in cols:
            cols.append("created_at")
    local = _row(conn, f"SELECT * FROM {table} WHERE remote_id = ?", (rid,))
    if local and int(local["updated_at"] or 0) >= int(values.get("updated_at") or 0):
        return False
    if table == "stock_movements" and not local:
        # FK guard: the part must exist locally first. Returning False
        # defers this movement to a later pull (pull reads the whole
        # collection, and parts sync before movements).
        if not get_part(conn, values.get("part_remote_id")):
            return False
    with conn:
        if local:
            assignments = ", ".join(f"{c} = ?" for c in cols)
            conn.execute(
                f"UPDATE {table} SET {assignments}, synced = 1 WHERE remote_id = ?",
                (*[values[c] for c in cols], rid),
            )
        else:
            all_cols = ["remote_id"] + cols
            placeholders = ", ".join("?" for _ in all_cols)
            conn.execute(
                f"INSERT INTO {table} ({', '.join(all_cols)}, synced) "
                f"VALUES ({placeholders}, 1)",
                (rid, *[values[c] for c in cols]),
            )
    return True


def reconcile_inventory(conn, apply=False, actor="user", device_id=""):
    """Compare each part's quantity with its movement ledger.

    Report-only by default. A part is *determinable* only when it has an
    OPENING movement, its movements form one unbroken previous->new chain
    in timestamp order, AND the part record itself is not newer than the
    last movement (a newer quantity means an LWW write happened after
    the ledger — a genuine conflict). Then the chain's final quantity is
    the ledger truth and the materialized quantity is simply stale.
    With apply=True, determinable parts are reset to the chain final and
    a zero-delta CORRECTION audit movement records old -> new. Anything
    else (legacy parts with no OPENING, branched chains from two offline
    devices, newer LWW quantity) is reported and never auto-changed.
    Returns a list of per-part dicts for parts that need attention."""
    report = []
    for part in list_parts(conn, include_deleted=True):
        movements = _rows(
            conn,
            "SELECT * FROM stock_movements WHERE part_remote_id = ? "
            "AND deleted = 0 ORDER BY created_at ASC, id ASC",
            (part["remote_id"],),
        )
        if not movements:
            if int(part["quantity"]) != 0:
                report.append({
                    "part_remote_id": part["remote_id"], "name": part["name"],
                    "quantity": int(part["quantity"]), "ledger_sum": 0,
                    "status": "no_movements", "determinable": False,
                    "detail": "Legacy stock — koi movement record nahi hai",
                })
            continue
        ledger_sum = sum(int(m["quantity_delta"]) for m in movements)
        has_opening = any(m["movement_type"] == "OPENING" for m in movements)
        running = None
        chain_ok = has_opening
        if chain_ok:
            for m in movements:
                if running is None:
                    if m["movement_type"] != "OPENING":
                        chain_ok = False
                        break
                    running = int(m["previous_quantity"])
                if int(m["quantity_delta"]) == 0 and \
                        int(m["new_quantity"]) == running:
                    continue  # earlier reconciliation audit row
                if int(m["previous_quantity"]) != running or \
                        int(m["new_quantity"]) - running != int(m["quantity_delta"]):
                    chain_ok = False
                    break
                running = int(m["new_quantity"])
        quantity = int(part["quantity"])
        if chain_ok and running == quantity and ledger_sum == quantity:
            continue  # ledger and quantity agree
        last_movement_at = max(int(m["created_at"]) for m in movements)
        determinable = bool(chain_ok and running is not None
                            and int(part["updated_at"] or 0) <= last_movement_at)
        entry = {
            "part_remote_id": part["remote_id"], "name": part["name"],
            "quantity": quantity, "ledger_sum": ledger_sum,
            "chain_final": running if chain_ok else None,
            "status": "drift" if determinable else "conflict",
            "determinable": determinable,
            "detail": ("Ledger chain saaf hai, quantity purani (stale) hai"
                       if determinable else
                       "Movement chain tooti/branched hai ya quantity "
                       "ledger se nayi hai — haath se dekho"),
            "repaired": False,
        }
        if apply and determinable and running != quantity:
            ts = now_ms()
            with conn:
                conn.execute(
                    "UPDATE parts SET quantity = ?, updated_at = ?, synced = 0 "
                    "WHERE remote_id = ?",
                    (running, ts, part["remote_id"]),
                )
                _insert_movement(
                    conn, part, "CORRECTION", 0, quantity, running,
                    reason="Reconciliation: quantity ledger chain se milayi",
                    actor=actor, device_id=device_id,
                    reference_type="reconciliation",
                    reference_remote_id=part["remote_id"], ts=ts)
            entry["repaired"] = True
            entry["quantity"] = running
        report.append(entry)
    return report


# ---------------- AI audit log ----------------

def log_ai_audit(conn, action, status="EXECUTED", summary="", details=None,
                 part_remote_id=None, actor="ai", device_id="",
                 prepared_action_id=None, expires_at=0, executed_at=0,
                 remote_id=None):
    """Append one AI audit row. `details` is a JSON-serialisable dict
    (arguments/result); it is stored as JSON text in `details`."""
    ts = now_ms()
    rid = remote_id or new_remote_id()
    if isinstance(details, str):
        details_text = details
    else:
        details_text = json.dumps(details or {}, ensure_ascii=False,
                                   default=str)[:8000]
    with conn:
        conn.execute(
            """INSERT INTO ai_audit_logs (remote_id, action, status, summary,
               details, part_remote_id, actor, device_id, prepared_action_id,
               expires_at, executed_at, created_at, updated_at, deleted, synced)
               VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,0,0)""",
            (rid, _clean_text(action, max_len=100),
             _clean_text(status, max_len=50) or "EXECUTED",
             _clean_text(summary, max_len=1000), details_text,
             part_remote_id, _clean_text(actor or "ai", max_len=100),
             _device_id(conn, device_id), prepared_action_id,
             int(expires_at or 0), int(executed_at or 0), ts, ts),
        )
    return get_ai_audit(conn, rid)


def get_ai_audit(conn, remote_id):
    return _row(conn, "SELECT * FROM ai_audit_logs WHERE remote_id = ?",
                (remote_id,))


def update_ai_audit(conn, remote_id, status=None, summary=None, details=None,
                    executed_at=None):
    row = get_ai_audit(conn, remote_id)
    if not row:
        raise ValueError("AI audit record nahi mila")
    sets, params = [], []
    if status is not None:
        sets.append("status = ?")
        params.append(_clean_text(status, max_len=50))
    if summary is not None:
        sets.append("summary = ?")
        params.append(_clean_text(summary, max_len=1000))
    if details is not None:
        sets.append("details = ?")
        params.append(details if isinstance(details, str) else
                      json.dumps(details, ensure_ascii=False,
                                  default=str)[:8000])
    if executed_at is not None:
        sets.append("executed_at = ?")
        params.append(int(executed_at))
    sets.append("updated_at = ?")
    params.append(now_ms())
    sets.append("synced = 0")
    with conn:
        conn.execute(
            f"UPDATE ai_audit_logs SET {', '.join(sets)} WHERE remote_id = ?",
            (*params, remote_id),
        )
    return get_ai_audit(conn, remote_id)


def list_ai_audit_logs(conn, limit=50, status=None, action=None):
    limit = max(1, min(_require_int(limit, "Limit", minimum=1), 500))
    where, params = ["deleted = 0"], []
    if status:
        where.append("status = ?")
        params.append(str(status))
    if action:
        where.append("action = ?")
        params.append(str(action))
    return _rows(
        conn,
        f"SELECT * FROM ai_audit_logs WHERE {' AND '.join(where)} "
        "ORDER BY created_at DESC, id DESC LIMIT ?",
        (*params, limit),
    )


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

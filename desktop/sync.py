"""DukanManager Desktop — Firebase Auth + Firestore sync (REST, sirf stdlib).

Android app Firebase SDK istemal karta hai; desktop ke liye wahi kaam
Identity Toolkit + Firestore ke REST API se hota hai — koi bahari package nahi.
Data path bilkul wahi hai: shops/{uid}/<collection>/{remoteId} (DATA_MODEL.md).

Jab tak config.py me asli Web config nahi padta, har function
SyncNotConfigured uthayega aur app Local mode me rahega.

Note (v1 ki saadgi): desktop pull har sync me poori collection padhta hai
(dukaan ke size par ye theek hai); Android filtered query (updatedAt > lastPull)
istemal karta hai. Dono taraf last-write-wins ek hi hai.

Inventory 2.0 reconciliation: parts.quantity is the materialized stock
value and syncs last-write-wins with the part record. stockMovements and
aiAuditLogs are append-only ledgers keyed by remoteId; pulling a movement
never changes quantity (db.apply_remote only inserts/updates the ledger
row), so re-pulls and duplicate movements cannot double-apply stock. If
two devices edit the same part offline, LWW keeps one quantity while both
movement histories survive; db.reconcile_inventory() reports that drift
and only auto-repairs the determinable unbroken-chain case.
"""

import json
import time
import urllib.error
import urllib.parse
import urllib.request

import db
from config import FIREBASE_CONFIGURED, FIREBASE_WEB_CONFIG

# COLLECTIONS neeche hai — (sqlite_col, firestore_field, type) triples, DATA_MODEL.md se.
# type: "s" string, "i" int, "f" float, "b" bool. `id`/`synced` kabhi nahi jate.
COLLECTIONS = {
    # table -> (Firestore collection, [(sqlite_col, firestore_field, type), ...])
    # Firestore field naam Android (SyncManager.kt) jaise camelCase hain — dono
    # variants ke documents bilkul ek jaise bante hain. Type: "s"/"i"/"f"/"b".
    "shop_profile": ("shopProfile", [
        ("shop_name", "shopName", "s"), ("owner_name", "ownerName", "s"),
        ("address", "address", "s"), ("phone", "phone", "s"), ("gstin", "gstin", "s"),
        ("updated_at", "updatedAt", "i"), ("deleted", "deleted", "b"),
    ]),
    "parts": ("parts", [
        ("name", "name", "s"), ("part_number", "partNumber", "s"), ("brand", "brand", "s"),
        ("vehicle_company", "vehicleCompany", "s"), ("vehicle_model", "vehicleModel", "s"),
        ("rack_location", "rackLocation", "s"), ("hsn_code", "hsnCode", "s"),
        ("gst_rate", "gstRate", "f"), ("price", "price", "f"),
        ("cost_price", "costPrice", "f"), ("quantity", "quantity", "i"),
        ("low_stock_at", "lowStockAt", "i"),
        ("category", "category", "s"), ("barcode", "barcode", "s"),
        ("unit", "unit", "s"), ("supplier", "supplier", "s"),
        ("description", "description", "s"), ("notes", "notes", "s"),
        ("desired_stock_level", "desiredStockLevel", "i"),
        ("created_at", "createdAt", "i"),
        ("vehicle_variant", "vehicleVariant", "s"),
        ("vehicle_year_range", "vehicleYearRange", "s"),
        ("updated_at", "updatedAt", "i"),
        ("deleted", "deleted", "b"),
    ]),
    # Append-only ledger. Canonical Firestore fields: partRemoteId, type,
    # delta, previousQuantity, newQuantity, reason, timestamp, actor,
    # deviceId, referenceType, referenceId, reversalOfRemoteId, updatedAt,
    # deleted. (part_name/reversed_by_remote_id stay local-only.)
    # Parts sync before movements so the local FK target exists on pull.
    "stock_movements": ("stockMovements", [
        ("part_remote_id", "partRemoteId", "s"),
        ("movement_type", "type", "s"), ("quantity_delta", "delta", "i"),
        ("previous_quantity", "previousQuantity", "i"),
        ("new_quantity", "newQuantity", "i"), ("reason", "reason", "s"),
        ("created_at", "timestamp", "i"), ("actor", "actor", "s"),
        ("device_id", "deviceId", "s"),
        ("reference_type", "referenceType", "s"),
        ("reference_remote_id", "referenceId", "s"),
        ("reverses_remote_id", "reversalOfRemoteId", "s"),
        ("updated_at", "updatedAt", "i"), ("deleted", "deleted", "b"),
    ]),
    "purchases": ("purchases", [
        ("supplier_name", "supplierName", "s"), ("part_remote_id", "partRemoteId", "s"),
        ("part_name", "partName", "s"), ("quantity", "quantity", "i"),
        ("purchase_price", "purchasePrice", "f"), ("gst_rate", "gstRate", "f"),
        ("gst_amount", "gstAmount", "f"), ("total_cost", "totalCost", "f"),
        ("created_at", "createdAt", "i"), ("updated_at", "updatedAt", "i"),
        ("deleted", "deleted", "b"),
    ]),
    "bills": ("bills", [
        ("bill_number", "billNumber", "i"), ("customer_remote_id", "customerRemoteId", "s"),
        ("customer_name", "customerName", "s"), ("customer_gstin", "customerGstin", "s"),
        ("vehicle_remote_id", "vehicleRemoteId", "s"),
        ("vehicle_number", "vehicleNumber", "s"), ("vehicle_model", "vehicleModel", "s"),
        ("shop_gstin", "shopGstin", "s"), ("subtotal", "subtotal", "f"),
        ("discount_type", "discountType", "s"), ("discount", "discount", "f"),
        ("price_includes_gst", "priceIncludesGst", "b"), ("sale_type", "saleType", "s"),
        ("taxable_value", "taxableValue", "f"), ("cgst_amount", "cgstAmount", "f"),
        ("sgst_amount", "sgstAmount", "f"), ("igst_amount", "igstAmount", "f"),
        ("gst_total", "gstTotal", "f"), ("round_off", "roundOff", "f"),
        ("total", "total", "f"), ("cost_total", "costTotal", "f"),
        ("profit", "profit", "f"), ("paid_amount", "paidAmount", "f"),
        ("created_at", "createdAt", "i"), ("updated_at", "updatedAt", "i"),
        ("deleted", "deleted", "b"),
    ]),
    "bill_items": ("billItems", [
        ("bill_remote_id", "billRemoteId", "s"), ("product_remote_id", "productRemoteId", "s"),
        ("product_name", "productName", "s"), ("hsn_code", "hsnCode", "s"),
        ("gst_rate", "gstRate", "f"), ("price", "price", "f"),
        ("cost_price", "costPrice", "f"), ("quantity", "quantity", "i"),
        ("line_total", "lineTotal", "f"), ("taxable_amount", "taxableAmount", "f"),
        ("tax_amount", "taxAmount", "f"), ("updated_at", "updatedAt", "i"),
        ("deleted", "deleted", "b"),
    ]),
    "customers": ("customers", [
        ("name", "name", "s"), ("phone", "phone", "s"), ("gstin", "gstin", "s"),
        ("vehicle_number", "vehicleNumber", "s"), ("vehicle_model", "vehicleModel", "s"),
        ("address", "address", "s"), ("notes", "notes", "s"),
        ("updated_at", "updatedAt", "i"), ("deleted", "deleted", "b"),
    ]),
    "vehicles": ("vehicles", [
        ("vehicle_number", "vehicleNumber", "s"), ("company", "company", "s"),
        ("model", "model", "s"), ("customer_remote_id", "customerRemoteId", "s"),
        ("customer_name", "customerName", "s"), ("notes", "notes", "s"),
        ("updated_at", "updatedAt", "i"), ("deleted", "deleted", "b"),
    ]),
    "ledger": ("ledger", [
        ("customer_remote_id", "customerRemoteId", "s"), ("type", "type", "s"),
        ("amount", "amount", "f"), ("note", "note", "s"),
        ("bill_remote_id", "billRemoteId", "s"), ("created_at", "createdAt", "i"),
        ("updated_at", "updatedAt", "i"), ("deleted", "deleted", "b"),
    ]),
    # Append-only AI audit. Canonical Firestore fields: action, status,
    # summary, details, partRemoteId, actor, deviceId, timestamp,
    # updatedAt, deleted. Prepared-action expiry/execution columns stay
    # local-only, so a prepared action can only be confirmed on the
    # device that prepared it.
    "ai_audit_logs": ("aiAuditLogs", [
        ("action", "action", "s"), ("status", "status", "s"),
        ("summary", "summary", "s"), ("details", "details", "s"),
        ("part_remote_id", "partRemoteId", "s"), ("actor", "actor", "s"),
        ("device_id", "deviceId", "s"), ("created_at", "timestamp", "i"),
        ("updated_at", "updatedAt", "i"), ("deleted", "deleted", "b"),
    ]),
}

NULLABLE = {"part_remote_id", "customer_remote_id", "product_remote_id", "bill_remote_id",
            "vehicle_remote_id", "reference_remote_id", "reverses_remote_id"}


class SyncNotConfigured(Exception):
    pass


class SyncError(Exception):
    pass


def _require_config():
    if not FIREBASE_CONFIGURED:
        raise SyncNotConfigured(
            "Firebase configure nahi hai — config.py me apne Firebase project ki "
            "Web config daalo (README ka 'Firebase setup' hissa dekho)."
        )


def _request(url, payload=None, headers=None, method=None):
    data = json.dumps(payload).encode() if payload is not None else None
    req = urllib.request.Request(url, data=data, method=method or ("POST" if data else "GET"))
    req.add_header("Content-Type", "application/json")
    for k, v in (headers or {}).items():
        req.add_header(k, v)
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            return json.loads(resp.read().decode())
    except urllib.error.HTTPError as e:
        try:
            detail = json.loads(e.read().decode()).get("error", {}).get("message", str(e))
        except Exception:
            detail = str(e)
        raise SyncError(f"Firebase error: {detail}") from e
    except urllib.error.URLError as e:
        raise SyncError(f"Internet nahi chal raha lagta hai: {e.reason}") from e


# ---------------- Auth (Email/Password) ----------------

def _auth_call(conn, endpoint, email, password):
    _require_config()
    api_key = FIREBASE_WEB_CONFIG["apiKey"]
    result = _request(
        f"https://identitytoolkit.googleapis.com/v1/accounts:{endpoint}?key={api_key}",
        {"email": email.strip(), "password": password, "returnSecureToken": True},
    )
    db.set_meta(conn, "uid", result["localId"])
    db.set_meta(conn, "email", result.get("email", email.strip()))
    db.set_meta(conn, "id_token", result["idToken"])
    db.set_meta(conn, "refresh_token", result["refreshToken"])
    db.set_meta(conn, "token_expiry", str(db.now_ms() + int(result["expiresIn"]) * 1000))
    return result["localId"]


def sign_up(conn, email, password):
    """Naya account — pehli baar dukaan setup."""
    return _auth_call(conn, "signUp", email, password)


def sign_in(conn, email, password):
    """Wahi email jo phone par hai — wahi dukaan ka data milega."""
    return _auth_call(conn, "signInWithPassword", email, password)


def sign_out(conn):
    for key in ("uid", "email", "id_token", "refresh_token", "token_expiry"):
        db.set_meta(conn, key, "")


def current_uid(conn):
    return db.get_meta(conn, "uid") or None


def _id_token(conn):
    expiry = int(db.get_meta(conn, "token_expiry", "0") or 0)
    if expiry - 60_000 > db.now_ms():
        return db.get_meta(conn, "id_token")
    refresh = db.get_meta(conn, "refresh_token")
    if not refresh:
        raise SyncError("Login nahi hai — pehle email/password se login karo.")
    api_key = FIREBASE_WEB_CONFIG["apiKey"]
    result = _request(
        f"https://securetoken.googleapis.com/v1/token?key={api_key}",
        {"grant_type": "refresh_token", "refresh_token": refresh},
    )
    db.set_meta(conn, "id_token", result["id_token"])
    db.set_meta(conn, "refresh_token", result["refresh_token"])
    db.set_meta(conn, "token_expiry", str(db.now_ms() + int(result["expires_in"]) * 1000))
    return result["id_token"]


# ---------------- Firestore value conversion ----------------

def _to_fs(value, ftype):
    if value is None:
        return {"nullValue": None}
    if ftype == "b":
        return {"booleanValue": bool(value)}
    if ftype == "i":
        return {"integerValue": str(int(value))}
    if ftype == "f":
        return {"doubleValue": float(value)}
    return {"stringValue": str(value)}


def _from_fs(fvalue):
    if "stringValue" in fvalue:
        return fvalue["stringValue"]
    if "integerValue" in fvalue:
        return int(fvalue["integerValue"])
    if "doubleValue" in fvalue:
        return float(fvalue["doubleValue"])
    if "booleanValue" in fvalue:
        return bool(fvalue["booleanValue"])
    return None  # nullValue


def _doc_url(uid, collection, remote_id=None):
    project = FIREBASE_WEB_CONFIG["projectId"]
    q = lambda s: urllib.parse.quote(str(s), safe="")
    base = (
        f"https://firestore.googleapis.com/v1/projects/{q(project)}"
        f"/databases/(default)/documents/shops/{q(uid)}/{q(collection)}"
    )
    return f"{base}/{q(remote_id)}" if remote_id else base


# ---------------- Push / Pull ----------------

def push_all(conn, uid, token):
    pushed = 0
    for table, (collection, fields) in COLLECTIONS.items():
        for row in db.get_unsynced(conn, table):
            body = {"fields": {}}
            for col, fs_name, ftype in fields:
                value = row.get(col)
                if value is None and col in NULLABLE:
                    body["fields"][fs_name] = {"nullValue": None}
                else:
                    body["fields"][fs_name] = _to_fs(value, ftype)
            _request(
                _doc_url(uid, collection, row["remote_id"]),
                body,
                headers={"Authorization": f"Bearer {token}"},
                method="PATCH",
            )
            db.mark_synced(conn, table, row["remote_id"])
            pushed += 1
    return pushed


def pull_all(conn, uid, token):
    pulled = 0
    for table, (collection, fields) in COLLECTIONS.items():
        page_token = None
        while True:
            url = _doc_url(uid, collection) + "?pageSize=300"
            if page_token:
                url += f"&pageToken={page_token}"
            result = _request(url, headers={"Authorization": f"Bearer {token}"})
            for doc in result.get("documents", []):
                remote_id = doc["name"].rstrip("/").split("/")[-1]
                fs_fields = doc.get("fields", {})
                record = {"remote_id": remote_id}
                for col, fs_name, ftype in fields:
                    if fs_name in fs_fields:
                        raw = _from_fs(fs_fields[fs_name])
                    else:
                        raw = None
                    if raw is None:
                        record[col] = None if col in NULLABLE else (
                            0 if ftype in ("i", "f") else (0 if ftype == "b" else "")
                        )
                    elif ftype == "i":
                        record[col] = int(raw)
                    elif ftype == "f":
                        record[col] = float(raw)
                    elif ftype == "b":
                        record[col] = 1 if raw else 0
                    else:
                        record[col] = str(raw)
                if db.apply_remote(conn, table, record):
                    pulled += 1
            page_token = result.get("nextPageToken")
            if not page_token:
                break
    return pulled


def sync_all(conn):
    """Login ke baad ek pura sync round: pehle push, phir pull. (pushed, pulled) wapas."""
    _require_config()
    uid = current_uid(conn)
    if not uid:
        raise SyncError("Login nahi hai — pehle email/password se login karo.")
    token = _id_token(conn)
    pushed = push_all(conn, uid, token)
    pulled = pull_all(conn, uid, token)
    db.set_meta(conn, "last_sync", str(db.now_ms()))
    return pushed, pulled


def reconciliation_report(conn):
    """Inventory drift/conflict report (see db.reconcile_inventory).
    Report-only: sync itself never rewrites quantity from movements."""
    return db.reconcile_inventory(conn, apply=False)

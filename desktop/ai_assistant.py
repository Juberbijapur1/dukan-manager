"""DukanManager Desktop — Shop Sahayak (on-device AI assistant).

Android ke AiAssistant.kt ka mirror:
- Pehle app ke data se compact snapshot/context banta hai (dukaan profile,
  aaj ki bikri, stock, graahak + udhaar, gaadiyon ke record, mahine ka GST).
- Jawab sirf usi data se — numbers kabhi khud nahi bante.
- Bundled GGUF model + llama.cpp runtime ho to model jawab deta hai;
  warna rule-based DataAnswers wahi data se seedha jawab deta hai.

llama.cpp desktop par: models/ folder me asli .gguf rakho aur llama.cpp ka
llama-cli binary PATH par ya models/ me rakho (TODO wiring neeche LlamaCppEngine me).
"""

import os
import subprocess
from datetime import datetime

import db
import gst as gst_calc

MODEL_NAME = "qwen2.5-0.5b-instruct-q4_k_m.gguf"

SYSTEM_PROMPT = (
    "Tum ek vehicle spare parts dukaan ke sahayak ho. Neeche dukaan ka asal data "
    "(CONTEXT) diya hai. Jawab sirf usi data se do — numbers bilkul khud mat banao. "
    "Data me jawab na ho to saaf kaho 'ye data me nahi hai'. Jawab chhota, saaf "
    "Hinglish (Roman Hindi) me do."
)


def _money(v):
    return f"Rs. {float(v):,.0f}" if float(v) == int(float(v)) else f"Rs. {float(v):,.2f}"


# ---------------- Snapshot / context ----------------

def build_snapshot(conn):
    profile = db.get_profile(conn)
    parts = db.list_parts(conn)
    customers = db.list_customers(conn)
    vehicles = db.list_vehicles(conn)
    bills = db.list_bills(conn)
    balances = db.all_balances(conn)

    today = db.daily_report(conn, db.now_ms())
    month = db.monthly_gst_report(conn, db.now_ms())
    date_fmt = "%d %b"

    vehicle_facts = []
    for v in vehicles:
        vbills = db.bills_for_vehicle(conn, v["remote_id"])
        work = []
        spent = 0.0
        for bill in vbills:
            spent += bill["total"]
            for item in db.bill_items(conn, bill["remote_id"]):
                d = datetime.fromtimestamp(bill["created_at"] / 1000).strftime(date_fmt)
                work.append(f"{d}: {item['product_name']} x{item['quantity']} — {_money(item['line_total'])}")
        vehicle_facts.append({
            "number": v["vehicle_number"],
            "label": " ".join(x for x in [v["company"], v["model"]] if x),
            "owner": v["customer_name"],
            "recent_work": work[:8],
            "total_spent": spent,
        })

    return {
        "shop_name": profile["shop_name"],
        "owner_name": profile["owner_name"],
        "shop_phone": profile["phone"],
        "shop_gstin": profile["gstin"],
        "today_sales": today["total_sales"],
        "today_bills": today["bill_count"],
        "today_profit": today["profit"],
        "month_gst_collected": month["gst_collected"],
        "month_gst_paid": month["gst_paid"],
        "month_gst_net": month["net_payable"],
        "total_outstanding": db.total_outstanding(conn),
        "low_stock": [f"{p['name']} (sirf {p['quantity']} bacha)" for p in db.low_stock(conn)],
        "stock_lines": [
            f"{p['name']} — stock {p['quantity']}, keemat {_money(p['price'])}"
            + (f", {' '.join(x for x in [p['vehicle_company'], p['vehicle_model']] if x)} ke liye"
               if (p["vehicle_company"] or p["vehicle_model"]) else "")
            for p in parts
        ],
        "customers": [
            {"name": c["name"], "phone": c["phone"],
             "balance": balances.get(c["remote_id"], 0.0),
             "vehicle": c["vehicle_model"]}
            for c in customers
        ],
        "vehicles": vehicle_facts,
    }


def context_text(s):
    out = []
    out.append(f"DUKAAN: {s['shop_name']}; malik: {s['owner_name'] or '-'}; "
               f"phone: {s['shop_phone'] or '-'}; GSTIN: {s['shop_gstin'] or 'nahi bhara'}")
    out.append(f"AAJ: bikri {_money(s['today_sales'])}, {s['today_bills']} bill, "
               f"munafa {_money(s['today_profit'])}")
    out.append(f"IS MAHINE GST: collected {_money(s['month_gst_collected'])}, "
               f"paid (input) {_money(s['month_gst_paid'])}, net payable {_money(s['month_gst_net'])}")
    out.append(f"KUL BAKAYA: {_money(s['total_outstanding'])}")
    out.append("LOW STOCK: " + ("koi nahi" if not s["low_stock"] else "; ".join(s["low_stock"])))
    out.append("STOCK:")
    out += [f"- {line}" for line in s["stock_lines"][:60]]
    out.append("GRAAHAK (naam — udhaar bakaya):")
    out += [f"- {c['name']}: {_money(c['balance'])}" +
            (f" ({c['vehicle']})" if c["vehicle"] else "") for c in s["customers"][:40]]
    out.append("GAADIYAN:")
    for v in s["vehicles"][:30]:
        out.append(f"- {v['number']} {v['label']}, malik {v['owner'] or '-'}, "
                   f"kul kharcha {_money(v['total_spent'])}")
        out += [f"    {w}" for w in v["recent_work"]]
    return "\n".join(out)


# ---------------- Data se seedha jawab ----------------

def answer_question(question, s):
    q = question.lower()
    if ("dukaan" in q and ("naam" in q or "name" in q)) or "hamari dukaan" in q:
        ans = f"Hamari dukaan ka naam hai: {s['shop_name']}."
        if s["owner_name"]:
            ans += f" Malik: {s['owner_name']}."
        if s["shop_phone"]:
            ans += f" Phone: {s['shop_phone']}."
        if s["shop_gstin"]:
            ans += f" GSTIN: {s['shop_gstin']}."
        return ans
    if "gst" in q and ("mahin" in q or "month" in q or "is mahine" in q):
        return (f"Is mahine GST collected {_money(s['month_gst_collected'])}, "
                f"kharid par diya (input) {_money(s['month_gst_paid'])}, "
                f"net GST payable {_money(s['month_gst_net'])} hai.")
    if "aaj" in q and ("sale" in q or "bikri" in q or "kitn" in q):
        return (f"Aaj ki kul bikri {_money(s['today_sales'])} hai "
                f"({s['today_bills']} bill bane). Aaj ka munafa lagbhag {_money(s['today_profit'])} hai.")
    if "sabse zyada udhaar" in q or "sabse zyada bakaya" in q:
        debtors = [c for c in s["customers"] if c["balance"] > 0]
        if not debtors:
            return "Abhi kisi graahak par udhaar bakaya nahi hai."
        top = max(debtors, key=lambda c: c["balance"])
        return f"Sabse zyada udhaar {top['name']} par hai: {_money(top['balance'])}."
    if "kul bakaya" in q or "kul udhaar" in q or "udhaar wale" in q:
        debtors = [c for c in s["customers"] if c["balance"] > 0]
        detail = "; ".join(f"{c['name']}: {_money(c['balance'])}" for c in debtors)
        return f"Sab graahakon ka kul bakaya {_money(s['total_outstanding'])} hai." + \
            (f" Udhaar wale: {detail}." if detail else "")
    if "low stock" in q or "khatm" in q or "kam stock" in q:
        if not s["low_stock"]:
            return "Abhi koi part low stock me nahi hai."
        return "Ye parts khatm hone wale hain: " + "; ".join(s["low_stock"]) + "."
    for c in s["customers"]:
        parts = [p for p in c["name"].lower().split() if len(p) > 2]
        if c["name"].lower() in q or any(p in q for p in parts):
            ans = f"{c['name']}"
            if c["vehicle"]:
                ans += f" ({c['vehicle']})"
            ans += f" — udhaar bakaya: {_money(c['balance'])}."
            if c["phone"]:
                ans += f" Phone: {c['phone']}."
            return ans
    squeezed = q.replace(" ", "")
    for v in s["vehicles"]:
        if v["number"].lower().replace(" ", "") in squeezed or \
                (v["label"] and v["label"].lower() in q):
            ans = f"{v['number']} ({v['label']}), malik {v['owner'] or '-'}. "
            ans += f"Is gaadi par kul {_money(v['total_spent'])} ka kaam/parts hue hain. "
            if not v["recent_work"]:
                ans += "Abhi is gaadi ka koi bill record nahi hai."
            else:
                ans += "Record: " + "; ".join(v["recent_work"]) + "."
            return ans
    for line in s["stock_lines"]:
        name = line.split(" — ")[0]
        if any(w.lower() in q for w in name.split() if len(w) > 3):
            return line + "."
    return ("Is sawal ka pakka jawab mere paas maujood data me nahi mila. "
            f"Main ye bata sakta hoon: aaj ki bikri {_money(s['today_sales'])}, "
            f"kul bakaya {_money(s['total_outstanding'])}, aur " +
            ("koi part low stock me nahi hai." if not s["low_stock"]
             else "low stock: " + ", ".join(s["low_stock"]) + "."))


# ---------------- llama.cpp engine (bundled model) ----------------

def bundled_model_path():
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "models", MODEL_NAME)
    if os.path.exists(path):
        with open(path, "rb") as f:
            if f.read(4) == b"GGUF":
                return path
    return None


class LlamaCppEngine:
    """llama.cpp ka llama-cli chala kar jawab — binary na ho to is_ready False.

    TODO(llama.cpp desktop): llama.cpp release se llama-cli.exe lo aur ya to
    PATH par rakho ya models/ folder me; phir ye engine apne aap chal padega.
    """

    def __init__(self, model_path):
        self.model_path = model_path
        self.binary = None
        for candidate in ("llama-cli", "llama-cli.exe",
                          os.path.join(os.path.dirname(os.path.abspath(__file__)),
                                       "models", "llama-cli.exe")):
            try:
                subprocess.run([candidate, "--help"], capture_output=True, timeout=5)
                self.binary = candidate
                break
            except Exception:
                continue

    @property
    def is_ready(self):
        return self.model_path is not None and self.binary is not None

    def generate(self, prompt, max_tokens=256):
        result = subprocess.run(
            [self.binary, "-m", self.model_path, "-p", prompt,
             "-n", str(max_tokens), "--temp", "0.2", "-no-cnv"],
            capture_output=True, text=True, timeout=120,
        )
        return result.stdout.strip()


class AiAssistant:
    def __init__(self, conn):
        self.conn = conn
        model = bundled_model_path()
        self.engine = LlamaCppEngine(model) if model else None
        self.model_bundled = model is not None

    @property
    def model_ready(self):
        return self.engine is not None and self.engine.is_ready

    def ask(self, question):
        """(jawab, from_model) — model taiyaar na ho to data se seedha jawab."""
        snapshot = build_snapshot(self.conn)
        if self.model_ready:
            prompt = (SYSTEM_PROMPT + "\n\nCONTEXT:\n" + context_text(snapshot) +
                      f"\n\nSAWAL: {question}\nJAWAB:")
            try:
                text = self.engine.generate(prompt)
                if text:
                    return text, True
            except Exception:
                pass
        return answer_question(question, snapshot), False

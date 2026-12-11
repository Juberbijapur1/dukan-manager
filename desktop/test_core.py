"""DukanManager Desktop — core logic ka smoke test (GUI nahi, sirf data layer).

Chalao:  python test_core.py
Sab PASS aaye to data layer ke niyam (stock-in, GST bill, edit, udhaar,
report, GST summary, PDF, AI context) sahi hain.
"""

import os
import tempfile

import ai_assistant
import bills_pdf
import db
import gst


def main():
    path = os.path.join(tempfile.mkdtemp(), "test.db")
    conn = db.connect(path)
    failures = []

    def check(label, actual, expected):
        ok = actual == expected
        print(f"{'PASS' if ok else 'FAIL'}  {label}: {actual!r} (expected {expected!r})")
        if not ok:
            failures.append(label)

    # 0. Profile default placeholder
    profile = db.get_profile(conn)
    check("default dukaan naam", profile["shop_name"], "Apni Dukaan")
    db.save_profile(conn, {"shop_name": "Sharma Auto Parts", "owner_name": "Juber",
                           "address": "Main Road", "phone": "9000000000",
                           "gstin": "29ABCDE1234F1Z5"})
    check("profile save", db.get_profile(conn)["shop_name"], "Sharma Auto Parts")

    # 1. Part banao (GST 18% default)
    part = db.save_part(conn, {
        "name": "Brake Pad Set — Front", "part_number": "BP-2041", "brand": "Bosch",
        "vehicle_company": "Mahindra", "vehicle_model": "Bolero",
        "rack_location": "Rack A-2", "hsn_code": "8708",
        "price": 1450.0, "cost_price": 0.0, "quantity": 0, "low_stock_at": 2,
    })
    check("naya part stock", part["quantity"], 0)
    check("default GST rate", part["gst_rate"], 18.0)
    check("low stock me hai", len(db.low_stock(conn)), 1)

    # 2. Stock-in: 10 @ ₹1150, GST 18% -> input GST 2070
    purchase = db.record_purchase(conn, "Sharma Auto Distributors", part["remote_id"], 10, 1150.0)
    check("purchase total", purchase["total_cost"], 11500.0)
    check("purchase input GST", purchase["gst_amount"], 2070.0)
    part = db.get_part(conn, part["remote_id"])
    check("stock-in ke baad stock", part["quantity"], 10)
    check("cost price update", part["cost_price"], 1150.0)

    # 3. Graahak + gaadi + GST bill: 2 brake pad, FLAT discount 100, cash 1000
    #    subtotal 2900 -> taxable 2800 -> GST 504 (CGST 252 + SGST 252) -> total 3304
    cust = db.save_customer(conn, {
        "name": "Ramesh Patil", "phone": "9876543210", "gstin": "",
        "vehicle_number": "MH 12 AB 1234", "vehicle_model": "Mahindra Bolero",
    })
    vehicle = db.save_vehicle(conn, {
        "vehicle_number": "MH 12 AB 1234", "company": "Mahindra", "model": "Bolero",
        "customer_remote_id": cust["remote_id"], "customer_name": cust["name"],
    })
    bill = db.create_bill(
        conn, [(part["remote_id"], 2)], customer=cust, vehicle=vehicle,
        discount_type="FLAT", discount_value=100.0, paid_amount=1000.0,
    )
    check("bill number", bill["bill_number"], 1)
    check("bill subtotal", bill["subtotal"], 2900.0)
    check("bill taxable", bill["taxable_value"], 2800.0)
    check("bill CGST", bill["cgst_amount"], 252.0)
    check("bill SGST", bill["sgst_amount"], 252.0)
    check("bill GST kul", bill["gst_total"], 504.0)
    check("bill grand total", bill["total"], 3304.0)
    check("bill munafa", bill["profit"], 500.0)
    check("bill par dukaan GSTIN", bill["shop_gstin"], "29ABCDE1234F1Z5")
    check("bill par gaadi link", bill["vehicle_remote_id"], vehicle["remote_id"])
    check("bill par gaadi number", bill["vehicle_number"], "MH 12 AB 1234")
    part = db.get_part(conn, part["remote_id"])
    check("bill ke baad stock", part["quantity"], 8)
    check("udhaar balance", db.customer_balance(conn, cust["remote_id"]), 2304.0)
    items = db.bill_items(conn, bill["remote_id"])
    check("bill lines", len(items), 1)
    check("line taxable", items[0]["taxable_amount"], 2800.0)
    check("line tax", items[0]["tax_amount"], 504.0)
    check("gaadi ke bills", len(db.bills_for_vehicle(conn, vehicle["remote_id"])), 1)

    # 4. Vasuli 800 -> balance 1504
    db.add_ledger_entry(conn, cust["remote_id"], "PAYMENT", 800.0, "Cash vasuli")
    check("vasuli ke baad balance", db.customer_balance(conn, cust["remote_id"]), 1504.0)
    check("kul bakaya", db.total_outstanding(conn), 1504.0)

    # 5. Walk-in pura cash bill: 1 x 1450 -> taxable 1450, GST 261, total 1711
    bill2 = db.create_bill(conn, [(part["remote_id"], 1)], customer=None)
    check("walk-in bill total", bill2["total"], 1711.0)
    check("walk-in paid default pura", bill2["paid_amount"], 1711.0)
    check("kul bakaya wahi", db.total_outstanding(conn), 1504.0)

    # 6. Aaj ki report
    report = db.daily_report(conn, db.now_ms())
    check("report bill count", report["bill_count"], 2)
    check("report kul bikri", report["total_sales"], 5015.0)
    check("report cash aaya", report["cash_received"], 2711.0)
    check("report udhaar gaya", report["udhaar_given"], 2304.0)
    check("report vasuli", report["payments_received"], 800.0)
    check("report munafa", report["profit"], 800.0)
    check("report GST jama", report["gst_collected"], 765.0)

    # 7. Monthly GST summary: collected 765, paid (input) 2070, net -1305 (credit)
    month = db.monthly_gst_report(conn, db.now_ms())
    check("mahina GST collected", month["gst_collected"], 765.0)
    check("mahina GST paid", month["gst_paid"], 2070.0)
    check("mahina net payable", month["net_payable"], -1305.0)

    # 8. GST calculator ke alag cases (gst.py seedha)
    inter = gst.calculate_bill(
        [{"name": "X", "hsn_code": "8708", "gst_rate": 28.0, "unit_price": 1000.0,
          "unit_cost": 700.0, "quantity": 1}],
        discount_type="PERCENT", discount_value=10.0, sale_type="INTER")
    check("INTER taxable", inter["taxable_value"], 900.0)
    check("INTER IGST", inter["igst_amount"], 252.0)
    check("INTER total", inter["grand_total"], 1152.0)
    incl = gst.calculate_bill(
        [{"name": "Y", "hsn_code": "8708", "gst_rate": 18.0, "unit_price": 1180.0,
          "unit_cost": 800.0, "quantity": 1}],
        price_includes_gst=True)
    check("inclusive taxable", incl["taxable_value"], 1000.0)
    check("inclusive GST", incl["gst_total"], 180.0)
    check("inclusive total", incl["grand_total"], 1180.0)
    check("shabdon me", gst.amount_in_words(2800.0), "Rupees Two Thousand Eight Hundred Only")
    check("shabdon me lakh", gst.amount_in_words(125000.0), "Rupees One Lakh Twenty Five Thousand Only")

    # 9. Bill EDIT: bill2 ki qty 1 -> 3 (stock pehle 7 tha: 10-2-1)
    part = db.get_part(conn, part["remote_id"])
    check("edit se pehle stock", part["quantity"], 7)
    edited = db.update_bill(conn, bill2["remote_id"], [(part["remote_id"], 3)], customer=None)
    check("edit bill number wahi", edited["bill_number"], 2)
    check("edit total (3x1450+GST)", edited["total"], 5133.0)
    part = db.get_part(conn, part["remote_id"])
    check("edit ke baad stock", part["quantity"], 5)
    check("edit items ek hi line", len(db.bill_items(conn, bill2["remote_id"])), 1)

    # 10. Negative stock allowed (UI spec: sale block nahi hoti)
    bill3 = db.create_bill(conn, [(part["remote_id"], 9)], customer=None)
    part = db.get_part(conn, part["remote_id"])
    check("negative stock gaya", part["quantity"], -4)

    # 11. PDF banta hai aur %PDF se shuru hota hai
    pdf_path = bills_pdf.generate_for_bill(conn, bill, base_dir=tempfile.mkdtemp())
    with open(pdf_path, "rb") as f:
        magic = f.read(4)
    check("PDF magic", magic, b"%PDF")
    check("PDF naam", os.path.basename(pdf_path).startswith("Bill_1_"), True)

    # 12. AI sahayak: snapshot + data se jawab
    snap = ai_assistant.build_snapshot(conn)
    check("AI ko dukaan naam pata", snap["shop_name"], "Sharma Auto Parts")
    ans = ai_assistant.answer_question("hamari dukaan ka naam kya hai?", snap)
    check("AI jawab me dukaan naam", "Sharma Auto Parts" in ans, True)
    ans = ai_assistant.answer_question("Ramesh par kitna udhaar hai?", snap)
    check("AI jawab me Ramesh bakaya", "1,504" in ans, True)
    ans = ai_assistant.answer_question("MH 12 AB 1234 gaadi me kya laga tha?", snap)
    check("AI jawab me gaadi record", "Brake Pad" in ans, True)
    assistant = ai_assistant.AiAssistant(conn)
    text, from_model = assistant.ask("aaj ki sale kitni hai?")
    check("AI model abhi bundled nahi (data jawab)", from_model, False)
    check("AI aaj ki sale jawab", "Rs." in text, True)

    # 13. Sync helpers: unsynced + apply_remote LWW
    unsynced_parts = db.get_unsynced(conn, "parts")
    check("unsynced parts", len(unsynced_parts), 1)
    db.mark_synced(conn, "parts", part["remote_id"])
    check("mark_synced ke baad", len(db.get_unsynced(conn, "parts")), 0)
    fresh = db.get_part(conn, part["remote_id"])
    remote_newer = dict(fresh)
    remote_newer["quantity"] = 99
    remote_newer["updated_at"] = fresh["updated_at"] + 1000
    remote_newer["deleted"] = 0
    remote_newer["synced"] = 1
    check("naya remote apply hua", db.apply_remote(conn, "parts", remote_newer), True)
    check("remote quantity lagi", db.get_part(conn, part["remote_id"])["quantity"], 99)
    remote_older = dict(remote_newer)
    remote_older["quantity"] = 5
    remote_older["updated_at"] = fresh["updated_at"] - 1000
    check("purana remote reject", db.apply_remote(conn, "parts", remote_older), False)

    # 14. Soft delete
    db.soft_delete(conn, "parts", part["remote_id"])
    check("soft delete ke baad list khali", len(db.list_parts(conn)), 0)

    # 15. Inventory 2.0 movements: har quantity change ka ledger record
    movements = db.movement_history(conn, part_remote_id=part["remote_id"], limit=100)
    types = [m["movement_type"] for m in movements]
    check("opening movement", "OPENING" in types, True)
    check("purchase movement", "PURCHASE" in types, True)
    check("sale movements (3 bill + edit)", types.count("SALE"), 4)
    check("bill edit reversal movement", types.count("REVERSAL"), 1)
    check("movement types canonical",
          set(types) <= set(db.MOVEMENT_TYPES), True)
    # Ledger chain: opening 0 +10 -2 -1 (edit: +1 -3) -9 = -4 (remote 99 se pehle)
    check("ledger sum = negative stock tak",
          sum(m["quantity_delta"] for m in movements), -4)

    print()
    if failures:
        print(f"RESULT: {len(failures)} FAIL — {failures}")
        raise SystemExit(1)
    print("RESULT: SAB PASS — desktop data layer (GST + edit + PDF + AI) sahi hai.")


if __name__ == "__main__":
    main()

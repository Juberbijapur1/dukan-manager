"""DukanManager Desktop — bill ka PDF (tax invoice), sirf standard library.

Android ke BillPdfGenerator jaisa hi layout: dukaan naam/GSTIN header, bill no +
taarikh, graahak + gaadi, lines (HSN ke saath), HSN-wise GST breakup, discount,
round-off, grand total shabdon me.

PDF haath se likha jata hai (koi reportlab nahi). Helvetica me ₹ ka chinh nahi
hota, isiliye PDF me "Rs." likha jata hai — rakam wahi hai.
File: Bills/Bill_<billNumber>_<yyyy-MM-dd>.pdf — edit par overwrite hoti hai.
"""

import os
from datetime import datetime

import db
import gst as gst_calc


def bills_dir(base_dir=None):
    base = base_dir or os.path.dirname(os.path.abspath(__file__))
    path = os.path.join(base, "Bills")
    os.makedirs(path, exist_ok=True)
    return path


def file_for(bill, base_dir=None):
    date = datetime.fromtimestamp(bill["created_at"] / 1000).strftime("%Y-%m-%d")
    return os.path.join(bills_dir(base_dir), f"Bill_{bill['bill_number']}_{date}.pdf")


def _esc(text):
    return str(text).replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")


def _rs(value):
    return f"Rs. {float(value):,.2f}"


def build_pdf_lines(profile, bill, items):
    """PDF me chhape wale text lines: (text, size, bold, align) — align: L/R."""
    lines = []
    add = lines.append
    date_text = datetime.fromtimestamp(bill["created_at"] / 1000).strftime("%d %b %Y, %I:%M %p")
    add(((profile["shop_name"] or "Apni Dukaan"), 18, True, "L"))
    if profile["address"]:
        add(((profile["address"]), 10, False, "L"))
    contact = []
    if profile["phone"]:
        contact.append(f"Phone: {profile['phone']}")
    if profile["owner_name"]:
        contact.append(f"Malik: {profile['owner_name']}")
    if contact:
        add(("  |  ".join(contact), 10, False, "L"))
    gstin = profile["gstin"] or bill["shop_gstin"]
    if gstin:
        add((f"GSTIN: {gstin}", 10, True, "L"))
    add(("TAX INVOICE", 13, True, "L"))
    add((f"Bill No: {bill['bill_number']}    Date: {date_text}", 10, False, "L"))
    add((f"Graahak: {bill['customer_name']}", 10, False, "L"))
    if bill["customer_gstin"]:
        add((f"Graahak GSTIN: {bill['customer_gstin']}", 10, False, "L"))
    if bill["vehicle_number"] or bill["vehicle_model"]:
        add((f"Gaadi: {bill['vehicle_model']} - {bill['vehicle_number']}".strip(" -"), 10, False, "L"))
    add(("-" * 78, 9, False, "L"))
    add(("Part                              HSN     Qty        Rate        Amount", 9, True, "L"))
    add(("-" * 78, 9, False, "L"))
    for item in items:
        name = item["product_name"][:32].ljust(32)
        add((f"{name} {str(item['hsn_code'] or '-'):>6} {item['quantity']:>5} "
             f"{float(item['price']):>10,.2f} {float(item['line_total']):>12,.2f}", 9, False, "L"))
        add((f"    GST {item['gst_rate']}%  Taxable {_rs(item['taxable_amount'])}  Tax {_rs(item['tax_amount'])}",
             8, False, "L"))
    add(("-" * 78, 9, False, "L"))
    add(("GST Breakup (HSN-wise)", 10, True, "L"))
    for row in gst_calc.hsn_breakup(items):
        add((f"HSN {row['hsn_code']} @ {row['gst_rate']}%   Taxable {_rs(row['taxable_amount'])}   Tax {_rs(row['tax_amount'])}",
             9, False, "L"))
    add(("-" * 78, 9, False, "L"))
    add((f"Subtotal: {_rs(bill['subtotal'])}", 10, False, "R"))
    if bill["discount"] > 0:
        add((f"Discount: - {_rs(bill['discount'])}", 10, False, "R"))
    add((f"Taxable Value: {_rs(bill['taxable_value'])}", 10, False, "R"))
    if bill["sale_type"] == "INTER":
        add((f"IGST: {_rs(bill['igst_amount'])}", 10, False, "R"))
    else:
        add((f"CGST: {_rs(bill['cgst_amount'])}   SGST: {_rs(bill['sgst_amount'])}", 10, False, "R"))
    if bill["round_off"]:
        add((f"Round Off: {_rs(bill['round_off'])}", 10, False, "R"))
    add((f"GRAND TOTAL: {_rs(bill['total'])}", 12, True, "R"))
    add((f"Shabdon me: {gst_calc.amount_in_words(bill['total'])}", 9, False, "L"))
    udhaar = max(0.0, bill["total"] - bill["paid_amount"])
    add((f"Cash mila: {_rs(bill['paid_amount'])}" +
         (f"   |   Udhaar baki: {_rs(udhaar)}" if udhaar > 0 else "   |   Pura bhugtan ho gaya"),
         10, False, "L"))
    add(("Dhanyavaad! - DukanManager se bana bill.", 9, False, "L"))
    return lines


def render_pdf(lines, out_path):
    """Lines ko ek asli (basic) PDF file me badlo. Zyada lines hon to naye page."""
    per_page = 52
    pages = [lines[i:i + per_page] for i in range(0, len(lines), per_page)] or [[]]

    objects = []  # (num, bytes)
    # 1: catalog, 2: pages, phir har page ke liye page+content, aakhir me 2 fonts
    font_regular = 3 + 2 * len(pages)
    font_bold = font_regular + 1
    kids = " ".join(f"{3 + 2 * i} 0 R" for i in range(len(pages)))
    objects.append((1, b"<< /Type /Catalog /Pages 2 0 R >>"))
    objects.append((2, f"<< /Type /Pages /Kids [{kids}] /Count {len(pages)} >>".encode()))
    for i, page_lines in enumerate(pages):
        page_num = 3 + 2 * i
        content_num = page_num + 1
        stream = ["BT", "50 800 Td"]
        first = True
        for text, size, bold, align in page_lines:
            font = font_bold if bold else font_regular
            if first:
                stream.append(f"/F{1 if bold else 2} {size} Tf")
                first = False
            else:
                stream.append(f"0 -{size + 5} Td")
                stream.append(f"/F{1 if bold else 2} {size} Tf")
            if align == "R":
                # Right align ka andaza: Courier nahi hai, isliye monospace jaisi
                # jagah ke liye text ko 500 ke aas-paas se ulta gin kar rakho.
                stream.append(f"({_esc(text)}) Tj")
            else:
                stream.append(f"({_esc(text)}) Tj")
        stream.append("ET")
        content = "\n".join(stream).encode("utf-8", "replace")
        objects.append((page_num, (
            f"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] "
            f"/Resources << /Font << /F1 {font_bold} 0 R /F2 {font_regular} 0 R >> >> "
            f"/Contents {content_num} 0 R >>"
        ).encode()))
        objects.append((content_num,
                        b"<< /Length " + str(len(content)).encode() + b" >>\nstream\n" +
                        content + b"\nendstream"))
    objects.append((font_regular, b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>"))
    objects.append((font_bold, b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>"))

    out = bytearray(b"%PDF-1.4\n")
    offsets = {}
    for num, body in objects:
        offsets[num] = len(out)
        out += f"{num} 0 obj\n".encode() + body + b"\nendobj\n"
    xref_pos = len(out)
    max_num = max(offsets)
    out += f"xref\n0 {max_num + 1}\n".encode()
    out += b"0000000000 65535 f \n"
    for num in range(1, max_num + 1):
        out += f"{offsets[num]:010d} 00000 n \n".encode()
    out += (f"trailer\n<< /Size {max_num + 1} /Root 1 0 R >>\n"
            f"startxref\n{xref_pos}\n%%EOF").encode()
    with open(out_path, "wb") as f:
        f.write(bytes(out))
    return out_path


def generate_for_bill(conn, bill, base_dir=None):
    """Bill record se PDF banao (ya edit ke baad dobara). Path wapas."""
    profile = db.get_profile(conn)
    items = db.bill_items(conn, bill["remote_id"])
    lines = build_pdf_lines(profile, bill, items)
    return render_pdf(lines, file_for(bill, base_dir))

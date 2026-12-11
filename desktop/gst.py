"""DukanManager Desktop — GST hisaab module.

Android ke GstCalculator.kt ka line-to-line mirror hai (DATA_MODEL.md ka
"GST hisaab ka kram"). Pure functions — koi DB/GUI dependency nahi.

Kram: line total -> (GST-inclusive ho to base nikalo) -> discount (tax se pehle)
-> taxable value -> GST (INTRA: CGST+SGST aadha-aadha, INTER: IGST) -> round-off.
"""

import math


def round2(value):
    """2 decimal tak round, aadha hamesha upar (Kotlin roundToLong jaisa)."""
    return math.copysign(math.floor(abs(value) * 100 + 0.5), value) / 100.0


def calculate_bill(lines, discount_type="FLAT", discount_value=0.0,
                   sale_type="INTRA", price_includes_gst=False):
    """lines: dicts {name, hsn_code, gst_rate, unit_price, unit_cost, quantity}.
    Natija: dict jisme per-line taxable/tax aur bill ke saare GST kul hain."""
    if not lines:
        raise ValueError("Bill ke liye kam se kam ek line chahiye")

    subtotal = round2(sum(l["unit_price"] * l["quantity"] for l in lines))

    bases = []
    for l in lines:
        gross = l["unit_price"] * l["quantity"]
        if price_includes_gst:
            bases.append(gross / (1.0 + l["gst_rate"] / 100.0))
        else:
            bases.append(gross)
    base_total = sum(bases)

    if discount_type == "PERCENT":
        discount_amount = round2(base_total * min(max(discount_value, 0.0), 100.0) / 100.0)
    else:
        discount_amount = round2(min(max(discount_value, 0.0), base_total))
    keep_ratio = (base_total - discount_amount) / base_total if base_total > 0 else 1.0

    line_results = []
    for l, base in zip(lines, bases):
        taxable = round2(base * keep_ratio)
        line_results.append({
            "input": l,
            "line_total": round2(l["unit_price"] * l["quantity"]),
            "taxable_amount": taxable,
            "tax_amount": round2(taxable * l["gst_rate"] / 100.0),
        })
    taxable_value = round2(sum(r["taxable_amount"] for r in line_results))
    gst_total = round2(sum(r["tax_amount"] for r in line_results))

    if sale_type == "INTER":
        cgst = sgst = 0.0
        igst = gst_total
    else:
        cgst = round2(gst_total / 2.0)
        sgst = round2(gst_total - cgst)
        igst = 0.0

    before_round = taxable_value + gst_total
    grand_total = float(math.floor(before_round + 0.5))  # najdeeki rupee
    round_off = round2(grand_total - before_round)

    cost_total = round2(sum(l["unit_cost"] * l["quantity"] for l in lines))
    profit = round2(taxable_value - cost_total)

    return {
        "lines": line_results,
        "subtotal": subtotal,
        "discount_amount": discount_amount,
        "taxable_value": taxable_value,
        "cgst_amount": cgst,
        "sgst_amount": sgst,
        "igst_amount": igst,
        "gst_total": gst_total,
        "round_off": round_off,
        "grand_total": grand_total,
        "cost_total": cost_total,
        "profit": profit,
    }


def purchase_gst(quantity, purchase_price, gst_rate):
    """Kharid par input GST: qty x per-piece base keemat x rate%."""
    return round2(quantity * purchase_price * gst_rate / 100.0)


def hsn_breakup(items):
    """Bill items (dicts) ko (hsn_code, gst_rate) se group karke tax breakup."""
    groups = {}
    for item in items:
        key = (item.get("hsn_code") or "—", float(item.get("gst_rate") or 0))
        g = groups.setdefault(key, {"hsn_code": key[0], "gst_rate": key[1],
                                    "taxable_amount": 0.0, "tax_amount": 0.0})
        g["taxable_amount"] += float(item.get("taxable_amount") or 0)
        g["tax_amount"] += float(item.get("tax_amount") or 0)
    return sorted(
        ({**g, "taxable_amount": round2(g["taxable_amount"]),
          "tax_amount": round2(g["tax_amount"])} for g in groups.values()),
        key=lambda r: r["hsn_code"],
    )


# ---------------- Rakam shabdon me (Indian system) ----------------

_ONES = ["", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine",
         "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen",
         "Seventeen", "Eighteen", "Nineteen"]
_TENS = ["", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety"]


def _two(n):
    if n < 20:
        return _ONES[n]
    return " ".join(x for x in (_TENS[n // 10], _ONES[n % 10]) if x)


def _three(n):
    if n < 100:
        return _two(n)
    return " ".join(x for x in (_ONES[n // 100] + " Hundred", _two(n % 100)) if x)


def amount_in_words(amount):
    """amount_in_words(2800) -> 'Rupees Two Thousand Eight Hundred Only'"""
    rupees = int(amount)
    paise = int(round((amount - rupees) * 100))
    if rupees == 0 and paise == 0:
        return "Rupees Zero Only"
    parts = []
    crore, rupees = divmod(rupees, 10_000_000)
    lakh, rupees = divmod(rupees, 100_000)
    thousand, rest = divmod(rupees, 1_000)
    if crore:
        parts.append(_three(crore) + " Crore")
    if lakh:
        parts.append(_two(lakh) + " Lakh")
    if thousand:
        parts.append(_two(thousand) + " Thousand")
    if rest:
        parts.append(_three(rest))
    result = "Rupees " + " ".join(parts)
    if paise:
        result += " and Paise " + _two(paise)
    return result + " Only"

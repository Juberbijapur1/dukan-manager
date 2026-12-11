"""DukanManager Desktop — Tkinter GUI (Windows), UI_SPEC section 5 ke hisaab se.

Layout: left sidebar (240px, #0E1A30) — upar green "Naya Bill (F2)" button,
phir Home / Stock / Graahak / Report, neeche AI Sahayak + Settings.
New Bill teen column me hai: left search+results, centre cart, right (340px)
sticky summary jisme grand total sabse bada, GST breakup, payment aur save.

Shortcuts: F2 naya bill, F3 stock search, F4 graahak, F9 bill save, F10 PDF print.
Saara kaam db.py / gst.py se hota hai; sync sync.py se; PDF bills_pdf.py se.

Chalao:  python dukan_manager.py
"""

import csv
import re
import os
import tkinter as tk
from datetime import datetime
from tkinter import filedialog, messagebox, ttk

import ai_assistant
import bills_pdf
import db
import gst as gst_calc
import sync as sync_mod
from config import DB_FILENAME, FIREBASE_CONFIGURED

# UI_SPEC palette
NAVY = "#0B1426"
SIDEBAR = "#0E1A30"
PANEL = "#14213D"
RAISED = "#1C2E50"
GREEN = "#39FF88"
INK = "#06100A"
IVORY = "#F5F8FF"
MIST = "#B8C7E0"
AMBER = "#FFB020"
RED = "#FF4D5E"
CYAN = "#4DD8FF"


def money(value):
    """₹ format — Indian digit grouping ke saath."""
    value = float(value or 0)
    sign = "-" if value < 0 else ""
    value = abs(value)
    rupees = int(value)
    paise = round((value - rupees) * 100)
    s = str(rupees)
    if len(s) > 3:
        head, tail = s[:-3], s[-3:]
        groups = []
        while len(head) > 2:
            groups.insert(0, head[-2:])
            head = head[:-2]
        if head:
            groups.insert(0, head)
        s = ",".join(groups + [tail])
    if paise:
        return f"{sign}₹{s}.{paise:02d}"
    return f"{sign}₹{s}"


def parse_float(text, default=0.0):
    try:
        return float(str(text).strip() or default)
    except ValueError:
        return default


def parse_int(text, default=0):
    try:
        return int(float(str(text).strip() or default))
    except ValueError:
        return default


class DukanApp(tk.Tk):
    def __init__(self):
        super().__init__()
        self.title("DukanManager — Spare Parts Dukaan")
        self.geometry("1180x720")
        self.minsize(900, 600)
        self.configure(bg=NAVY)

        db_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), DB_FILENAME)
        self.conn = db.connect(db_path)
        self.assistant = ai_assistant.AiAssistant(self.conn)

        self.cart = {}  # part remote_id -> quantity
        self.report_day = db.now_ms()
        self.selected_customer = None
        self.last_bill = None
        self.current_frame = "dashboard"

        self._build_sidebar()
        self.content = tk.Frame(self, bg=NAVY)
        self.content.pack(side="left", fill="both", expand=True)

        self.frames = {}
        for name, builder in [
            ("dashboard", self._build_dashboard),
            ("parts", self._build_parts),
            ("stockin", self._build_stockin),
            ("bill", self._build_bill),
            ("customers", self._build_customers),
            ("vehicles", self._build_vehicles),
            ("report", self._build_report),
            ("ai", self._build_ai),
            ("settings", self._build_settings),
        ]:
            frame = tk.Frame(self.content, bg=NAVY)
            self.frames[name] = frame
            builder(frame)

        self._bind_keys()
        self.show_frame("dashboard")
        self.refresh_all()

    # ---------------- sidebar (UI_SPEC 5) ----------------

    def _build_sidebar(self):
        bar = tk.Frame(self, bg=SIDEBAR, width=240)
        bar.pack(side="left", fill="y")
        bar.pack_propagate(False)
        profile = db.get_profile(self.conn)
        tk.Label(bar, text=profile["shop_name"], bg=SIDEBAR, fg=IVORY,
                 font=("Segoe UI", 14, "bold"), wraplength=210).pack(anchor="w", padx=14, pady=(14, 0))
        tk.Label(bar, text="DukanManager", bg=SIDEBAR, fg=MIST,
                 font=("Segoe UI", 9)).pack(anchor="w", padx=14, pady=(0, 10))

        bill_btn = tk.Button(
            bar, text="＋  Naya Bill  (F2)", bg=GREEN, fg=INK,
            font=("Segoe UI", 12, "bold"), relief="flat", height=2,
            command=lambda: self.show_frame("bill"),
        )
        bill_btn.pack(fill="x", padx=12, pady=6)

        self.nav_buttons = {}
        for name, label in [
            ("dashboard", "🏠  Home"),
            ("parts", "📦  Stock  (F3)"),
            ("customers", "👥  Graahak  (F4)"),
            ("report", "📊  Report"),
        ]:
            btn = tk.Button(
                bar, text=label, bg=SIDEBAR, fg=IVORY, anchor="w",
                font=("Segoe UI", 11), relief="flat", height=2,
                command=lambda n=name: self.show_frame(n),
            )
            btn.pack(fill="x", padx=12, pady=2)
            self.nav_buttons[name] = btn

        tk.Frame(bar, bg=SIDEBAR).pack(fill="both", expand=True)  # spacer
        for name, label in [("ai", "🤖  Shop Sahayak (AI)"), ("settings", "⚙  Settings")]:
            btn = tk.Button(
                bar, text=label, bg=SIDEBAR, fg=CYAN if name == "ai" else IVORY,
                anchor="w", font=("Segoe UI", 11), relief="flat", height=2,
                command=lambda n=name: self.show_frame(n),
            )
            btn.pack(fill="x", padx=12, pady=2)
            self.nav_buttons[name] = btn
        self.sidebar_status = tk.StringVar(value=self._initial_status())
        tk.Label(bar, textvariable=self.sidebar_status, bg=SIDEBAR, fg=MIST,
                 font=("Segoe UI", 9), wraplength=210, justify="left").pack(
                     anchor="w", padx=14, pady=10)

    def _initial_status(self):
        uid = sync_mod.current_uid(self.conn)
        if uid:
            return f"Login: {db.get_meta(self.conn, 'email', '')}"
        if not FIREBASE_CONFIGURED:
            return "Local mode — Firebase configure nahi hai"
        return "Login nahi hai"

    def show_frame(self, name):
        for fname, frame in self.frames.items():
            frame.pack_forget()
        self.frames[name].pack(fill="both", expand=True)
        self.current_frame = name
        for fname, btn in self.nav_buttons.items():
            btn.configure(bg=GREEN if fname == name else SIDEBAR,
                          fg=INK if fname == name else (CYAN if fname == "ai" else IVORY))
        if name == "bill":
            self.bill_search_entry.focus_set()
        if name == "parts":
            self.part_search_entry.focus_set()

    def _bind_keys(self):
        self.bind_all("<F2>", lambda e: self.show_frame("bill"))
        self.bind_all("<F3>", lambda e: (self.show_frame("parts"), self.part_search_entry.focus_set()))
        self.bind_all("<F4>", lambda e: self.show_frame("customers"))
        self.bind_all("<F9>", lambda e: self.do_make_bill() if self.current_frame == "bill" else None)
        self.bind_all("<F10>", lambda e: self.do_print_last_bill())

    # ---------------- Dashboard ----------------

    def _build_dashboard(self, f):
        self.dash_labels = {}
        tk.Label(f, text="Aaj Ki Sale", bg=NAVY, fg=MIST,
                 font=("Segoe UI", 11, "bold")).pack(anchor="w", padx=14, pady=(14, 0))
        self.dash_hero = tk.StringVar(value="₹0")
        tk.Label(f, textvariable=self.dash_hero, bg=NAVY, fg=IVORY,
                 font=("Segoe UI", 30, "bold")).pack(anchor="w", padx=14)
        self.dash_sub = tk.StringVar(value="")
        tk.Label(f, textvariable=self.dash_sub, bg=NAVY, fg=MIST,
                 font=("Segoe UI", 11)).pack(anchor="w", padx=14, pady=(0, 8))

        grid = tk.Frame(f, bg=NAVY)
        grid.pack(fill="x", padx=8)
        keys = [
            ("cash_received", "Cash aaya"), ("udhaar_given", "Udhaar gaya"),
            ("payments_received", "Vasuli (purana udhaar)"), ("profit", "Aaj ka munafa"),
            ("gst_collected", "GST jama (aaj)"), ("outstanding", "Kul bakaya (sab graahak)"),
        ]
        for i, (key, label) in enumerate(keys):
            box = tk.Frame(grid, bg=PANEL, padx=12, pady=10)
            box.grid(row=i // 3, column=i % 3, padx=6, pady=6, sticky="nsew")
            tk.Label(box, text=label, bg=PANEL, fg=MIST).pack(anchor="w")
            var = tk.StringVar(value="—")
            tk.Label(box, textvariable=var, bg=PANEL, fg=IVORY,
                     font=("Segoe UI", 15, "bold")).pack(anchor="w")
            self.dash_labels[key] = var
        for c in range(3):
            grid.grid_columnconfigure(c, weight=1)

        tk.Label(f, text="Kam stock chetaavni", bg=NAVY, fg=AMBER,
                 font=("Segoe UI", 12, "bold")).pack(anchor="w", padx=14, pady=(12, 2))
        self.low_list = tk.Listbox(f, height=7, bg=RAISED, fg=IVORY,
                                   selectbackground=GREEN, selectforeground=INK)
        self.low_list.pack(fill="x", padx=14)
        row = tk.Frame(f, bg=NAVY)
        row.pack(fill="x", padx=14, pady=10)
        tk.Button(row, text="Refresh", command=self.refresh_all).pack(side="left", padx=4)
        tk.Button(row, text="Sample data daalo (pehli baar)", command=self.do_seed).pack(side="left", padx=4)
        tk.Button(row, text="Haal ke bill dekho (Report)", command=lambda: self.show_frame("report")).pack(side="left", padx=4)

    def do_seed(self):
        db.seed_samples(self.conn)
        self.refresh_all()

    def refresh_dashboard(self):
        report = db.daily_report(self.conn, db.now_ms())
        self.dash_hero.set(money(report["total_sales"]))
        self.dash_sub.set(
            f"Bills: {report['bill_count']} · Cash {money(report['cash_received'])} · "
            f"Udhaar {money(report['udhaar_given'])}")
        self.dash_labels["cash_received"].set(money(report["cash_received"]))
        self.dash_labels["udhaar_given"].set(money(report["udhaar_given"]))
        self.dash_labels["payments_received"].set(money(report["payments_received"]))
        self.dash_labels["profit"].set(money(report["profit"]))
        self.dash_labels["gst_collected"].set(money(report["gst_collected"]))
        self.dash_labels["outstanding"].set(money(db.total_outstanding(self.conn)))
        self.low_list.delete(0, "end")
        for p in db.low_stock(self.conn):
            vehicle = " ".join(x for x in [p["vehicle_company"], p["vehicle_model"]] if x)
            self.low_list.insert(
                "end",
                f"{p['name']} — sirf {p['quantity']} bacha"
                + (f" • {vehicle}" if vehicle else "")
                + (f" • {p['rack_location']}" if p["rack_location"] else ""),
            )

    # ---------------- Parts / Inventory 2.0 ----------------

    def _build_parts(self, f):
        self.part_sort_key = "name"
        self.part_sort_reverse = False
        self.part_recent_searches = []

        header = tk.Frame(f, bg=NAVY)
        header.pack(fill="x", padx=12, pady=(10, 4))
        tk.Label(header, text="Inventory", bg=NAVY, fg=IVORY,
                 font=("Segoe UI", 17, "bold")).pack(side="left")
        self.inventory_updated_label = tk.Label(header, text="", bg=NAVY, fg=MIST)
        self.inventory_updated_label.pack(side="left", padx=12)
        tk.Button(header, text="＋ Naya Part", bg=GREEN, fg=INK,
                  font=("Segoe UI", 10, "bold"), relief="flat",
                  command=self._clear_part_form).pack(side="right", padx=3)
        tk.Button(header, text="Stock-in", command=lambda: self.show_frame("stockin")).pack(side="right", padx=3)
        tk.Button(header, text="Export CSV", command=self.do_export_inventory).pack(side="right", padx=3)

        cards = tk.Frame(f, bg=NAVY)
        cards.pack(fill="x", padx=8, pady=4)
        self.inventory_card_vars = {}
        for i, (key, label, status) in enumerate([
            ("total", "Total Parts", "Sab"),
            ("low", "Low Stock", "Kam Stock"),
            ("out", "Out of Stock", "Out of Stock"),
            ("value", "Inventory Value", "Sab"),
        ]):
            box = tk.Frame(cards, bg=PANEL, padx=12, pady=8,
                           highlightbackground="#2A3F66", highlightthickness=1)
            box.grid(row=0, column=i, padx=5, pady=3, sticky="nsew")
            tk.Label(box, text=label, bg=PANEL, fg=MIST,
                     font=("Segoe UI", 9, "bold")).pack(anchor="w")
            var = tk.StringVar(value="—")
            self.inventory_card_vars[key] = var
            tk.Label(box, textvariable=var, bg=PANEL, fg=IVORY,
                     font=("Segoe UI", 16, "bold")).pack(anchor="w")
            box.bind("<Button-1>", lambda _e, s=status: self._set_inventory_status(s))
            for child in box.winfo_children():
                child.bind("<Button-1>", lambda _e, s=status: self._set_inventory_status(s))
            cards.grid_columnconfigure(i, weight=1)

        self.inventory_health_label = tk.Label(
            f, text="", bg=NAVY, fg=CYAN, font=("Segoe UI", 10), anchor="w")
        self.inventory_health_label.pack(fill="x", padx=14, pady=(2, 6))

        filters = tk.Frame(f, bg=NAVY)
        filters.pack(fill="x", padx=10, pady=4)
        tk.Label(filters, text="Khojo:", bg=NAVY, fg=IVORY,
                 font=("Segoe UI", 10, "bold")).grid(row=0, column=0, sticky="e")
        self.part_search = tk.StringVar()
        self.part_search.trace_add("write", lambda *_: self.refresh_parts())
        self.part_search_entry = ttk.Combobox(
            filters, textvariable=self.part_search, width=34, values=[])
        self.part_search_entry.grid(row=0, column=1, padx=4, sticky="ew")
        self.part_search_entry.bind("<Return>", lambda _e: self._remember_part_search())
        self.part_search_entry.bind("<<ComboboxSelected>>", lambda _e: self.refresh_parts())

        self.inventory_status = tk.StringVar(value="Sab")
        self.inventory_brand = tk.StringVar(value="Sab Brand")
        self.inventory_category = tk.StringVar(value="Sab Category")
        self.inventory_vehicle = tk.StringVar(value="Sab Gaadi")
        self.inventory_rack = tk.StringVar(value="Sab Rack")
        self.inventory_recent = tk.BooleanVar(value=False)
        self.inventory_sort = tk.StringVar(value="Naam")
        filter_specs = [
            ("Status", self.inventory_status,
             ["Sab", "In Stock", "Kam Stock", "Out of Stock"]),
            ("Brand", self.inventory_brand, ["Sab Brand"]),
            ("Category", self.inventory_category, ["Sab Category"]),
            ("Gaadi", self.inventory_vehicle, ["Sab Gaadi"]),
            ("Rack", self.inventory_rack, ["Sab Rack"]),
            ("Sort", self.inventory_sort,
             ["Naam", "Part No.", "Quantity", "Kharid Keemat", "Bechne Ki Keemat",
              "Munafa %", "Haal Me Update"]),
        ]
        self.inventory_filter_boxes = {}
        for i, (label, var, values) in enumerate(filter_specs):
            row = 0 if i < 3 else 1
            col = 2 + (i % 3) * 2
            tk.Label(filters, text=label + ":", bg=NAVY, fg=MIST).grid(
                row=row, column=col, sticky="e", padx=(8, 2), pady=2)
            box = ttk.Combobox(filters, textvariable=var, values=values,
                               state="readonly", width=15)
            box.grid(row=row, column=col + 1, sticky="ew", pady=2)
            box.bind("<<ComboboxSelected>>", lambda _e: self.refresh_parts())
            self.inventory_filter_boxes[label] = box
        tk.Checkbutton(
            filters, text="Haal me jode gaye", variable=self.inventory_recent,
            bg=NAVY, fg=IVORY, selectcolor=RAISED, activebackground=NAVY,
            activeforeground=IVORY, command=self.refresh_parts,
        ).grid(row=1, column=0, columnspan=2, sticky="w")
        tk.Button(filters, text="Filters Saaf Karo",
                  command=self._clear_inventory_filters).grid(row=0, column=8, padx=6)
        filters.grid_columnconfigure(1, weight=1)

        table_wrap = tk.Frame(f, bg=NAVY)
        table_wrap.pack(fill="both", expand=True, padx=10, pady=(4, 6))
        cols = ("name", "brand", "number", "vehicle", "rack", "purchase",
                "selling", "stock", "status")
        self.parts_tree = ttk.Treeview(
            table_wrap, columns=cols, show="headings", height=10)
        for col, label, width in [
            ("name", "Part", 210), ("brand", "Brand", 105),
            ("number", "Part No.", 105), ("vehicle", "Gaadi", 155),
            ("rack", "Rack", 70), ("purchase", "Kharid", 90),
            ("selling", "Bechna", 90), ("stock", "Stock", 75),
            ("status", "Status", 120),
        ]:
            self.parts_tree.heading(
                col, text=label,
                command=lambda c=col: self._sort_inventory_by_column(c))
            self.parts_tree.column(col, width=width, minwidth=55, stretch=True)
        yscroll = ttk.Scrollbar(table_wrap, orient="vertical",
                                command=self.parts_tree.yview)
        xscroll = ttk.Scrollbar(table_wrap, orient="horizontal",
                                command=self.parts_tree.xview)
        self.parts_tree.configure(yscrollcommand=yscroll.set,
                                  xscrollcommand=xscroll.set)
        self.parts_tree.grid(row=0, column=0, sticky="nsew")
        yscroll.grid(row=0, column=1, sticky="ns")
        xscroll.grid(row=1, column=0, sticky="ew")
        table_wrap.grid_rowconfigure(0, weight=1)
        table_wrap.grid_columnconfigure(0, weight=1)
        self.parts_tree.tag_configure("healthy", foreground=IVORY)
        self.parts_tree.tag_configure("low", foreground=AMBER)
        self.parts_tree.tag_configure("out", foreground=RED)
        self.parts_tree.bind("<<TreeviewSelect>>", self._part_selected)
        self.parts_tree.bind("<Double-1>", lambda _e: self._show_part_detail_dialog())

        bottom = tk.Frame(f, bg=NAVY)
        bottom.pack(fill="x", padx=10, pady=(0, 8))
        form_box = tk.LabelFrame(bottom, text="Part jodo / badlo", bg=NAVY, fg=IVORY)
        form_box.pack(side="left", fill="both", expand=True, padx=(0, 6))
        form = tk.Frame(form_box, bg=NAVY)
        form.pack(fill="x", padx=6, pady=5)
        self.part_vars = {}
        fields = [
            ("name", "Naam *", 20), ("part_number", "Part No.", 13),
            ("brand", "Brand", 13), ("category", "Category", 13),
            ("barcode", "Barcode", 14), ("vehicle_company", "Company", 13),
            ("vehicle_model", "Model", 13), ("vehicle_variant", "Variant", 11),
            ("vehicle_year_range", "Saal", 11), ("rack_location", "Rack", 8),
            ("hsn_code", "HSN", 9), ("gst_rate", "GST%", 7),
            ("cost_price", "Kharid ₹", 10), ("price", "Becho ₹", 10),
            ("quantity", "Qty", 7), ("unit", "Unit", 8),
            ("low_stock_at", "Low@", 7),
            ("desired_stock_level", "Chahiye Stock", 9),
            ("supplier", "Supplier", 16), ("description", "Vivaran", 22),
            ("notes", "Notes", 22),
        ]
        for i, (key, label, width) in enumerate(fields):
            row, col = divmod(i, 4)
            tk.Label(form, text=label, bg=NAVY, fg=MIST).grid(
                row=row, column=col * 2, sticky="e", padx=(5, 2), pady=2)
            var = tk.StringVar()
            entry = tk.Entry(form, textvariable=var, width=width)
            entry.grid(row=row, column=col * 2 + 1, sticky="ew", pady=2)
            self.part_vars[key] = var
            if key in ("price", "cost_price"):
                var.trace_add("write", lambda *_: self._update_part_margin_label())
        self.part_margin_label = tk.Label(
            form_box, text="Munafa: —", bg=NAVY, fg=GREEN,
            font=("Segoe UI", 10, "bold"))
        self.part_margin_label.pack(anchor="w", padx=10, pady=(0, 4))

        detail_box = tk.LabelFrame(bottom, text="Part detail / history", bg=NAVY, fg=IVORY)
        detail_box.pack(side="right", fill="both", expand=True, padx=(6, 0))
        self.part_detail_text = tk.Text(
            detail_box, height=10, width=46, bg=RAISED, fg=IVORY,
            wrap="word", font=("Segoe UI", 9))
        self.part_detail_text.pack(fill="both", expand=True, padx=6, pady=6)
        self.part_detail_text.insert("end", "Part chuno — detail aur stock history yahan dikhegi.")
        self.part_detail_text.configure(state="disabled")

        btns = tk.Frame(f, bg=NAVY)
        btns.pack(fill="x", padx=10, pady=(0, 8))
        tk.Button(btns, text="Save Part", bg=GREEN, fg=INK,
                  font=("Segoe UI", 10, "bold"), relief="flat",
                  command=self.do_save_part).pack(side="left", padx=2)
        tk.Button(btns, text="Naya (form saaf)", command=self._clear_part_form).pack(side="left", padx=2)
        tk.Button(btns, text="Duplicate", command=self.do_duplicate_part).pack(side="left", padx=2)
        tk.Button(btns, text="Stock Adjust", command=self.do_adjust_stock_dialog).pack(side="left", padx=2)
        tk.Button(btns, text="Customer Return", command=lambda: self.do_adjust_stock_dialog("CUSTOMER_RETURN")).pack(side="left", padx=2)
        tk.Button(btns, text="Damage", command=lambda: self.do_adjust_stock_dialog("DAMAGED")).pack(side="left", padx=2)
        tk.Button(btns, text="Detail Bada Karo", command=self._show_part_detail_dialog).pack(side="left", padx=2)
        tk.Button(btns, text="Part Hatao", command=self.do_delete_part).pack(side="left", padx=2)
        self.part_selected_rid = None
        self._filtered_parts = []

    def _set_inventory_status(self, status):
        self.inventory_status.set(status)
        self.refresh_parts()

    def _clear_inventory_filters(self):
        self.part_search.set("")
        self.inventory_status.set("Sab")
        self.inventory_brand.set("Sab Brand")
        self.inventory_category.set("Sab Category")
        self.inventory_vehicle.set("Sab Gaadi")
        self.inventory_rack.set("Sab Rack")
        self.inventory_recent.set(False)
        self.inventory_sort.set("Naam")
        self.refresh_parts()

    def _remember_part_search(self):
        query = self.part_search.get().strip()
        if query and query not in self.part_recent_searches:
            self.part_recent_searches.insert(0, query)
            self.part_recent_searches = self.part_recent_searches[:10]
            self.part_search_entry.configure(values=self.part_recent_searches)

    def _sort_inventory_by_column(self, column):
        mapping = {
            "name": "Naam", "number": "Part No.", "stock": "Quantity",
            "purchase": "Kharid Keemat", "selling": "Bechne Ki Keemat",
        }
        label = mapping.get(column)
        if label:
            if self.inventory_sort.get() == label:
                self.part_sort_reverse = not self.part_sort_reverse
            else:
                self.inventory_sort.set(label)
                self.part_sort_reverse = False
            self.refresh_parts()

    @staticmethod
    def _part_value(part, key, default=""):
        try:
            value = part[key]
        except Exception:
            value = part.get(key, default) if isinstance(part, dict) else default
        return default if value is None else value

    def _filtered_inventory_parts(self, parts):
        query = self.part_search.get().strip().lower()
        status = self.inventory_status.get()
        brand = self.inventory_brand.get()
        category = self.inventory_category.get()
        vehicle = self.inventory_vehicle.get()
        rack = self.inventory_rack.get()
        recent_cutoff = db.now_ms() - 30 * 86_400_000
        result = []
        for p in parts:
            qty = int(self._part_value(p, "quantity", 0) or 0)
            low_at = int(self._part_value(p, "low_stock_at", 2) or 0)
            vehicle_label = " ".join(str(x) for x in [
                self._part_value(p, "vehicle_company"),
                self._part_value(p, "vehicle_model"),
                self._part_value(p, "vehicle_variant"),
                self._part_value(p, "vehicle_year_range"),
            ] if x)
            haystack = " ".join(str(self._part_value(p, key)) for key in [
                "name", "part_number", "brand", "category", "barcode",
                "vehicle_company", "vehicle_model", "vehicle_variant",
                "vehicle_year_range", "rack_location", "supplier",
            ]).lower()
            if query and query not in haystack:
                continue
            if status == "In Stock" and qty <= 0:
                continue
            if status == "Kam Stock" and not (0 < qty <= low_at):
                continue
            if status == "Out of Stock" and qty > 0:
                continue
            if brand != "Sab Brand" and self._part_value(p, "brand") != brand:
                continue
            if category != "Sab Category" and self._part_value(p, "category") != category:
                continue
            if vehicle != "Sab Gaadi" and vehicle not in vehicle_label:
                continue
            if rack != "Sab Rack" and self._part_value(p, "rack_location") != rack:
                continue
            created = int(self._part_value(p, "created_at", 0) or 0)
            updated = int(self._part_value(p, "updated_at", 0) or 0)
            if self.inventory_recent.get() and max(created, updated) < recent_cutoff:
                continue
            result.append(p)

        sort_label = self.inventory_sort.get()
        def margin(p):
            cost = float(self._part_value(p, "cost_price", 0) or 0)
            price = float(self._part_value(p, "price", 0) or 0)
            return ((price - cost) / cost * 100) if cost else 0
        keys = {
            "Naam": lambda p: str(self._part_value(p, "name")).lower(),
            "Part No.": lambda p: str(self._part_value(p, "part_number")).lower(),
            "Quantity": lambda p: int(self._part_value(p, "quantity", 0) or 0),
            "Kharid Keemat": lambda p: float(self._part_value(p, "cost_price", 0) or 0),
            "Bechne Ki Keemat": lambda p: float(self._part_value(p, "price", 0) or 0),
            "Munafa %": margin,
            "Haal Me Update": lambda p: int(self._part_value(p, "updated_at", 0) or 0),
        }
        reverse = self.part_sort_reverse or sort_label == "Haal Me Update"
        return sorted(result, key=keys.get(sort_label, keys["Naam"]), reverse=reverse)

    def _update_part_margin_label(self):
        if not hasattr(self, "part_margin_label"):
            return
        cost = parse_float(self.part_vars["cost_price"].get())
        price = parse_float(self.part_vars["price"].get())
        profit = price - cost
        margin = (profit / cost * 100) if cost else 0
        self.part_margin_label.configure(
            text=f"Munafa: {money(profit)} ({margin:.1f}%)",
            fg=GREEN if profit >= 0 else RED)

    def _clear_part_form(self):
        self.part_selected_rid = None
        for var in self.part_vars.values():
            var.set("")
        self.part_vars["gst_rate"].set("18")
        self.part_vars["quantity"].set("0")
        self.part_vars["unit"].set("pcs")
        self.part_vars["low_stock_at"].set("2")
        self.part_vars["desired_stock_level"].set("10")
        self._update_part_margin_label()
        self._set_part_detail_text("Naya part bharo. Quantity opening balance ke roop me history me jayegi.")

    def _set_part_detail_text(self, text):
        if not hasattr(self, "part_detail_text"):
            return
        self.part_detail_text.configure(state="normal")
        self.part_detail_text.delete("1.0", "end")
        self.part_detail_text.insert("end", text)
        self.part_detail_text.configure(state="disabled")

    def _part_detail_lines(self, part):
        qty = int(self._part_value(part, "quantity", 0) or 0)
        cost = float(self._part_value(part, "cost_price", 0) or 0)
        price = float(self._part_value(part, "price", 0) or 0)
        desired = int(self._part_value(part, "desired_stock_level", 0) or 0)
        low_at = int(self._part_value(part, "low_stock_at", 2) or 0)
        target = max(desired, low_at)
        reorder = max(0, target - qty)
        margin = ((price - cost) / cost * 100) if cost else 0
        vehicle = " ".join(str(x) for x in [
            self._part_value(part, "vehicle_company"),
            self._part_value(part, "vehicle_model"),
            self._part_value(part, "vehicle_variant"),
            self._part_value(part, "vehicle_year_range"),
        ] if x)
        lines = [
            f"{self._part_value(part, 'name')}  •  {self._part_value(part, 'part_number')}",
            f"Brand: {self._part_value(part, 'brand')}  Category: {self._part_value(part, 'category')}",
            f"Gaadi: {vehicle or '—'}  Rack: {self._part_value(part, 'rack_location') or '—'}",
            f"Barcode: {self._part_value(part, 'barcode') or '—'}  Supplier: {self._part_value(part, 'supplier') or '—'}",
            f"Stock: {qty} {self._part_value(part, 'unit', 'pcs')}  Low@: {low_at}  Chahiye: {target}",
            f"Kharid: {money(cost)}  Bechna: {money(price)}  Munafa: {money(price-cost)} ({margin:.1f}%)",
            f"Suggested reorder: {reorder} (sirf sujhaav hai, order nahi)",
        ]
        if qty < 0:
            lines.append("⚠ Stock negative hai — sale roki nahi gayi, history check karo.")
        description = self._part_value(part, "description")
        notes = self._part_value(part, "notes")
        if description:
            lines.append(f"Vivaran: {description}")
        if notes:
            lines.append(f"Notes: {notes}")
        rid = self._part_value(part, "remote_id")
        try:
            movements = db.movement_history(self.conn, part_remote_id=rid, limit=20)
        except Exception:
            movements = []
        lines.append("\nStock history:")
        if movements:
            for m in movements:
                when = int(self._part_value(m, "created_at", 0) or 0)
                date = datetime.fromtimestamp(when / 1000).strftime("%d %b %I:%M %p") if when else "—"
                lines.append(
                    f"• {date} {self._part_value(m, 'movement_type')} "
                    f"{int(self._part_value(m, 'quantity_delta', 0) or 0):+d} "
                    f"({self._part_value(m, 'previous_quantity')} → "
                    f"{self._part_value(m, 'new_quantity')}) "
                    f"{self._part_value(m, 'reason')}")
        else:
            lines.append("• Abhi koi movement history nahi hai.")
        sales = [m for m in movements
                 if self._part_value(m, "movement_type") == "SALE"][:8]
        if sales:
            lines.append("\nHaal ki bikri:")
            for m in sales:
                when = int(self._part_value(m, "created_at", 0) or 0)
                date = datetime.fromtimestamp(when / 1000).strftime("%d %b %I:%M %p") if when else "—"
                lines.append(
                    f"• {date} — {abs(int(self._part_value(m, 'quantity_delta', 0) or 0))} bika")
        try:
            purchases = [r for r in db.recent_purchases(self.conn, limit=100)
                         if self._part_value(r, "part_remote_id") == rid][:8]
        except Exception:
            purchases = []
        if purchases:
            lines.append("\nHaal ki kharid:")
            for r in purchases:
                when = int(self._part_value(r, "created_at", 0) or 0)
                date = datetime.fromtimestamp(when / 1000).strftime("%d %b %I:%M %p") if when else "—"
                lines.append(
                    f"• {date} — {self._part_value(r, 'supplier_name')} • "
                    f"{self._part_value(r, 'quantity')} × "
                    f"{money(float(self._part_value(r, 'purchase_price', 0) or 0))}")
        return "\n".join(lines)

    def _part_selected(self, _event=None):
        sel = self.parts_tree.selection()
        if not sel:
            return
        part = db.get_part(self.conn, sel[0])
        if not part:
            return
        self.part_selected_rid = sel[0]
        for key, var in self.part_vars.items():
            value = self._part_value(part, key, "")
            var.set("" if value is None else str(value))
        if not self.part_vars["unit"].get():
            self.part_vars["unit"].set("pcs")
        self._update_part_margin_label()
        self._set_part_detail_text(self._part_detail_lines(part))

    def _show_part_detail_dialog(self):
        if not self.part_selected_rid:
            messagebox.showwarning("Part chuno", "Pehle list se part chuno.")
            return
        part = db.get_part(self.conn, self.part_selected_rid)
        if not part:
            return
        win = tk.Toplevel(self)
        win.title(str(self._part_value(part, "name")))
        win.configure(bg=NAVY)
        win.geometry("720x560")
        text = tk.Text(win, bg=RAISED, fg=IVORY, wrap="word",
                       font=("Segoe UI", 11))
        text.pack(fill="both", expand=True, padx=12, pady=12)
        text.insert("end", self._part_detail_lines(part))
        text.configure(state="disabled")
        tk.Button(win, text="Band Karo", command=win.destroy).pack(pady=(0, 12))

    def do_save_part(self):
        v = self.part_vars
        if not v["name"].get().strip():
            messagebox.showwarning("Naam chahiye", "Part ka naam lazmi hai.")
            return
        try:
            quantity = int(v["quantity"].get().strip() or "0")
            low_stock = int(v["low_stock_at"].get().strip() or "2")
            desired = int(v["desired_stock_level"].get().strip() or "0")
        except ValueError:
            messagebox.showerror("Galat quantity", "Quantity poora number hona chahiye.")
            return
        part = {
            "remote_id": self.part_selected_rid,
            "name": v["name"].get().strip(),
            "part_number": v["part_number"].get().strip(),
            "brand": v["brand"].get().strip(),
            "category": v["category"].get().strip(),
            "barcode": v["barcode"].get().strip(),
            "vehicle_company": v["vehicle_company"].get().strip(),
            "vehicle_model": v["vehicle_model"].get().strip(),
            "vehicle_variant": v["vehicle_variant"].get().strip(),
            "vehicle_year_range": v["vehicle_year_range"].get().strip(),
            "rack_location": v["rack_location"].get().strip(),
            "hsn_code": v["hsn_code"].get().strip(),
            "gst_rate": parse_float(v["gst_rate"].get(), 18.0),
            "price": parse_float(v["price"].get()),
            "cost_price": parse_float(v["cost_price"].get()),
            "quantity": quantity,
            "unit": v["unit"].get().strip() or "pcs",
            "low_stock_at": low_stock,
            "desired_stock_level": desired,
            "supplier": v["supplier"].get().strip(),
            "description": v["description"].get().strip(),
            "notes": v["notes"].get().strip(),
        }
        try:
            saved = db.save_part(self.conn, part)
        except Exception as exc:
            messagebox.showerror("Part save nahi hua", str(exc))
            return
        self.part_selected_rid = saved["remote_id"]
        self._remember_part_search()
        self.refresh_all()
        if self.parts_tree.exists(self.part_selected_rid):
            self.parts_tree.selection_set(self.part_selected_rid)
            self._part_selected()

    def do_duplicate_part(self):
        if not self.part_selected_rid:
            messagebox.showwarning("Part chuno", "Duplicate ke liye pehle part chuno.")
            return
        part = db.get_part(self.conn, self.part_selected_rid)
        if not part:
            return
        self.part_selected_rid = None
        for key, var in self.part_vars.items():
            var.set(str(self._part_value(part, key, "") or ""))
        self.part_vars["name"].set(str(self._part_value(part, "name")) + " (Copy)")
        self.part_vars["part_number"].set("")
        self.part_vars["barcode"].set("")
        self.part_vars["quantity"].set("0")
        self._set_part_detail_text(
            "Duplicate taiyaar hai. Part number/barcode khali rakha hai taaki duplicate na bane; check karke Save karo.")

    def do_adjust_stock_dialog(self, preset_type="MANUAL_ADJUSTMENT"):
        if not self.part_selected_rid:
            messagebox.showwarning("Part chuno", "Pehle list se part chuno.")
            return
        part = db.get_part(self.conn, self.part_selected_rid)
        if not part:
            return
        win = tk.Toplevel(self)
        win.title("Stock Adjustment")
        win.configure(bg=NAVY)
        win.geometry("460x340")
        win.transient(self)
        tk.Label(win, text=f"{self._part_value(part, 'name')} — abhi stock "
                           f"{self._part_value(part, 'quantity')}",
                 bg=NAVY, fg=IVORY, font=("Segoe UI", 12, "bold"),
                 wraplength=420).pack(anchor="w", padx=14, pady=(14, 8))
        type_var = tk.StringVar(value=preset_type)
        qty_var = tk.StringVar(value="1")
        reason_var = tk.StringVar()
        tk.Label(win, text="Movement type", bg=NAVY, fg=MIST).pack(anchor="w", padx=14)
        ttk.Combobox(win, textvariable=type_var, state="readonly", width=34,
                     values=["MANUAL_ADJUSTMENT", "CUSTOMER_RETURN",
                             "SUPPLIER_RETURN", "DAMAGED", "CORRECTION"]).pack(
                                 anchor="w", padx=14, pady=4)
        tk.Label(win, text="Quantity badlaav (+ jodo, − ghatao)", bg=NAVY, fg=MIST).pack(
            anchor="w", padx=14)
        tk.Entry(win, textvariable=qty_var, width=18).pack(anchor="w", padx=14, pady=4)
        tk.Label(win, text="Reason *", bg=NAVY, fg=MIST).pack(anchor="w", padx=14)
        tk.Entry(win, textvariable=reason_var, width=42).pack(anchor="w", padx=14, pady=4)
        tk.Label(win, text="Negative stock allowed hai, par warning aur history record hogi.",
                 bg=NAVY, fg=AMBER, wraplength=420).pack(anchor="w", padx=14, pady=6)

        def confirm():
            try:
                delta = int(qty_var.get().strip())
            except ValueError:
                messagebox.showerror("Galat quantity", "Poora number likho.", parent=win)
                return
            if delta == 0 or not reason_var.get().strip():
                messagebox.showwarning("Reason chahiye",
                                       "Quantity badlaav aur reason dono lazmi hain.",
                                       parent=win)
                return
            try:
                try:
                    db.adjust_stock(
                        self.conn, self.part_selected_rid, delta,
                        movement_type=type_var.get(), reason=reason_var.get().strip(),
                        actor="desktop")
                except TypeError:
                    db.adjust_stock(
                        self.conn, self.part_selected_rid, delta,
                        type=type_var.get(), reason=reason_var.get().strip())
            except Exception as exc:
                messagebox.showerror("Stock adjust nahi hua", str(exc), parent=win)
                return
            win.destroy()
            self.refresh_all()
            if self.parts_tree.exists(self.part_selected_rid):
                self.parts_tree.selection_set(self.part_selected_rid)
                self._part_selected()

        row = tk.Frame(win, bg=NAVY)
        row.pack(fill="x", padx=14, pady=10)
        tk.Button(row, text="Confirm Karo", bg=GREEN, fg=INK,
                  font=("Segoe UI", 10, "bold"), relief="flat",
                  command=confirm).pack(side="left", padx=3)
        tk.Button(row, text="Cancel", command=win.destroy).pack(side="left", padx=3)

    def do_adjust_stock(self, delta):
        # Purane shortcuts ke liye: bina reason ke stock nahi badalta.
        self.do_adjust_stock_dialog()
        messagebox.showinfo(
            "Reason lazmi hai",
            f"Stock {delta:+d} karne ke liye adjustment dialog me reason likho.")

    def do_delete_part(self):
        if not self.part_selected_rid:
            return
        part = db.get_part(self.conn, self.part_selected_rid)
        name = self._part_value(part, "name") if part else "ye part"
        if not messagebox.askyesno(
                "Part hatao?", f"{name} ko inventory se hata dein? History surakshit rahegi."):
            return
        db.soft_delete(self.conn, "parts", self.part_selected_rid)
        self._clear_part_form()
        self.refresh_all()

    def do_export_inventory(self):
        rows = getattr(self, "_filtered_parts", []) or db.list_parts(self.conn)
        path = filedialog.asksaveasfilename(
            title="Inventory CSV save karo", defaultextension=".csv",
            filetypes=[("CSV file", "*.csv")], initialfile="dukan-inventory.csv")
        if not path:
            return
        fields = [
            "name", "part_number", "brand", "category", "barcode",
            "vehicle_company", "vehicle_model", "vehicle_variant",
            "vehicle_year_range", "rack_location", "hsn_code", "gst_rate",
            "cost_price", "price", "quantity", "unit", "low_stock_at",
            "desired_stock_level", "supplier", "description", "notes",
            "created_at", "updated_at",
        ]
        try:
            with open(path, "w", newline="", encoding="utf-8-sig") as handle:
                writer = csv.DictWriter(handle, fieldnames=fields)
                writer.writeheader()
                for part in rows:
                    writer.writerow({key: self._part_value(part, key, "")
                                     for key in fields})
        except OSError as exc:
            messagebox.showerror("Export fail", str(exc))
            return
        messagebox.showinfo("Export ho gaya", f"{len(rows)} parts CSV me save ho gaye:\n{path}")

    def refresh_parts(self):
        if not hasattr(self, "parts_tree"):
            return
        parts = db.list_parts(self.conn)

        def options(key, all_label):
            values = sorted({str(self._part_value(p, key)).strip()
                             for p in parts if str(self._part_value(p, key)).strip()})
            return [all_label] + values
        vehicles = sorted({
            " ".join(str(x) for x in [
                self._part_value(p, "vehicle_company"),
                self._part_value(p, "vehicle_model")] if x).strip()
            for p in parts
            if self._part_value(p, "vehicle_company") or self._part_value(p, "vehicle_model")
        })
        self.inventory_filter_boxes["Brand"].configure(values=options("brand", "Sab Brand"))
        self.inventory_filter_boxes["Category"].configure(values=options("category", "Sab Category"))
        self.inventory_filter_boxes["Gaadi"].configure(values=["Sab Gaadi"] + vehicles)
        self.inventory_filter_boxes["Rack"].configure(values=options("rack_location", "Sab Rack"))

        total = len(parts)
        units = sum(int(self._part_value(p, "quantity", 0) or 0) for p in parts)
        low = sum(1 for p in parts
                  if 0 < int(self._part_value(p, "quantity", 0) or 0)
                  <= int(self._part_value(p, "low_stock_at", 2) or 0))
        out = sum(1 for p in parts
                  if int(self._part_value(p, "quantity", 0) or 0) <= 0)
        healthy = max(0, total - low - out)
        value = sum(max(0, int(self._part_value(p, "quantity", 0) or 0))
                    * float(self._part_value(p, "cost_price", 0) or 0)
                    for p in parts)
        self.inventory_card_vars["total"].set(f"{total}  •  {units} units")
        self.inventory_card_vars["low"].set(str(low))
        self.inventory_card_vars["out"].set(str(out))
        self.inventory_card_vars["value"].set(money(value))
        pct = (lambda n: (n * 100 / total) if total else 0)
        health_text = (
            f"Inventory health: Healthy {healthy} ({pct(healthy):.0f}%)  •  "
            f"Kam stock {low} ({pct(low):.0f}%)  •  "
            f"Out {out} ({pct(out):.0f}%)")
        try:
            fast = db.fast_movers(self.conn, limit=3)
            slow = db.slow_movers(self.conn, limit=3)
            reorder = db.reorder_suggestions(self.conn)
            if fast:
                health_text += "  •  Tez: " + ", ".join(
                    str(self._part_value(r, "name")) for r in fast)
            if slow:
                health_text += "  •  Dheere: " + ", ".join(
                    str(self._part_value(r, "name")) for r in slow)
            if reorder:
                health_text += f"  •  Reorder sujhaav: {len(reorder)} parts"
        except Exception:
            pass
        self.inventory_health_label.configure(text=health_text)
        last_updated = max(
            [int(self._part_value(p, "updated_at", 0) or 0) for p in parts] or [0])
        self.inventory_updated_label.configure(text=(
            "Aakhiri update: " + (
                datetime.fromtimestamp(last_updated / 1000).strftime("%d %b, %I:%M %p")
                if last_updated else "—")))

        filtered = self._filtered_inventory_parts(parts)
        self._filtered_parts = filtered
        selected = self.part_selected_rid
        for item in self.parts_tree.get_children():
            self.parts_tree.delete(item)
        if not parts:
            self._set_part_detail_text("Abhi inventory empty hai.\n\nPehla Part Jodo — form bhar kar Save Part dabao.")
        elif not filtered:
            self._set_part_detail_text("Koi matching part nahi mila.\n\nFilters Saaf Karo dabakar dobara dekho.")
        for p in filtered:
            qty = int(self._part_value(p, "quantity", 0) or 0)
            low_at = int(self._part_value(p, "low_stock_at", 2) or 0)
            if qty <= 0:
                status, tag = "● Out of Stock", "out"
            elif qty <= low_at:
                status, tag = "● Kam Stock", "low"
            else:
                status, tag = "● Healthy", "healthy"
            vehicle = " ".join(str(x) for x in [
                self._part_value(p, "vehicle_company"),
                self._part_value(p, "vehicle_model"),
                self._part_value(p, "vehicle_variant"),
                self._part_value(p, "vehicle_year_range"),
            ] if x)
            self.parts_tree.insert(
                "", "end", iid=self._part_value(p, "remote_id"),
                values=(
                    self._part_value(p, "name"), self._part_value(p, "brand"),
                    self._part_value(p, "part_number"), vehicle,
                    self._part_value(p, "rack_location"),
                    money(float(self._part_value(p, "cost_price", 0) or 0)),
                    money(float(self._part_value(p, "price", 0) or 0)),
                    f"{qty} {self._part_value(p, 'unit', 'pcs')}", status),
                tags=(tag,))
        if selected and self.parts_tree.exists(selected):
            self.parts_tree.selection_set(selected)


    # ---------------- Stock-in ----------------

    def _build_stockin(self, f):
        form = tk.Frame(f, bg=NAVY)
        form.pack(fill="x", padx=10, pady=8)
        tk.Label(form, text="Part:", bg=NAVY, fg=IVORY).grid(row=0, column=0, sticky="e")
        self.stockin_part = ttk.Combobox(form, width=40, state="readonly")
        self.stockin_part.grid(row=0, column=1, padx=4)
        tk.Label(form, text="Supplier:", bg=NAVY, fg=IVORY).grid(row=0, column=2, sticky="e")
        self.stockin_supplier = tk.StringVar()
        tk.Entry(form, textvariable=self.stockin_supplier, width=24).grid(row=0, column=3, padx=4)
        tk.Label(form, text="Qty:", bg=NAVY, fg=IVORY).grid(row=1, column=0, sticky="e", pady=4)
        self.stockin_qty = tk.StringVar()
        tk.Entry(form, textvariable=self.stockin_qty, width=10).grid(row=1, column=1, sticky="w", padx=4)
        tk.Label(form, text="Kharid ₹/piece (GST bina):", bg=NAVY, fg=IVORY).grid(row=1, column=2, sticky="e")
        self.stockin_price = tk.StringVar()
        tk.Entry(form, textvariable=self.stockin_price, width=12).grid(row=1, column=3, sticky="w", padx=4)
        tk.Label(form, text="GST % (input credit):", bg=NAVY, fg=IVORY).grid(row=2, column=2, sticky="e", pady=4)
        self.stockin_gst = tk.StringVar(value="18")
        tk.Entry(form, textvariable=self.stockin_gst, width=12).grid(row=2, column=3, sticky="w", padx=4)
        tk.Button(form, text="Kharid save karo (stock badhega)",
                  command=self.do_stockin).grid(row=2, column=1, pady=6, sticky="w")

        cols = ("date", "supplier", "part", "qty", "price", "gst", "total")
        self.purchases_tree = ttk.Treeview(f, columns=cols, show="headings", height=14)
        for col, label, width in [
            ("date", "Taarikh", 130), ("supplier", "Supplier", 190), ("part", "Part", 210),
            ("qty", "Qty", 55), ("price", "₹/piece", 85), ("gst", "GST (input)", 95),
            ("total", "Kul", 95),
        ]:
            self.purchases_tree.heading(col, text=label)
            self.purchases_tree.column(col, width=width)
        self.purchases_tree.pack(fill="both", expand=True, padx=10, pady=6)
        self.stockin_part_map = {}

    def do_stockin(self):
        name = self.stockin_part.get()
        rid = self.stockin_part_map.get(name)
        if not rid:
            messagebox.showwarning("Part chuno", "Pehle part chuno.")
            return
        if not self.stockin_supplier.get().strip():
            messagebox.showwarning("Supplier", "Supplier ka naam lazmi hai.")
            return
        qty = parse_int(self.stockin_qty.get())
        if qty <= 0:
            messagebox.showwarning("Qty", "Quantity 0 se zyada honi chahiye.")
            return
        db.record_purchase(
            self.conn, self.stockin_supplier.get().strip(), rid,
            qty, parse_float(self.stockin_price.get()),
            parse_float(self.stockin_gst.get(), 18.0),
        )
        self.refresh_all()

    def refresh_stockin(self):
        if not hasattr(self, "purchases_tree"):
            return
        parts = db.list_parts(self.conn)
        self.stockin_part_map = {p["name"]: p["remote_id"] for p in parts}
        self.stockin_part["values"] = list(self.stockin_part_map.keys())
        for item in self.purchases_tree.get_children():
            self.purchases_tree.delete(item)
        for pur in db.list_purchases(self.conn):
            date = datetime.fromtimestamp(pur["created_at"] / 1000).strftime("%d %b, %I:%M %p")
            self.purchases_tree.insert(
                "", "end",
                values=(date, pur["supplier_name"], pur["part_name"], pur["quantity"],
                        money(pur["purchase_price"]), money(pur["gst_amount"]),
                        money(pur["total_cost"])),
            )

    # ---------------- Bill (teen column — UI_SPEC 5) ----------------

    def _build_bill(self, f):
        # LEFT (~40%): graahak/gaadi picker + search + results
        left = tk.Frame(f, bg=NAVY)
        left.pack(side="left", fill="both", expand=True, padx=(10, 4), pady=8)
        tk.Label(left, text="Graahak:", bg=NAVY, fg=MIST).pack(anchor="w")
        self.bill_customer = ttk.Combobox(left, state="readonly")
        self.bill_customer.pack(fill="x", pady=2)
        self.bill_customer.bind("<<ComboboxSelected>>", lambda e: self._bill_customer_changed())
        tk.Label(left, text="Gaadi (link):", bg=NAVY, fg=MIST).pack(anchor="w", pady=(6, 0))
        self.bill_vehicle = ttk.Combobox(left, state="readonly")
        self.bill_vehicle.pack(fill="x", pady=2)
        tk.Label(left, text="Part khojo (F3 jaisa tez search):", bg=NAVY, fg=MIST).pack(anchor="w", pady=(8, 0))
        self.bill_search = tk.StringVar()
        self.bill_search.trace_add("write", lambda *_: self.refresh_bill_results())
        self.bill_search_entry = tk.Entry(left, textvariable=self.bill_search)
        self.bill_search_entry.pack(fill="x", pady=2)
        tk.Label(left, text="Part par double-click = bill me jodo", bg=NAVY, fg=MIST,
                 font=("Segoe UI", 9)).pack(anchor="w")
        self.bill_parts_list = tk.Listbox(left, bg=RAISED, fg=IVORY,
                                          selectbackground=GREEN, selectforeground=INK)
        self.bill_parts_list.pack(fill="both", expand=True, pady=4)
        self.bill_parts_list.bind("<Double-Button-1>", self._bill_add)
        self.bill_parts_list.bind("<Return>", self._bill_add)
        self.bill_part_map = {}
        self.bill_customer_map = {}
        self.bill_vehicle_map = {}

        # CENTRE (~35%): cart
        centre = tk.Frame(f, bg=NAVY)
        centre.pack(side="left", fill="both", expand=True, padx=4, pady=8)
        tk.Label(centre, text="Cart (bill ki lines)", bg=NAVY, fg=IVORY,
                 font=("Segoe UI", 12, "bold")).pack(anchor="w")
        self.cart_list = tk.Listbox(centre, bg=RAISED, fg=IVORY, height=16,
                                    selectbackground=GREEN, selectforeground=INK)
        self.cart_list.pack(fill="both", expand=True, pady=4)
        crow = tk.Frame(centre, bg=NAVY)
        crow.pack(fill="x")
        tk.Button(crow, text="Qty +1", command=lambda: self._cart_change_qty(1)).pack(side="left", padx=2)
        tk.Button(crow, text="Qty −1", command=lambda: self._cart_change_qty(-1)).pack(side="left", padx=2)
        tk.Button(crow, text="Line hatao", command=self._cart_remove).pack(side="left", padx=2)
        tk.Button(crow, text="Cart saaf", command=self._cart_clear).pack(side="left", padx=2)
        self.cart_warn = tk.StringVar(value="")
        tk.Label(centre, textvariable=self.cart_warn, bg=NAVY, fg=AMBER,
                 wraplength=300, justify="left").pack(anchor="w", pady=6)

        # RIGHT (fixed 340): sticky summary — grand total sabse bada
        right = tk.Frame(f, bg=PANEL, width=340)
        right.pack(side="right", fill="y", padx=(4, 10), pady=8)
        right.pack_propagate(False)
        tk.Label(right, text="Hisaab", bg=PANEL, fg=IVORY,
                 font=("Segoe UI", 13, "bold")).pack(anchor="w", padx=12, pady=(10, 2))
        opts = tk.Frame(right, bg=PANEL)
        opts.pack(fill="x", padx=12)
        tk.Label(opts, text="Keemat:", bg=PANEL, fg=MIST).grid(row=0, column=0, sticky="w")
        self.price_mode = tk.StringVar(value="excl")
        tk.Radiobutton(opts, text="GST bina", variable=self.price_mode, value="excl",
                       bg=PANEL, fg=IVORY, selectcolor=RAISED,
                       command=self._bill_update_total).grid(row=0, column=1, sticky="w")
        tk.Radiobutton(opts, text="GST samet", variable=self.price_mode, value="incl",
                       bg=PANEL, fg=IVORY, selectcolor=RAISED,
                       command=self._bill_update_total).grid(row=0, column=2, sticky="w")
        tk.Label(opts, text="Bikri:", bg=PANEL, fg=MIST).grid(row=1, column=0, sticky="w")
        self.sale_type = tk.StringVar(value="INTRA")
        tk.Radiobutton(opts, text="State andar (CGST+SGST)", variable=self.sale_type, value="INTRA",
                       bg=PANEL, fg=IVORY, selectcolor=RAISED,
                       command=self._bill_update_total).grid(row=1, column=1, columnspan=2, sticky="w")
        tk.Radiobutton(opts, text="Dusra state (IGST)", variable=self.sale_type, value="INTER",
                       bg=PANEL, fg=IVORY, selectcolor=RAISED,
                       command=self._bill_update_total).grid(row=2, column=1, columnspan=2, sticky="w")
        tk.Label(opts, text="Discount:", bg=PANEL, fg=MIST).grid(row=3, column=0, sticky="w", pady=(6, 0))
        self.discount_type = tk.StringVar(value="FLAT")
        tk.Radiobutton(opts, text="₹ Flat", variable=self.discount_type, value="FLAT",
                       bg=PANEL, fg=IVORY, selectcolor=RAISED,
                       command=self._bill_update_total).grid(row=3, column=1, sticky="w", pady=(6, 0))
        tk.Radiobutton(opts, text="% Percent", variable=self.discount_type, value="PERCENT",
                       bg=PANEL, fg=IVORY, selectcolor=RAISED,
                       command=self._bill_update_total).grid(row=3, column=2, sticky="w", pady=(6, 0))
        self.bill_discount = tk.StringVar()
        self.bill_discount.trace_add("write", lambda *_: self._bill_update_total())
        tk.Entry(opts, textvariable=self.bill_discount, width=12).grid(row=4, column=1, sticky="w", pady=2)
        tk.Label(opts, text="Cash mila ₹ (khali = pura):", bg=PANEL, fg=MIST).grid(row=5, column=0, columnspan=2, sticky="w", pady=(6, 0))
        self.bill_paid = tk.StringVar()
        self.bill_paid.trace_add("write", lambda *_: self._bill_update_total())
        tk.Entry(opts, textvariable=self.bill_paid, width=12).grid(row=6, column=1, sticky="w", pady=2)

        self.bill_breakup = tk.StringVar(value="")
        tk.Label(right, textvariable=self.bill_breakup, bg=PANEL, fg=MIST,
                 justify="left", font=("Consolas", 10)).pack(anchor="w", padx=12, pady=(10, 0))
        tk.Label(right, text="GRAND TOTAL", bg=PANEL, fg=MIST,
                 font=("Segoe UI", 10, "bold")).pack(anchor="w", padx=12, pady=(8, 0))
        self.bill_total_var = tk.StringVar(value="₹0")
        tk.Label(right, textvariable=self.bill_total_var, bg=PANEL, fg=IVORY,
                 font=("Segoe UI", 28, "bold")).pack(anchor="w", padx=12)
        self.bill_udhaar_var = tk.StringVar(value="")
        tk.Label(right, textvariable=self.bill_udhaar_var, bg=PANEL, fg=AMBER,
                 font=("Segoe UI", 11, "bold")).pack(anchor="w", padx=12)
        tk.Button(right, text="Bill banao  (F9)", bg=GREEN, fg=INK,
                  font=("Segoe UI", 13, "bold"), height=2,
                  command=self.do_make_bill).pack(fill="x", padx=12, pady=(12, 4))
        tk.Button(right, text="PDF Print  (F10)", command=self.do_print_last_bill).pack(fill="x", padx=12, pady=2)
        self.bill_msg = tk.StringVar(value="")
        tk.Label(right, textvariable=self.bill_msg, bg=PANEL, fg=GREEN,
                 wraplength=310, justify="left").pack(anchor="w", padx=12, pady=6)

    def _bill_customer_changed(self):
        self._refresh_bill_vehicles()

    def _refresh_bill_vehicles(self):
        cust_name = self.bill_customer.get()
        cust_rid = self.bill_customer_map.get(cust_name)
        vehicles = [v for v in db.list_vehicles(self.conn)
                    if cust_rid and v["customer_remote_id"] == cust_rid]
        self.bill_vehicle_map = {
            f"{v['vehicle_number']} {v['company']} {v['model']}".strip(): v["remote_id"]
            for v in vehicles
        }
        self.bill_vehicle["values"] = ["Bina gaadi link"] + list(self.bill_vehicle_map.keys())
        self.bill_vehicle.set("Bina gaadi link")

    def _bill_add(self, _event=None):
        sel = self.bill_parts_list.curselection()
        if not sel:
            return
        rid = self.bill_part_map.get(self.bill_parts_list.get(sel[0]))
        if rid:
            self.cart[rid] = self.cart.get(rid, 0) + 1
            self._cart_refresh()

    def _cart_change_qty(self, delta):
        sel = self.cart_list.curselection()
        if not sel:
            return
        text = self.cart_list.get(sel[0])
        for rid in list(self.cart):
            part = db.get_part(self.conn, rid)
            if part and text.startswith(part["name"]):
                new_qty = self.cart[rid] + delta
                if new_qty <= 0:
                    del self.cart[rid]
                else:
                    self.cart[rid] = new_qty
                break
        self._cart_refresh()

    def _cart_remove(self):
        sel = self.cart_list.curselection()
        if not sel:
            return
        text = self.cart_list.get(sel[0])
        for rid in list(self.cart):
            part = db.get_part(self.conn, rid)
            if part and text.startswith(part["name"]):
                del self.cart[rid]
                break
        self._cart_refresh()

    def _cart_clear(self):
        self.cart = {}
        self._cart_refresh()

    def _cart_lines_for_calc(self):
        lines = []
        for rid, qty in self.cart.items():
            part = db.get_part(self.conn, rid)
            if part:
                lines.append({
                    "name": part["name"], "hsn_code": part["hsn_code"] or "",
                    "gst_rate": float(part["gst_rate"] or 0),
                    "unit_price": float(part["price"]),
                    "unit_cost": float(part["cost_price"]), "quantity": qty,
                    "_stock": part["quantity"],
                })
        return lines

    def _cart_refresh(self):
        self.cart_list.delete(0, "end")
        short = []
        for rid, qty in self.cart.items():
            part = db.get_part(self.conn, rid)
            if part:
                self.cart_list.insert(
                    "end", f"{part['name']} × {qty} = {money(part['price'] * qty)}")
                if qty > part["quantity"]:
                    short.append(part["name"])
        if short:
            self.cart_warn.set("Chetaavni: " + ", ".join(short) +
                               " ka stock kam hai — bill ban jayega, stock minus me jayega.")
        else:
            self.cart_warn.set("")
        self._bill_update_total()

    def _bill_calc(self):
        lines = self._cart_lines_for_calc()
        if not lines:
            return None
        return gst_calc.calculate_bill(
            lines,
            discount_type=self.discount_type.get(),
            discount_value=parse_float(self.bill_discount.get()),
            sale_type=self.sale_type.get(),
            price_includes_gst=self.price_mode.get() == "incl",
        )

    def _bill_update_total(self):
        calc = self._bill_calc()
        if calc is None:
            self.bill_total_var.set("₹0")
            self.bill_breakup.set("")
            self.bill_udhaar_var.set("")
            return
        rows = [f"Subtotal      {money(calc['subtotal'])}"]
        if calc["discount_amount"] > 0:
            rows.append(f"Discount     -{money(calc['discount_amount'])}")
        rows.append(f"Taxable       {money(calc['taxable_value'])}")
        if self.sale_type.get() == "INTER":
            rows.append(f"IGST          {money(calc['igst_amount'])}")
        else:
            rows.append(f"CGST          {money(calc['cgst_amount'])}")
            rows.append(f"SGST          {money(calc['sgst_amount'])}")
        if calc["round_off"]:
            rows.append(f"Round off     {money(calc['round_off'])}")
        rows.append(f"Munafa (lag.) {money(calc['profit'])}")
        self.bill_breakup.set("\n".join(rows))
        total = calc["grand_total"]
        self.bill_total_var.set(money(total))
        paid_text = self.bill_paid.get().strip()
        paid = parse_float(paid_text, total) if paid_text else total
        udhaar = max(0.0, total - paid)
        self.bill_udhaar_var.set(f"Udhaar jayega: {money(udhaar)}" if udhaar > 0 else "")

    def do_make_bill(self):
        if self.current_frame != "bill" or not self.cart:
            if not self.cart:
                messagebox.showwarning("Cart khali", "Pehle bill me part jodo.")
            return
        cust_name = self.bill_customer.get()
        customer = None
        if cust_name and cust_name != "Walk-in":
            rid = self.bill_customer_map.get(cust_name)
            customer = db.get_customer(self.conn, rid) if rid else None
        veh_label = self.bill_vehicle.get()
        vehicle = None
        if veh_label and veh_label != "Bina gaadi link":
            vrid = self.bill_vehicle_map.get(veh_label)
            vehicle = db.get_vehicle(self.conn, vrid) if vrid else None
        paid_text = self.bill_paid.get().strip()
        try:
            bill = db.create_bill(
                self.conn, list(self.cart.items()), customer=customer,
                discount_type=self.discount_type.get(),
                discount_value=parse_float(self.bill_discount.get()),
                paid_amount=parse_float(paid_text) if paid_text else None,
                sale_type=self.sale_type.get(),
                price_includes_gst=self.price_mode.get() == "incl",
                vehicle=vehicle,
            )
        except ValueError as e:
            messagebox.showerror("Bill nahi bana", str(e))
            return
        self.last_bill = bill
        pdf_path = None
        try:
            pdf_path = bills_pdf.generate_for_bill(self.conn, bill)
        except Exception:
            pdf_path = None
        self.bill_msg.set(
            f"Bill #{bill['bill_number']} ban gaya — {money(bill['total'])}" +
            (f"\nUdhaar: {money(bill['total'] - bill['paid_amount'])}" if bill["total"] > bill["paid_amount"] else "") +
            (f"\nPDF: {pdf_path}" if pdf_path else ""))
        self._cart_clear()
        self.bill_discount.set("")
        self.bill_paid.set("")
        self.refresh_all()

    def do_print_last_bill(self):
        if not self.last_bill:
            messagebox.showinfo("PDF", "Pehle ek bill banao — phir F10 se uska PDF khulega.")
            return
        try:
            path = bills_pdf.generate_for_bill(self.conn, self.last_bill)
            if os.name == "nt":
                os.startfile(path)  # noqa: S606 — Windows par PDF default viewer me khulta hai
            else:
                messagebox.showinfo("PDF taiyaar", f"PDF yahan hai:\n{path}")
        except Exception as e:  # noqa: BLE001
            messagebox.showerror("PDF fail", str(e))

    def refresh_bill(self):
        if not hasattr(self, "bill_parts_list"):
            return
        query = self.bill_search.get().lower() if hasattr(self, "bill_search") else ""
        self.bill_parts_list.delete(0, "end")
        self.bill_part_map = {}
        for p in db.list_parts(self.conn):
            haystack = " ".join([p["name"], p["part_number"], p["brand"],
                                 p["vehicle_company"], p["vehicle_model"]]).lower()
            if query and query not in haystack:
                continue
            label = f"{p['name']} — {money(p['price'])} (stock {p['quantity']})"
            self.bill_part_map[label] = p["remote_id"]
            self.bill_parts_list.insert("end", label)
        customers = db.list_customers(self.conn)
        self.bill_customer_map = {c["name"]: c["remote_id"] for c in customers}
        self.bill_customer["values"] = ["Walk-in"] + list(self.bill_customer_map.keys())
        if not self.bill_customer.get():
            self.bill_customer.set("Walk-in")
        self._refresh_bill_vehicles()

    def refresh_bill_results(self):
        self.refresh_bill()

    # ---------------- Graahak ----------------

    def _build_customers(self, f):
        top = tk.Frame(f, bg=NAVY)
        top.pack(fill="x", padx=10, pady=8)
        tk.Button(top, text="Gaadiyon ke record →", command=lambda: self.show_frame("vehicles")).pack(side="left")
        cols = ("name", "phone", "vehicle", "balance")
        self.cust_tree = ttk.Treeview(f, columns=cols, show="headings", height=10)
        for col, label, width in [
            ("name", "Graahak", 200), ("phone", "Phone", 120),
            ("vehicle", "Gaadi", 220), ("balance", "Bakaya", 110),
        ]:
            self.cust_tree.heading(col, text=label)
            self.cust_tree.column(col, width=width)
        self.cust_tree.pack(fill="x", padx=10)
        self.cust_tree.bind("<<TreeviewSelect>>", self._customer_selected)

        form = tk.Frame(f, bg=NAVY)
        form.pack(fill="x", padx=10, pady=6)
        self.cust_vars = {}
        for i, (key, label, width) in enumerate([
            ("name", "Naam", 18), ("phone", "Phone", 13), ("gstin", "GSTIN", 16),
            ("vehicle_number", "Gaadi No.", 13), ("vehicle_model", "Gaadi Model", 16),
            ("address", "Pata", 14), ("notes", "Note", 14),
        ]):
            tk.Label(form, text=label, bg=NAVY, fg=MIST).grid(row=0, column=i * 2, sticky="e")
            var = tk.StringVar()
            tk.Entry(form, textvariable=var, width=width).grid(row=0, column=i * 2 + 1, padx=2)
            self.cust_vars[key] = var
        btns = tk.Frame(f, bg=NAVY)
        btns.pack(fill="x", padx=10)
        tk.Button(btns, text="Save graahak", command=self.do_save_customer).pack(side="left", padx=2)
        tk.Button(btns, text="Naya (form saaf)", command=self._clear_customer_form).pack(side="left", padx=2)
        tk.Button(btns, text="Graahak hatao", command=self.do_delete_customer).pack(side="left", padx=2)

        act = tk.Frame(f, bg=NAVY)
        act.pack(fill="x", padx=10, pady=6)
        tk.Label(act, text="Rakam ₹:", bg=NAVY, fg=IVORY).pack(side="left")
        self.ledger_amount = tk.StringVar()
        tk.Entry(act, textvariable=self.ledger_amount, width=12).pack(side="left", padx=4)
        tk.Label(act, text="Note:", bg=NAVY, fg=IVORY).pack(side="left")
        self.ledger_note = tk.StringVar()
        tk.Entry(act, textvariable=self.ledger_note, width=24).pack(side="left", padx=4)
        tk.Button(act, text="Paisa Liya (vasuli)", command=lambda: self.do_ledger("PAYMENT")).pack(side="left", padx=2)
        tk.Button(act, text="Udhaar Diya", command=lambda: self.do_ledger("UDHAAR")).pack(side="left", padx=2)
        self.cust_balance_var = tk.StringVar(value="")
        tk.Label(f, textvariable=self.cust_balance_var, bg=NAVY, fg=IVORY,
                 font=("Segoe UI", 13, "bold")).pack(anchor="w", padx=10)
        self.ledger_list = tk.Listbox(f, height=7, bg=RAISED, fg=IVORY)
        self.ledger_list.pack(fill="both", expand=True, padx=10, pady=4)

    def _clear_customer_form(self):
        self.selected_customer = None
        for var in self.cust_vars.values():
            var.set("")
        self.ledger_list.delete(0, "end")
        self.cust_balance_var.set("")

    def _customer_selected(self, _event=None):
        sel = self.cust_tree.selection()
        if not sel:
            return
        cust = db.get_customer(self.conn, sel[0])
        if not cust:
            return
        self.selected_customer = sel[0]
        for key in ("name", "phone", "gstin", "vehicle_number", "vehicle_model", "address", "notes"):
            self.cust_vars[key].set(cust[key] or "")
        self._refresh_ledger_panel()

    def _refresh_ledger_panel(self):
        if not self.selected_customer:
            return
        balance = db.customer_balance(self.conn, self.selected_customer)
        self.cust_balance_var.set(f"Bakaya: {money(balance)}")
        self.ledger_list.delete(0, "end")
        for entry in db.ledger_for_customer(self.conn, self.selected_customer):
            date = datetime.fromtimestamp(entry["created_at"] / 1000).strftime("%d %b")
            sign = "+" if entry["type"] == "UDHAAR" else "−"
            self.ledger_list.insert(
                "end", f"{date}  {sign} {money(entry['amount'])}  {entry['note']} ({entry['type']})")

    def do_save_customer(self):
        v = self.cust_vars
        if not v["name"].get().strip():
            messagebox.showwarning("Naam chahiye", "Graahak ka naam lazmi hai.")
            return
        cust = {"remote_id": self.selected_customer}
        for key in ("name", "phone", "gstin", "vehicle_number", "vehicle_model", "address", "notes"):
            cust[key] = v[key].get().strip()
        saved = db.save_customer(self.conn, cust)
        self.selected_customer = saved["remote_id"]
        self.refresh_all()

    def do_delete_customer(self):
        if not self.selected_customer:
            return
        db.soft_delete(self.conn, "customers", self.selected_customer)
        self._clear_customer_form()
        self.refresh_all()

    def do_ledger(self, entry_type):
        if not self.selected_customer:
            messagebox.showwarning("Graahak chuno", "Pehle list se graahak chuno.")
            return
        amount = parse_float(self.ledger_amount.get())
        if amount <= 0:
            messagebox.showwarning("Rakam", "Rakam 0 se zyada honi chahiye.")
            return
        note = self.ledger_note.get().strip() or (
            "Cash vasuli" if entry_type == "PAYMENT" else "Haath udhaar")
        db.add_ledger_entry(self.conn, self.selected_customer, entry_type, amount, note)
        self.ledger_amount.set("")
        self.ledger_note.set("")
        self.refresh_all()
        self._refresh_ledger_panel()

    def refresh_customers(self):
        if not hasattr(self, "cust_tree"):
            return
        for item in self.cust_tree.get_children():
            self.cust_tree.delete(item)
        balances = db.all_balances(self.conn)
        for c in db.list_customers(self.conn):
            vehicle = " ".join(x for x in [c["vehicle_model"], c["vehicle_number"]] if x)
            balance = balances.get(c["remote_id"], 0.0)
            self.cust_tree.insert(
                "", "end", iid=c["remote_id"],
                values=(c["name"], c["phone"], vehicle,
                        money(balance) if balance > 0 else "Saaf"),
            )

    # ---------------- Gaadiyan ----------------

    def _build_vehicles(self, f):
        cols = ("number", "vehicle", "owner", "bills", "spent")
        self.veh_tree = ttk.Treeview(f, columns=cols, show="headings", height=9)
        for col, label, width in [
            ("number", "Number Plate", 150), ("vehicle", "Gaadi", 170),
            ("owner", "Malik", 150), ("bills", "Bills", 60), ("spent", "Kul Kharcha", 110),
        ]:
            self.veh_tree.heading(col, text=label)
            self.veh_tree.column(col, width=width)
        self.veh_tree.pack(fill="x", padx=10, pady=8)
        self.veh_tree.bind("<<TreeviewSelect>>", self._vehicle_selected)

        form = tk.Frame(f, bg=NAVY)
        form.pack(fill="x", padx=10, pady=4)
        self.veh_vars = {}
        for i, (key, label, width) in enumerate([
            ("vehicle_number", "Number", 15), ("company", "Company", 13),
            ("model", "Model", 13), ("notes", "Note", 18),
        ]):
            tk.Label(form, text=label, bg=NAVY, fg=MIST).grid(row=0, column=i * 2, sticky="e")
            var = tk.StringVar()
            tk.Entry(form, textvariable=var, width=width).grid(row=0, column=i * 2 + 1, padx=2)
            self.veh_vars[key] = var
        tk.Label(form, text="Malik:", bg=NAVY, fg=MIST).grid(row=1, column=0, sticky="e", pady=4)
        self.veh_owner = ttk.Combobox(form, width=24, state="readonly")
        self.veh_owner.grid(row=1, column=1, columnspan=3, sticky="w", padx=2)
        btns = tk.Frame(f, bg=NAVY)
        btns.pack(fill="x", padx=10)
        tk.Button(btns, text="Save gaadi", command=self.do_save_vehicle).pack(side="left", padx=2)
        tk.Button(btns, text="Nayi (form saaf)", command=self._clear_vehicle_form).pack(side="left", padx=2)
        tk.Button(btns, text="Gaadi hatao", command=self.do_delete_vehicle).pack(side="left", padx=2)
        self.veh_selected = None
        self.veh_owner_map = {}
        tk.Label(f, text="Is gaadi ka record (bills + lage parts):", bg=NAVY, fg=IVORY,
                 font=("Segoe UI", 11, "bold")).pack(anchor="w", padx=10, pady=(8, 2))
        self.veh_history = tk.Listbox(f, height=8, bg=RAISED, fg=IVORY)
        self.veh_history.pack(fill="both", expand=True, padx=10, pady=4)

    def _clear_vehicle_form(self):
        self.veh_selected = None
        for var in self.veh_vars.values():
            var.set("")
        self.veh_history.delete(0, "end")

    def _vehicle_selected(self, _event=None):
        sel = self.veh_tree.selection()
        if not sel:
            return
        v = db.get_vehicle(self.conn, sel[0])
        if not v:
            return
        self.veh_selected = sel[0]
        for key in ("vehicle_number", "company", "model", "notes"):
            self.veh_vars[key].set(v[key] or "")
        owner_name = v["customer_name"] or "Koi nahi"
        self.veh_owner.set(owner_name)
        self.veh_history.delete(0, "end")
        for bill in db.bills_for_vehicle(self.conn, v["remote_id"]):
            date = datetime.fromtimestamp(bill["created_at"] / 1000).strftime("%d %b %Y")
            self.veh_history.insert(
                "end", f"Bill #{bill['bill_number']} — {date} — {money(bill['total'])}")
            for item in db.bill_items(self.conn, bill["remote_id"]):
                self.veh_history.insert(
                    "end", f"    • {item['product_name']} ×{item['quantity']} — {money(item['line_total'])}")

    def do_save_vehicle(self):
        v = self.veh_vars
        if not v["vehicle_number"].get().strip():
            messagebox.showwarning("Number chahiye", "Gaadi ka number plate lazmi hai.")
            return
        owner_name = self.veh_owner.get()
        owner_rid = self.veh_owner_map.get(owner_name)
        vehicle = {
            "remote_id": self.veh_selected,
            "vehicle_number": v["vehicle_number"].get().strip(),
            "company": v["company"].get().strip(),
            "model": v["model"].get().strip(),
            "notes": v["notes"].get().strip(),
            "customer_remote_id": owner_rid,
            "customer_name": owner_name if owner_rid else "",
        }
        saved = db.save_vehicle(self.conn, vehicle)
        self.veh_selected = saved["remote_id"]
        self.refresh_all()

    def do_delete_vehicle(self):
        if not self.veh_selected:
            return
        db.soft_delete(self.conn, "vehicles", self.veh_selected)
        self._clear_vehicle_form()
        self.refresh_all()

    def refresh_vehicles(self):
        if not hasattr(self, "veh_tree"):
            return
        for item in self.veh_tree.get_children():
            self.veh_tree.delete(item)
        for v in db.list_vehicles(self.conn):
            vbills = db.bills_for_vehicle(self.conn, v["remote_id"])
            label = " ".join(x for x in [v["company"], v["model"]] if x)
            self.veh_tree.insert(
                "", "end", iid=v["remote_id"],
                values=(v["vehicle_number"], label, v["customer_name"],
                        len(vbills), money(sum(b["total"] for b in vbills))),
            )
        customers = db.list_customers(self.conn)
        self.veh_owner_map = {c["name"]: c["remote_id"] for c in customers}
        self.veh_owner["values"] = ["Koi nahi"] + list(self.veh_owner_map.keys())

    # ---------------- Report ----------------

    def _build_report(self, f):
        nav = tk.Frame(f, bg=NAVY)
        nav.pack(fill="x", padx=10, pady=6)
        tk.Button(nav, text="← Pichhla din", command=lambda: self._shift_report(-1)).pack(side="left")
        self.report_day_var = tk.StringVar()
        tk.Label(nav, textvariable=self.report_day_var, bg=NAVY, fg=IVORY,
                 font=("Segoe UI", 12, "bold")).pack(side="left", padx=10)
        tk.Button(nav, text="Agla din →", command=lambda: self._shift_report(1)).pack(side="left")
        tk.Button(nav, text="Aaj", command=self._report_today).pack(side="left", padx=6)
        self.report_text = tk.Text(f, height=20, font=("Consolas", 11),
                                   bg=RAISED, fg=IVORY)
        self.report_text.pack(fill="both", expand=True, padx=10)
        brow = tk.Frame(f, bg=NAVY)
        brow.pack(fill="x", padx=10, pady=6)
        tk.Label(brow, text="Bill chuno →", bg=NAVY, fg=MIST).pack(side="left")
        self.report_bills = tk.Listbox(brow, height=4, width=60, bg=RAISED, fg=IVORY)
        self.report_bills.pack(side="left", padx=6)
        tk.Button(brow, text="Is bill ka PDF banao", command=self.do_report_pdf).pack(side="left", padx=4)
        self.report_bill_map = {}

    def _shift_report(self, days):
        self.report_day += days * 86_400_000
        self.refresh_report()

    def _report_today(self):
        self.report_day = db.now_ms()
        self.refresh_report()

    def do_report_pdf(self):
        sel = self.report_bills.curselection()
        if not sel:
            messagebox.showwarning("Bill chuno", "Pehle list se bill chuno.")
            return
        rid = self.report_bill_map.get(self.report_bills.get(sel[0]))
        bill = db.get_bill(self.conn, rid) if rid else None
        if not bill:
            return
        path = bills_pdf.generate_for_bill(self.conn, bill)
        messagebox.showinfo("PDF taiyaar", f"PDF yahan bana:\n{path}")

    def refresh_report(self):
        if not hasattr(self, "report_text"):
            return
        day = datetime.fromtimestamp(self.report_day / 1000).strftime("%d %b %Y")
        self.report_day_var.set(day)
        report = db.daily_report(self.conn, self.report_day)
        month = db.monthly_gst_report(self.conn, self.report_day)
        month_name = datetime.fromtimestamp(self.report_day / 1000).strftime("%B %Y")
        lines = [
            f"Daily Report — {day}",
            "-" * 52,
            f"Kul bikri        : {money(report['total_sales'])}",
            f"Bill bane        : {report['bill_count']}",
            f"Cash aaya        : {money(report['cash_received'])}",
            f"Udhaar gaya      : {money(report['udhaar_given'])}",
            f"Vasuli (purana)  : {money(report['payments_received'])}",
            f"Munafa           : {money(report['profit'])}",
            f"GST jama (aaj)   : {money(report['gst_collected'])}",
            "",
            f"Monthly GST Summary — {month_name} (GSTR-style)",
            "-" * 52,
            f"GST collected (sales)  : {money(month['gst_collected'])}",
            f"GST paid (kharid input): {money(month['gst_paid'])}",
            f"Net GST payable        : {money(month['net_payable'])}",
            f"Mahine ki bikri        : {money(month['total_sales'])}  ({month['bill_count']} bill)",
            f"Mahine ka munafa       : {money(month['profit'])}",
            "",
            "Us din ke bill:",
        ]
        if not report["bills"]:
            lines.append("  (koi bill nahi)")
        self.report_bill_map = {}
        self.report_bills.delete(0, "end")
        for b in report["bills"]:
            vehicle = f" • {b['vehicle_number']}" if b["vehicle_number"] else ""
            lines.append(
                f"  Bill #{b['bill_number']} — {b['customer_name']}{vehicle} — {money(b['total'])}")
            label = f"Bill #{b['bill_number']} — {b['customer_name']} — {money(b['total'])}"
            self.report_bill_map[label] = b["remote_id"]
            self.report_bills.insert("end", label)
        self.report_text.delete("1.0", "end")
        self.report_text.insert("1.0", "\n".join(lines))

    # ---------------- AI Sahayak ----------------

    def _build_ai(self, f):
        tk.Label(f, text="Shop Sahayak", bg=NAVY, fg=IVORY,
                 font=("Segoe UI", 16, "bold")).pack(anchor="w", padx=14, pady=(12, 0))
        status = ("Bundled AI model taiyaar hai." if self.assistant.model_ready else
                  "Abhi jawab data se seedha aa raha hai (bundled model/runtime ke steps README me).")
        tk.Label(f, text="Aapke data se jawab — " + status, bg=NAVY, fg=CYAN).pack(anchor="w", padx=14)
        self.ai_log = tk.Text(f, height=18, bg=RAISED, fg=IVORY, wrap="word",
                              font=("Segoe UI", 11))
        self.ai_log.pack(fill="both", expand=True, padx=14, pady=8)
        self.ai_log.insert("end", "Sahayak: Namaste! Aaj ki sale, stock, kisi graahak ka udhaar, "
                                  "kisi gaadi ka record, ya is mahine ka GST — jo puchhna hai puchho.\n\n")
        self.ai_log.configure(state="disabled")
        chips = tk.Frame(f, bg=NAVY)
        chips.pack(fill="x", padx=14)
        for q in ["Aaj ki sale kitni hai?", "Kam stock kya hai?", "Udhaar wale log",
                  "Is mahine GST kitna?", "Stock value kitni hai?",
                  "Tez bikne wale parts"]:
            tk.Button(chips, text=q, command=lambda t=q: self.do_ask(t)).pack(side="left", padx=3, pady=2)
        row = tk.Frame(f, bg=NAVY)
        row.pack(fill="x", padx=14, pady=8)
        self.ai_input = tk.StringVar()
        entry = tk.Entry(row, textvariable=self.ai_input, font=("Segoe UI", 12))
        entry.pack(side="left", fill="x", expand=True)
        entry.bind("<Return>", lambda e: self.do_ask())
        tk.Button(row, text="Bhejo", bg=GREEN, fg=INK, font=("Segoe UI", 11, "bold"),
                  command=self.do_ask).pack(side="left", padx=6)
        tk.Button(row, text="AI action history", command=self.show_ai_history).pack(
            side="left", padx=6)
        tk.Label(f, text='Stock badlav ke liye likho: "stock badhao <part> <quantity>" — '
                         'pushti ke bina kuch nahi badlega.',
                 bg=NAVY, fg=MIST).pack(anchor="w", padx=14, pady=(0, 8))

    def _ai_log_line(self, text):
        self.ai_log.configure(state="normal")
        self.ai_log.insert("end", text)
        self.ai_log.see("end")
        self.ai_log.configure(state="disabled")

    def _ai_action_command(self, q):
        """Saaf stock-badlav command pehchano. (tool, args) ya clarification
        string ya None. Yahan kuch execute nahi hota — sirf taiyaari hoti hai."""
        low = q.lower()
        if "customer return" in low or "graahak return" in low or "grahak return" in low:
            tool = "record_customer_return"
        elif "supplier return" in low or "supplier ko wapas" in low:
            tool = "record_supplier_return"
        elif "damaged" in low or "kharab stock" in low or "toota stock" in low:
            tool = "record_damaged"
        elif ("stock badhao" in low or "stock add" in low or
              "quantity badhao" in low or "add stock" in low):
            tool = "adjust_stock_up"
        elif ("stock ghatao" in low or "stock kam karo" in low or
              "quantity ghatao" in low or "reduce stock" in low):
            tool = "adjust_stock_down"
        else:
            return None
        mentioned = []
        for part in db.list_parts(self.conn):
            name = (part.get("name") or "").strip()
            number = (part.get("part_number") or "").strip()
            barcode = (part.get("barcode") or "").strip()
            if ((name and name.lower() in low) or
                    (number and number.lower() in low) or
                    (barcode and barcode.lower() in low)):
                mentioned.append(part)
        if not mentioned:
            return ('Kaunsa part? Naam ya part number saaf likho, jaise: '
                    '"stock badhao Brake Pad 5". Abhi kuch badla nahi hai.')
        if len(mentioned) > 1:
            return ("Ek se zyada part mile: " +
                    "; ".join(p["name"] for p in mentioned) +
                    ". Ek part saaf likho. Abhi kuch badla nahi hai.")
        part = mentioned[0]
        numbers = [int(n) for n in re.findall(r"(?<!\d)(\d+)(?!\d)", q)
                   if int(n) > 0]
        if not numbers:
            return (f"{part['name']} ki kitni quantity? Number bhi likho. "
                    "Abhi kuch badla nahi hai.")
        qty = numbers[-1]
        reason = f"AI sahayak command: {q[:160]}"
        if tool == "adjust_stock_up":
            return ("adjust_stock", {"part_id": part["remote_id"], "delta": qty,
                                     "reason": reason})
        if tool == "adjust_stock_down":
            return ("adjust_stock", {"part_id": part["remote_id"], "delta": -qty,
                                     "reason": reason})
        return (tool, {"part_id": part["remote_id"], "quantity": qty,
                       "reason": reason})

    def do_ask(self, preset=None):
        q = (preset or self.ai_input.get()).strip()
        if not q:
            return
        self.ai_input.set("")
        command = self._ai_action_command(q)
        if isinstance(command, str):
            self._ai_log_line(f"Tum: {q}\nSahayak: {command}\n\n")
            return
        if command is not None:
            tool, args = command
            prepared = self.assistant.prepare_action(tool, args)
            if not prepared.get("ok"):
                self._ai_log_line(
                    f"Tum: {q}\nSahayak: Action taiyaar nahi hua: "
                    f"{prepared.get('error', 'jaankari saaf nahi hai')}. "
                    "Kuch badla nahi hai.\n\n")
                return
            summary = prepared.get("summary", "")
            self._ai_log_line(
                f"Tum: {q}\nSahayak: Taiyaar hai, par abhi kuch badla nahi hai: "
                f"{summary}\n")
            confirmed = messagebox.askokcancel(
                "Pushti chahiye",
                f"{summary}\n\nPushti karne par hi ye badlav hoga. "
                "Cancel = kuch nahi badlega.")
            if confirmed:
                result = self.assistant.confirm_action(
                    prepared["prepared_action_id"], confirmed=True)
                if result.get("ok") and result.get("executed"):
                    self._ai_log_line(f"Sahayak: Ho gaya: {summary}\n\n")
                    self.refresh_parts()
                    self.refresh_dashboard()
                else:
                    self._ai_log_line(
                        "Sahayak: Nahi hua: " +
                        str(result.get("error", "kuch gadbad ho gayi")) + "\n\n")
            else:
                self.assistant.reject_action(prepared["prepared_action_id"])
                self._ai_log_line("Sahayak: Radd kar diya — kuch badla nahi hai.\n\n")
            return
        text, _from_model = self.assistant.ask(q)
        self._ai_log_line(f"Tum: {q}\nSahayak: {text}\n\n")

    def show_ai_history(self):
        try:
            logs = db.list_ai_audit_logs(self.conn, limit=30)
        except Exception as exc:
            messagebox.showerror("AI history", str(exc))
            return
        if not logs:
            self._ai_log_line("Sahayak: Abhi koi AI action history nahi hai.\n\n")
            return
        lines = ["Sahayak: AI action history (haal ke 30):"]
        for log in logs:
            when = int(log.get("created_at") or 0)
            date = (datetime.fromtimestamp(when / 1000).strftime("%d %b %I:%M %p")
                    if when else "—")
            lines.append(
                f"• {date} {log.get('action')} {log.get('status')} — "
                f"{log.get('summary')}")
        self._ai_log_line("\n".join(lines) + "\n\n")

    # ---------------- Settings: profile + login/sync ----------------

    def _build_settings(self, f):
        tk.Label(f, text="Dukaan ki Profile (bill par print hoti hai)", bg=NAVY, fg=IVORY,
                 font=("Segoe UI", 13, "bold")).pack(anchor="w", padx=14, pady=(12, 4))
        form = tk.Frame(f, bg=NAVY)
        form.pack(fill="x", padx=14)
        self.profile_vars = {}
        for i, (key, label) in enumerate([
            ("shop_name", "Dukaan ka naam"), ("owner_name", "Malik ka naam"),
            ("phone", "Dukaan ka phone"), ("gstin", "GSTIN"), ("address", "Pata"),
        ]):
            tk.Label(form, text=label + ":", bg=NAVY, fg=MIST).grid(row=i, column=0, sticky="e", pady=3)
            var = tk.StringVar()
            tk.Entry(form, textvariable=var, width=44).grid(row=i, column=1, padx=6, pady=3, sticky="w")
            self.profile_vars[key] = var
        tk.Button(form, text="Profile save karo", bg=GREEN, fg=INK,
                  font=("Segoe UI", 11, "bold"),
                  command=self.do_save_profile).grid(row=5, column=1, sticky="w", pady=8)

        tk.Label(f, text="Login + Sync (wahi email jo phone par hai)", bg=NAVY, fg=IVORY,
                 font=("Segoe UI", 13, "bold")).pack(anchor="w", padx=14, pady=(16, 4))
        bar = tk.Frame(f, bg=NAVY)
        bar.pack(fill="x", padx=14)
        tk.Label(bar, text="Email", bg=NAVY, fg=MIST).pack(side="left")
        self.email_var = tk.StringVar(value=db.get_meta(self.conn, "email", "") or "")
        tk.Entry(bar, textvariable=self.email_var, width=26).pack(side="left", padx=4)
        tk.Label(bar, text="Password", bg=NAVY, fg=MIST).pack(side="left")
        self.password_var = tk.StringVar()
        tk.Entry(bar, textvariable=self.password_var, width=14, show="*").pack(side="left", padx=4)
        tk.Button(bar, text="Login", command=self.do_login).pack(side="left", padx=2)
        tk.Button(bar, text="Sign-up", command=self.do_signup).pack(side="left", padx=2)
        tk.Button(bar, text="Sync karo", command=self.do_sync).pack(side="left", padx=(10, 2))
        self.status_var = tk.StringVar(value=self._initial_status())
        tk.Label(f, textvariable=self.status_var, bg=NAVY, fg=MIST).pack(anchor="w", padx=14, pady=6)
        tk.Label(f, text="Sunlight mode desktop par nahi hai (wo phone ke liye hai). "
                         "Theme hamesha dark navy + neon green rehti hai.",
                 bg=NAVY, fg=MIST).pack(anchor="w", padx=14, pady=4)

    def do_save_profile(self):
        profile = {key: var.get().strip() for key, var in self.profile_vars.items()}
        if not profile["shop_name"]:
            messagebox.showwarning("Naam chahiye", "Dukaan ka naam lazmi hai.")
            return
        db.save_profile(self.conn, profile)
        messagebox.showinfo("Save ho gaya", "Profile save ho gayi — ab bill par yahi naam/GSTIN chhapega.")
        self.refresh_all()

    def refresh_settings(self):
        if not hasattr(self, "profile_vars"):
            return
        profile = db.get_profile(self.conn)
        for key, var in self.profile_vars.items():
            var.set(profile[key] or "")

    def do_login(self):
        try:
            sync_mod.sign_in(self.conn, self.email_var.get(), self.password_var.get())
            self.status_var.set(f"Login: {self.email_var.get()}")
            self.sidebar_status.set(f"Login: {self.email_var.get()}")
        except Exception as e:  # noqa: BLE001
            messagebox.showerror("Login fail", str(e))

    def do_signup(self):
        try:
            sync_mod.sign_up(self.conn, self.email_var.get(), self.password_var.get())
            self.status_var.set(f"Account ban gaya: {self.email_var.get()}")
            self.sidebar_status.set(f"Login: {self.email_var.get()}")
        except Exception as e:  # noqa: BLE001
            messagebox.showerror("Sign-up fail", str(e))

    def do_sync(self):
        try:
            pushed, pulled = sync_mod.sync_all(self.conn)
            self.status_var.set(f"Sync ho gaya — {pushed} bheje, {pulled} aaye")
            self.refresh_all()
        except Exception as e:  # noqa: BLE001
            messagebox.showerror("Sync fail", str(e))

    # ---------------- refresh all ----------------

    def refresh_all(self):
        self.refresh_dashboard()
        self.refresh_parts()
        self.refresh_stockin()
        self.refresh_bill()
        self.refresh_customers()
        self.refresh_vehicles()
        self.refresh_report()
        self.refresh_settings()


def main():
    app = DukanApp()
    app.mainloop()


if __name__ == "__main__":
    main()

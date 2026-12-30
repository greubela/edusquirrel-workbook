"""Generates the call stack slides in section 1 of the monks workbook (German and English).

Example: sortieren("7294") with the monks' selection sort; every frame is one monk.
Slides 1-5 show the calls (the stack grows), slides 6-10 the returns (the stack shrinks); the caption of each
slide in the language maps names the step. The ten slides must match `CallStackSlides` in `CreateMonksWorkbook` and the
language-map keys `callStackImage01` to `callStackImage10`.
Usage: python3 tools/dev/monks-callstack-figure.py resources/workbookresources/monks/callstack
"""
import sys
from html import escape

W, H = 520, 345
# Rendered size of a slide; the drawing itself keeps the W x H coordinates of the viewBox.
DISPLAY_W, DISPLAY_H = 680, 451
PANEL = 196
X0 = 10
FRAME_W, FRAME_H, SLOT = 182, 52, 56
MONO = "ui-monospace, SFMono-Regular, Menlo, Consolas, 'Liberation Mono', monospace"
SANS = "system-ui, -apple-system, 'Segoe UI', Roboto, Arial, sans-serif"

C = {
    "bg": "#ffffff", "ink": "#1f2937", "muted": "#5b6472", "wall": "#4b5563",
    "frame": "#eef1f5", "frame_stroke": "#7b8796",
    "active": "#dbeafe", "active_stroke": "#2563eb",
    "base": "#fef3c7", "base_stroke": "#b45309",
    "ret": "#15803d",
}

TEXT = {
    "de": {
        "call": 'sortieren("{}")', "var": "groesste = '{}'", "ret_empty": 'return ""',
        "monk": ["1. Mönch", "2. Mönch", "3. Mönch", "4. Mönch"], "traveller": "Reisender",
        "result": "Ergebnis", "result_sub": "des ersten Aufrufs",
        "legend": [["aktiver Aufruf", "(oberster Rahmen)"], ["Abbruchbedingung:", "leeres Tablett"],
                   ["wartender Aufruf: behält", "seine Karte groesste"], ["Rückgabewert"]],
    },
    "en": {
        "call": 'sort("{}")', "var": "largest = '{}'", "ret_empty": 'return ""',
        "monk": ["Monk 1", "Monk 2", "Monk 3", "Monk 4"], "traveller": "Traveller",
        "result": "Result", "result_sub": "of the first call",
        "legend": [["active call", "(top frame)"], ["base case:", "empty tray"],
                   ["waiting call: keeps", "its card largest"], ["return value"]],
    },
}

# (cards, largest) per monk; the fifth call gets the empty tray.
CALLS = [("7294", "9"), ("724", "7"), ("24", "4"), ("2", "2")]
# Value handed back to monk k and the value monk k returns.
RETURNS = [('""', '"2"'), ('"2"', '"42"'), ('"42"', '"742"'), ('"742"', '"9742"')]


def t(x, y, s, size=14, family=SANS, fill=None, weight="normal", anchor="start"):
    return (f'<text x="{x}" y="{y}" font-family="{family}" font-size="{size}" font-weight="{weight}" '
            f'fill="{fill or C["ink"]}" text-anchor="{anchor}">{escape(s)}</text>')


def bucket(x, top, bottom):
    l, r = x + 3, x + PANEL - 3
    return (f'<path d="M {l} {top} L {l} {bottom} L {r} {bottom} L {r} {top}" fill="none" '
            f'stroke="{C["wall"]}" stroke-width="3" stroke-linejoin="round"/>')


def frame(x, bottom, slot, line1, line2, tag, kind):
    fx, fy = x + 7, bottom - 6 - (slot + 1) * SLOT
    fill, stroke = {"wait": (C["frame"], C["frame_stroke"]), "active": (C["active"], C["active_stroke"]),
                    "base": (C["base"], C["base_stroke"])}[kind]
    out = [f'<rect x="{fx}" y="{fy}" width="{FRAME_W}" height="{FRAME_H}" rx="6" fill="{fill}" stroke="{stroke}" '
           f'stroke-width="{2.5 if kind != "wait" else 1.5}"/>',
           t(fx + 8, fy + 21, line1, 14, MONO, weight="bold"),
           t(fx + 8, fy + 42, line2, 13.5, MONO, fill=C["ret"] if "→" in line2 else None)]
    if tag:
        out.append(t(fx + FRAME_W - 8, fy + 42, tag, 11, SANS, fill=C["muted"], anchor="end"))
    return out, fy


def slide(lang, step):
    """Step 0-4: the k-th call puts its frame on the stack; step 5-9: the stack hands its results back down."""
    L = TEXT[lang]
    out = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" width="{DISPLAY_W}" height="{DISPLAY_H}" role="img">',
           f'<rect x="0" y="0" width="{W}" height="{H}" rx="14" fill="{C["bg"]}"/>',
           '<defs><marker id="arrow" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" '
           f'orient="auto-start-reverse"><path d="M 0 0 L 10 5 L 0 10 z" fill="{C["ret"]}"/></marker></defs>']

    def wait_frame(x, bottom, k):
        cards, largest = CALLS[k]
        return frame(x, bottom, k, L["call"].format(cards), L["var"].format(largest), L["monk"][k], "wait")[0]

    x, top, bottom = X0, 20, 330
    out.append(bucket(x, top, bottom))
    if step < 5:
        for j in range(step):
            out += wait_frame(x, bottom, j)
        if step < 4:
            cards, largest = CALLS[step]
            out += frame(x, bottom, step, L["call"].format(cards), L["var"].format(largest), L["monk"][step], "active")[0]
        else:
            out += frame(x, bottom, step, L["call"].format(""), L["ret_empty"], L["traveller"], "base")[0]
    else:
        m = step - 5
        receiver = 3 - m
        for j in range(max(receiver, 0)):
            out += wait_frame(x, bottom, j)
        if m < 4:
            received, returned = RETURNS[m]
            largest = CALLS[receiver][1]
            parts, fy = frame(x, bottom, receiver, L["call"].format(CALLS[receiver][0]),
                              f"'{largest}' + {received} → {returned}", None, "active")
            out += parts
            ax = x + 40
            out.append(f'<line x1="{ax}" y1="{fy - 40}" x2="{ax}" y2="{fy - 4}" stroke="{C["ret"]}" stroke-width="2.5" '
                       'marker-end="url(#arrow)"/>')
            out.append(t(ax + 10, fy - 16, received, 15, MONO, fill=C["ret"], weight="bold"))
        else:
            cy = (top + bottom) / 2
            out.append(t(x + PANEL / 2, cy - 22, L["result"], 15, anchor="middle", weight="bold"))
            out.append(t(x + PANEL / 2, cy - 4, L["result_sub"], 12.5, anchor="middle", fill=C["muted"]))
            out.append(t(x + PANEL / 2, cy + 30, '"9742"', 26, MONO, fill=C["ret"], weight="bold", anchor="middle"))

    # Legend, right of the stack: every slide explains its colours.
    lx, ly = X0 + PANEL + 30, 70
    swatches = [(C["active"], C["active_stroke"]), (C["base"], C["base_stroke"]), (C["frame"], C["frame_stroke"])]
    for i, label in enumerate(L["legend"]):
        py = ly + i * 64
        if i < 3:
            fill, stroke = swatches[i]
            out.append(f'<rect x="{lx}" y="{py - 15}" width="34" height="20" rx="4" fill="{fill}" stroke="{stroke}" stroke-width="2"/>')
        else:
            out.append(f'<line x1="{lx}" y1="{py - 5}" x2="{lx + 34}" y2="{py - 5}" stroke="{C["ret"]}" stroke-width="2.5" '
                       'marker-end="url(#arrow)"/>')
        for n, line in enumerate(label):
            out.append(t(lx + 44, py + n * 19, line, 14))

    out.append("</svg>")
    return "\n".join(out) + "\n"


if __name__ == "__main__":
    target = sys.argv[1]
    for lang in ("de", "en"):
        for step in range(10):
            with open(f"{target}/callstack-{lang}-{step + 1:02d}.svg", "w", encoding="utf-8") as f:
                f.write(slide(lang, step))

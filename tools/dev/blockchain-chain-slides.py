"""Generates the chain slides in section 5 of the blockchain workbook (German, English and Danish).

The slideshow builds the source's figure of four linked blocks step by step: block #00 and its fields, its hash,
then one block after the other with the link from each hash to the next block's previous hash, and finally the whole
chain. Hashes and nonces are mined like in the simulator, so a learner who enters a block's
transactions (one per line) gets the same values there. The five slides must match `ChainSlides` in
`CreateBlockchainWorkbook` and the language-map keys `chainSlide01` to `chainSlide05`, whose captions name each step.
Usage: python3 tools/dev/blockchain-chain-slides.py resources/workbookresources/bitcoin/chain
"""
import hashlib
import sys
import textwrap
from html import escape

W, H = 730, 486
BLOCK_W = 236
POS = [(14, 14), (480, 14), (14, 254), (480, 254)]
ROWS = [("head", 34), ("prev", 44), ("nonce", 30), ("data", 78), ("hash", 30)]
MONO = "ui-monospace, SFMono-Regular, Menlo, Consolas, 'Liberation Mono', monospace"
SANS = "system-ui, -apple-system, 'Segoe UI', Roboto, Arial, sans-serif"

C = {
    "bg": "#ffffff", "ink": "#1f2937", "head": "#2c3e50", "grid": "#cfd6dd",
    "prev": "#fdebd3", "prev_ink": "#c2410c", "nonce": "#e6f2ef", "label": "#1f8a7d", "data": "#ffffff", "hash": "#8ccfea",
    "link": "#1d5f7f", "note": "#eef7f5", "note_stroke": "#1f8a7d", "mark": "#e11d48",
}

ZEROS = 4
SHOWN_HEX = 20

TEXT = {
    "de": {
        "block": "Block #{:02d}", "prev": "Vorgänger-Hash:", "nonce": "Nonce", "data": "Daten", "hash": "Hash",
        "tx": [["#00: Krümelmonster, Elmo, Oskar und Bert bekommen je 10 HP", "#01: Von Krümelmonster an Elmo: 4 HP"],
               ["#02: Von Elmo an Oskar: 6 HP", "#03: Von Oskar an Bert: 2 HP"],
               ["#04: Von Krümelmonster an Bert: 5 HP", "#05: Von Krümelmonster an Oskar: 1 HP"],
               ["#06: Von Bert an Elmo: 12 HP"]],
        "notePrev": ("Vorgänger-Hash", ["Der Hash des vorherigen Blocks."]),
        "noteNonce": ("Nonce", ["Eine Zahl, die wir später genauer betrachten."]),
        "noteData": ("Daten", ["Die Transaktionen (höchstens zwei pro Block)."]),
        "noteHash": ("Hash", ["Der gesamte Block (Vorgänger-Hash, Nonce", "und Daten) wird mit SHA-256 gehasht."]),
        "noteLink": ("Verbindung", ["Dieser Hashwert wird im", "nachfolgenden Block als", "Vorgänger-Hash eingetragen."]),
        "noteMore": ("Und so weiter", ["Jeder Block trägt den Hash seines Vorgängers ein."]),
    },
    "en": {
        "block": "Block #{:02d}", "prev": "Previous hash:", "nonce": "Nonce", "data": "Data", "hash": "Hash",
        "tx": [["#00: Krümelmonster, Elmo, Oskar and Bert each get 10 HP", "#01: From Krümelmonster to Elmo: 4 HP"],
               ["#02: From Elmo to Oskar: 6 HP", "#03: From Oskar to Bert: 2 HP"],
               ["#04: From Krümelmonster to Bert: 5 HP", "#05: From Krümelmonster to Oskar: 1 HP"],
               ["#06: From Bert to Elmo: 12 HP"]],
        "notePrev": ("Previous hash", ["The hash of the previous block."]),
        "noteNonce": ("Nonce", ["A number that we will look at more closely later."]),
        "noteData": ("Data", ["The transactions (at most two per block)."]),
        "noteHash": ("Hash", ["The whole block (previous hash, nonce", "and data) is hashed with SHA-256."]),
        "noteLink": ("Link", ["This hash value is entered", "in the following block as", "its previous hash."]),
        "noteMore": ("And so on", ["Every block enters the hash of its predecessor."]),
    },
    "dk": {
        "block": "Blok #{:02d}", "prev": "Forrige hash:", "nonce": "Nonce", "data": "Data", "hash": "Hash",
        "tx": [["#00: Krümelmonster, Elmo, Oskar og Bert får hver 10 HP", "#01: Fra Krümelmonster til Elmo: 4 HP"],
               ["#02: Fra Elmo til Oskar: 6 HP", "#03: Fra Oskar til Bert: 2 HP"],
               ["#04: Fra Krümelmonster til Bert: 5 HP", "#05: Fra Krümelmonster til Oskar: 1 HP"],
               ["#06: Fra Bert til Elmo: 12 HP"]],
        "notePrev": ("Forrige hash", ["Hashen af den forrige blok."]),
        "noteNonce": ("Nonce", ["Et tal, som vi ser nærmere på senere."]),
        "noteData": ("Data", ["Transaktionerne (højst to pr. blok)."]),
        "noteHash": ("Hash", ["Hele blokken (forrige hash, nonce og", "data) hashes med SHA-256."]),
        "noteLink": ("Forbindelse", ["Denne hashværdi skrives", "ind i den efterfølgende", "blok som forrige hash."]),
        "noteMore": ("Og så videre", ["Hver blok indeholder hashen af sin forgænger."]),
    },
}


def block_hash(index, previous, nonce, data):
    """The simulator's hash of a block, repeated from `TeachingBlock.hash` so that a learner gets the same values there."""
    payload = data.encode("utf-8")
    header = f"edusquirrel-teaching-block-v1\n{index}\n{previous}\n{nonce}\n{len(payload)}\n".encode("utf-8")
    return hashlib.sha256(header + payload).hexdigest()


def mine(L):
    """Each block's previous hash, nonce and hash, mined like the simulator from nonce 0 to `ZEROS` leading zeros.
    A block's data is its transactions, one per line, as a learner would enter them in the simulator."""
    chain, previous = [], "0" * 64
    for index, transactions in enumerate(L["tx"]):
        data = "\n".join(transactions)
        nonce = 0
        while not block_hash(index, previous, nonce, data).startswith("0" * ZEROS):
            nonce += 1
        digest = block_hash(index, previous, nonce, data)
        chain.append({"prev": previous, "nonce": nonce, "hash": digest})
        previous = digest
    return chain


def short(digest):
    return digest[:SHOWN_HEX] + "…"


def t(x, y, s, size=13, family=SANS, fill=None, weight="normal", anchor="start"):
    return (f'<text x="{x}" y="{y}" font-family="{family}" font-size="{size}" font-weight="{weight}" '
            f'fill="{fill or C["ink"]}" text-anchor="{anchor}">{escape(s)}</text>')


def row_top(name):
    """The offset of row `name` from the top of its block."""
    top = 0
    for row, height in ROWS:
        if row == name:
            return top
        top += height
    raise ValueError(name)


BLOCK_H = sum(h for _, h in ROWS)


def block(L, i, marked=(), faded=False):
    """Block `i` at its place in the chain; `marked` rows get a red frame, a `faded` block steps back."""
    x, y = POS[i]
    out = [f'<g transform="translate({x},{y})"{" opacity=\"0.35\"" if faded else ""}>']
    fills = {"head": C["head"], "prev": C["prev"], "nonce": C["nonce"], "data": C["data"], "hash": C["hash"]}
    for name, height in ROWS:
        out.append(f'<rect y="{row_top(name)}" width="{BLOCK_W}" height="{height}" fill="{fills[name]}" '
                   f'stroke="{C["grid"]}" stroke-width="1"/>')
    out.append(t(BLOCK_W / 2, 23, L["block"].format(i), 17, fill="#ffffff", weight="bold", anchor="middle"))
    top = row_top("prev")
    out.append(t(8, top + 17, L["prev"], 13, fill=C["prev_ink"], weight="bold"))
    out.append(t(8, top + 35, short(L["chain"][i]["prev"]), 12, MONO, fill=C["prev_ink"]))
    top = row_top("nonce")
    out.append(t(8, top + 20, L["nonce"], 13, fill=C["label"], weight="bold"))
    out.append(t(64, top + 20, str(L["chain"][i]["nonce"]), 13))
    top = row_top("data")
    out.append(t(8, top + 18, L["data"], 13, fill=C["label"], weight="bold"))
    lines = [line for transaction in L["tx"][i] for line in textwrap.wrap(transaction, 31, subsequent_indent="")]
    for n, line in enumerate(lines):
        out.append(t(56, top + 17 + n * 15, line, 10.5))
    top = row_top("hash")
    out.append(t(8, top + 20, L["hash"], 13, weight="bold"))
    out.append(t(56, top + 20, short(L["chain"][i]["hash"]), 11, MONO))
    for name in marked:
        height = dict(ROWS)[name]
        out.append(f'<rect x="1.5" y="{row_top(name) + 1.5}" width="{BLOCK_W - 3}" height="{height - 3}" fill="none" '
                   f'stroke="{C["mark"]}" stroke-width="3"/>')
    out.append("</g>")
    return out


def note(x, y, width, title_lines):
    title, lines = title_lines
    height = 30 + len(lines) * 17
    out = [f'<rect x="{x}" y="{y}" width="{width}" height="{height}" rx="6" fill="{C["note"]}" '
           f'stroke="{C["note_stroke"]}" stroke-width="1.5"/>',
           t(x + 10, y + 19, title, 13.5, weight="bold")]
    out += [t(x + 10, y + 38 + n * 17, line, 13) for n, line in enumerate(lines)]
    return out


def pointer(row, nx, ny):
    """A dashed line from `row` of block #00 to a note whose left edge is at (`nx`, `ny`)."""
    x, y = POS[0]
    ry = y + row_top(row) + dict(ROWS)[row] / 2
    return [f'<line x1="{x + BLOCK_W}" y1="{ry}" x2="{nx}" y2="{ny}" stroke="{C["note_stroke"]}" stroke-width="1.3" '
            'stroke-dasharray="4 3"/>']


def link(i):
    """The arrow from the hash of block `i` to the previous hash of block `i + 1`."""
    (x0, y0), (x1, y1) = POS[i], POS[i + 1]
    hy = y0 + row_top("hash") + dict(ROWS)["hash"] / 2
    py = y1 + row_top("prev") + dict(ROWS)["prev"] / 2
    if x1 > x0:
        mid = x1 - 22
        d = f"M {x0 + BLOCK_W} {hy} H {mid} V {py} H {x1 - 2}"
    else:
        bottom = y0 + BLOCK_H
        gap = (bottom + y1) / 2
        d = f"M {x0 + BLOCK_W / 2} {bottom} V {gap} H {x1 + BLOCK_W + 120} V {py} H {x1 + BLOCK_W + 2}"
    return [f'<path d="{d}" fill="none" stroke="{C["link"]}" stroke-width="2.5" marker-end="url(#arrow)"/>']


def brace():
    """The curly bracket that takes in the whole of block #00."""
    x, y = POS[0]
    top, bottom = y + row_top("prev") + 4, y + BLOCK_H - 4
    mid = (top + bottom) / 2
    bx = x + BLOCK_W + 6
    d = (f"M {bx} {top} q 12 0 12 12 V {mid - 10} q 0 10 10 10 q -10 0 -10 10 V {bottom - 12} "
         f"q 0 12 -12 12")
    return [f'<path d="{d}" fill="none" stroke="{C["note_stroke"]}" stroke-width="3"/>']


def slide(lang, step):
    """Step 0: block #00 and its fields; 1: its hash; 2-3: the next block and its link; 4: the whole chain."""
    L = {**TEXT[lang], "chain": CHAINS[lang]}
    out = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" width="{W}" height="{H}" role="img">',
           f'<rect x="0" y="0" width="{W}" height="{H}" rx="14" fill="{C["bg"]}"/>',
           '<defs><marker id="arrow" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="5" markerHeight="5" '
           f'orient="auto-start-reverse"><path d="M 0 0 L 10 5 L 0 10 z" fill="{C["link"]}"/></marker></defs>']
    nx = POS[0][0] + BLOCK_W + 60
    if step == 0:
        out += block(L, 0)
        for row, key, ny in [("prev", "notePrev", 14), ("nonce", "noteNonce", 82), ("data", "noteData", 150)]:
            out += pointer(row, nx, ny + 23)
            out += note(nx, ny, 340, L[key])
    elif step == 1:
        out += block(L, 0, marked=("hash",))
        out += brace()
        out += note(nx, 80, 340, L["noteHash"])
    elif step == 2:
        out += link(0)
        out += block(L, 0, marked=("hash",))
        out += block(L, 1, marked=("prev",))
        out += note(POS[0][0] + BLOCK_W + 30, POS[0][1] + BLOCK_H + 24, 230, L["noteLink"])
    elif step == 3:
        out += link(0) + link(1)
        out += block(L, 0, faded=True)
        out += block(L, 1, marked=("hash",))
        out += block(L, 2, marked=("prev",))
        out += note(POS[3][0] - 140, POS[3][1] + 140, 376, L["noteMore"])
    else:
        out += link(0) + link(1) + link(2)
        for i in range(4):
            out += block(L, i)
    out.append("</svg>")
    return "\n".join(out) + "\n"


if __name__ == "__main__":
    target = sys.argv[1]
    CHAINS = {lang: mine(TEXT[lang]) for lang in TEXT}
    for lang in TEXT:
        for step in range(5):
            with open(f"{target}/chain-{lang}-{step + 1:02d}.svg", "w", encoding="utf-8") as f:
                f.write(slide(lang, step))

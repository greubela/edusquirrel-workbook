"""Generates the pictures of the JPP workbook's slideshows.

The pictures hold numbers and signs only, so every language shows the same ones; the captions in the language maps
(`listsSortBeforeSlide1`, `rpnIntroSlide1`, `lifeIntroSlide1`, ...) say what happens. Each sequence is calculated here,
so a changed example keeps matching pictures; its number of slides must match the `slides` of
`CreateJppWorkbook`. The pictures of a book's ISBN and of an identity card (`isbn.svg`, `card.svg`) are photos marked
by hand.
Usage: python3 tools/dev/jpp-slides.py resources/workbookresources/jpp
"""
import sys
from pathlib import Path

SANS = "system-ui, -apple-system, 'Segoe UI', Roboto, Arial, sans-serif"
MONO = "ui-monospace, SFMono-Regular, Menlo, Consolas, 'Liberation Mono', monospace"
INK, LINE, PAPER = "#1f2937", "#9aa1ad", "#ffffff"
ACTIVE, COUNTED, SWAPPED, DONE, SET_DEAD = "#2424d6", "#d3d3f8", "#6b7280", "#2e7d4f", "#b91c1c"


def svg(width, height, parts):
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {width} {height}" width="{width}" height="{height}" role="img">\n'
            f'<defs><marker id="arrow" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="5" markerHeight="5" orient="auto-start-reverse">'
            f'<path d="M 0 0 L 10 5 L 0 10 z" fill="{ACTIVE}"/></marker></defs>\n' + "\n".join(parts) + "\n</svg>\n")


def box(x, y, width, height, fill=PAPER, stroke=LINE, radius=6):
    return f'<rect x="{x}" y="{y}" width="{width}" height="{height}" rx="{radius}" fill="{fill}" stroke="{stroke}" stroke-width="2"/>'


def text(x, y, content, size=30, fill=INK, font=SANS, weight="normal", anchor="middle"):
    return (f'<text x="{x}" y="{y}" font-family="{font}" font-size="{size}" font-weight="{weight}" fill="{fill}" '
            f'text-anchor="{anchor}" xml:space="preserve">{content}</text>')


def cell(x, y, width, height, content, colour=None):
    """A box with `content`, filled with `colour` if it stands out."""
    return [box(x, y, width, height, colour or PAPER, colour or LINE),
            text(x + width / 2, y + height / 2 + 11, content, fill=PAPER if colour else INK, weight="bold" if colour else "normal")]


def sorting(values):
    """The unsorted list, per pass one slide with the largest number and one after swapping it to its place
    (the number swapped with it in grey), and the sorted list.
    """
    size, gap, left, top = 76, 14, 30, 24

    def row(numbers, largest=None, done_from=None, swapped=None):
        parts = []
        for index, number in enumerate(numbers):
            colour = ACTIVE if index == largest else DONE if done_from is not None and index >= done_from else SWAPPED if index == swapped else None
            parts += cell(left + index * (size + gap), top, size, size, number, colour)
        return parts

    def swap(first, second):
        start, end = (left + index * (size + gap) + size / 2 for index in (first, second))
        bottom = top + size + 8
        return [f'<path d="M {start} {bottom} C {start} {bottom + 46}, {end} {bottom + 46}, {end} {bottom}" fill="none" '
                f'stroke="{ACTIVE}" stroke-width="3" marker-start="url(#arrow)" marker-end="url(#arrow)"/>']

    numbers = list(values)
    slides = [row(numbers)]
    for end in range(len(numbers) - 1, 0, -1):
        largest = numbers.index(max(numbers[:end + 1]))
        slides.append(row(numbers, largest, end + 1))
        numbers[largest], numbers[end] = numbers[end], numbers[largest]
        slides.append(row(numbers, done_from=end, swapped=largest) + (swap(largest, end) if largest != end else []))
    slides.append(row(numbers, done_from=0))
    return [svg(2 * left + len(values) * (size + gap) - gap, 160, slide) for slide in slides]


def calculating(inputs):
    """One slide per input: the input, what it calculates and the stack afterwards."""
    operators = {"+": lambda a, b: a + b, "*": lambda a, b: a * b}
    stack, slides = [], []
    for step, entered in enumerate(inputs):
        parts = []
        for index, token in enumerate(inputs):
            parts += cell(30 + index * 62, 30, 50, 50, token, ACTIVE if index == step else None)
        if entered in operators:
            second, first = stack.pop(), stack.pop()
            stack.append(operators[entered](first, second))
            sign = "·" if entered == "*" else entered
            parts.append(text(180, 160, f"{first} {sign} {second} = {stack[-1]}", size=26, fill=ACTIVE, weight="bold"))
        else:
            stack.append(int(entered))
        parts.append(f'<path d="M 400 30 V 226 H 540 V 30" fill="none" stroke="{INK}" stroke-width="4" stroke-linejoin="round"/>')
        for height, number in enumerate(stack):
            parts += cell(410, 162 - height * 62, 120, 54, number, ACTIVE if height == len(stack) - 1 else None)
        slides.append(svg(570, 250, parts))
    return slides


def generations(start, count):
    """The world `start`, then per generation one slide with every cell's living neighbours and what it is set to (a
    green number with a plus: alive, a red one with a cross: dead) and one with the new world.
    """
    size, rows, columns = 44, len(start), len(start[0])

    def neighbours(world, row, column):
        return sum(world[r][c] for r in range(max(0, row - 1), min(rows, row + 2))
                   for c in range(max(0, column - 1), min(columns, column + 2)) if (r, c) != (row, column))

    def picture(world, following=None):
        parts = []
        for row in range(rows):
            for column in range(columns):
                x, y, alive = 20 + column * size, 20 + row * size, world[row][column]
                fill = (ACTIVE if following is None else COUNTED) if alive else PAPER
                parts.append(f'<rect x="{x}" y="{y}" width="{size}" height="{size}" fill="{fill}" stroke="{LINE}" stroke-width="2"/>')
                if following is not None:
                    changes = following[row][column] != alive
                    colour = (SET_DEAD if alive else DONE) if changes else INK
                    parts.append(text(x + size / 2, y + 30, neighbours(world, row, column), size=24 if changes else 20, fill=colour, weight="bold" if changes else "normal"))
                    if changes:
                        sign = "M -4 -4 L 4 4 M 4 -4 L -4 4" if alive else "M -5 0 H 5 M 0 -5 V 5"
                        parts.append(f'<path d="{sign}" transform="translate({x + size - 8} {y + 9})" stroke="{colour}" stroke-width="2.5"/>')
        return svg(40 + columns * size, 40 + rows * size, parts)

    world = [[int(character) for character in row] for row in start]
    slides = [picture(world)]
    for generation in range(count):
        following = [[int(neighbours(world, r, c) == 3 or world[r][c] and neighbours(world, r, c) == 2) for c in range(columns)] for r in range(rows)]
        print(f"generation {generation + 1}: {sum(map(sum, following))} live, "
              f"{sum(following[r][c] > world[r][c] for r in range(rows) for c in range(columns))} set alive, "
              f"{sum(following[r][c] < world[r][c] for r in range(rows) for c in range(columns))} set dead")
        slides += [picture(world, following), picture(following)]
        world = following
    return slides


def main(target):
    for name, slides in {
        "sorting": sorting([5, 3, 7, 4]),
        "stack": calculating(["3", "4", "+", "5", "*"]),
        "life": generations(["0000000", "0000000", "0011100", "0001000", "0000000", "0000000"], 3),
    }.items():
        for number, slide in enumerate(slides, 1):
            (target / f"{name}-{number}.svg").write_text(slide, encoding="utf-8")


if __name__ == "__main__":
    main(Path(sys.argv[1]))

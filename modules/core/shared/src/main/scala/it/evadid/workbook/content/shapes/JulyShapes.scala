package it.evadid.workbook.content.shapes

import it.evadid.workbook.content.shapes.ShapeExercise.*
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice

/** The shapes of the days of July, in their order. */
private[content] object JulyShapes {
  val patterns: Seq[Choice] = Seq(
    measured("leaf-wreath", "leafWreath", 18)(n =>
      s"""|def leaf(size: float) -> None:
          |    circle(size, 90)
          |    left(90)
          |    circle(size, 90)
          |    left(90)
          |
          |
          |def main() -> None:
          |    leaves: int = $n
          |    for _ in range(leaves):
          |        penup()
          |        forward(4)
          |        pendown()
          |        circle(140, 360 / leaves / 2)
          |        right(45)
          |        leaf(30)
          |        left(45)
          |        circle(140, 360 / leaves / 2)
          |
          |
          |main()
          |""".stripMargin),
    measured("lissajous-figure-5-4", "lissajousFigure", 5, 4)((n, k) =>
      s"""|import math
          |
          |
          |def sine(degrees: float) -> float:
          |    x: float = (degrees % 360) * math.pi / 180
          |    if x > math.pi:
          |        x = x - 2 * math.pi
          |    term: float = x
          |    total: float = x
          |    for k in range(1, 12):
          |        term = -term * x * x / ((2 * k) * (2 * k + 1))
          |        total = total + term
          |    return total
          |
          |
          |def main() -> None:
          |    penup()
          |    for t in range(0, 361, 2):
          |        goto(150 * sine($n * t + 90), 150 * sine($k * t))
          |        pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("star-fractal", "starFractal", 2)(n =>
      s"""|def star(size: float, depth: int) -> None:
          |    for _ in range(5):
          |        forward(size)
          |        if depth > 0:
          |            right(36 + 180)
          |            star(size * 0.35, depth - 1)
          |            left(36 + 180)
          |        right(144)
          |
          |
          |def main() -> None:
          |    star(240, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("mystic-rose-21-points", "mysticRose", 21)(n =>
      s"""|def main() -> None:
          |    points: int = $n
          |    side: float = 60
          |    xs: list[float] = []
          |    ys: list[float] = []
          |    penup()
          |    for _ in range(points):
          |        xs.append(xcor())
          |        ys.append(ycor())
          |        forward(side)
          |        left(360 / points)
          |    for a in range(points):
          |        for b in range(a + 1, points):
          |            penup()
          |            goto(xs[a], ys[a])
          |            pendown()
          |            goto(xs[b], ys[b])
          |
          |
          |main()
          |""".stripMargin),
    measured("sunflower-137-3-degrees", "sunflower", 137.3)(n =>
      s"""|import math
          |
          |
          |def main() -> None:
          |    for i in range(1, 400):
          |        penup()
          |        home()
          |        setheading(i * $n)
          |        forward(7 * math.sqrt(i))
          |        pendown()
          |        circle(2 + i / 120)
          |
          |
          |main()
          |""".stripMargin),
    measured("sierpinski-arrowhead", "sierpinskiArrowhead", 6)(n =>
      s"""|def arrowhead(length: float, depth: int, turn: int) -> None:
          |    if depth == 0:
          |        forward(length)
          |    else:
          |        left(60 * turn)
          |        arrowhead(length / 2, depth - 1, -turn)
          |        right(60 * turn)
          |        arrowhead(length / 2, depth - 1, turn)
          |        right(60 * turn)
          |        arrowhead(length / 2, depth - 1, -turn)
          |        left(60 * turn)
          |
          |
          |def main() -> None:
          |    arrowhead(320, $n, 1)
          |
          |
          |main()
          |""".stripMargin),
    measured("star-polygon-18-5", "starPolygon", 18)(n =>
      s"""|def star(points: int, step: int, length: float) -> None:
          |    for _ in range(points):
          |        forward(length)
          |        right(360 * step / points)
          |
          |
          |def main() -> None:
          |    star($n, 5, 200)
          |
          |
          |main()
          |""".stripMargin),
    measured("times-table-factor-21", "timesTable", 21)(n =>
      s"""|def main() -> None:
          |    points: int = 120
          |    factor: int = $n
          |    xs: list[float] = []
          |    ys: list[float] = []
          |    penup()
          |    for _ in range(points):
          |        xs.append(xcor())
          |        ys.append(ycor())
          |        forward(8)
          |        left(360 / points)
          |    for i in range(points):
          |        j: int = i * factor % points
          |        penup()
          |        goto(xs[i], ys[i])
          |        pendown()
          |        goto(xs[j], ys[j])
          |
          |
          |main()
          |""".stripMargin),
    measured("square-koch-island", "squareKochIsland", 2)(n =>
      s"""|def minkowski(length: float, depth: int) -> None:
          |    if depth == 0:
          |        forward(length)
          |        return
          |    part: float = length / 4
          |    minkowski(part, depth - 1)
          |    left(90)
          |    minkowski(part, depth - 1)
          |    right(90)
          |    minkowski(part, depth - 1)
          |    right(90)
          |    minkowski(part, depth - 1)
          |    minkowski(part, depth - 1)
          |    left(90)
          |    minkowski(part, depth - 1)
          |    left(90)
          |    minkowski(part, depth - 1)
          |    right(90)
          |    minkowski(part, depth - 1)
          |
          |
          |def main() -> None:
          |    for _ in range(4):
          |        minkowski(256, $n)
          |        right(90)
          |
          |
          |main()
          |""".stripMargin),
    measured("argyle", "argyle", 60)(n =>
      s"""|def line(x1: float, y1: float, x2: float, y2: float) -> None:
          |    penup()
          |    goto(x1, y1)
          |    pendown()
          |    goto(x2, y2)
          |
          |
          |def dashes(x: float, y: float, heading: float, length: float) -> None:
          |    penup()
          |    goto(x, y)
          |    setheading(heading)
          |    for _ in range(int(length / 8)):
          |        pendown()
          |        forward(4)
          |        penup()
          |        forward(4)
          |
          |
          |def main() -> None:
          |    size: float = 300
          |    step: float = $n
          |    for k in range(-4, 5):
          |        c: float = k * step
          |        line(max(c, 0), max(-c, 0), min(size, size + c), min(size, size - c))
          |        line(max(0, c), min(size, size + c), min(size, size + c), max(0, c))
          |    for k in range(-4, 5):
          |        c: float = k * step + step / 2
          |        x0: float = max(c, 0)
          |        y0: float = max(-c, 0)
          |        dashes(x0, y0, 45, (size - abs(c)) * 1.41421)
          |        dashes(max(0, c), min(size, size + c), 315, (size - abs(c)) * 1.41421)
          |
          |
          |main()
          |""".stripMargin),
    measured("star-wreath-8-stars", "starWreath", 8)(n =>
      s"""|def star(length: float) -> None:
          |    for _ in range(5):
          |        forward(length)
          |        right(144)
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        star(70)
          |        penup()
          |        forward(70)
          |        pendown()
          |        right(45)
          |
          |
          |main()
          |""".stripMargin),
    measured("snail-frieze-short", "snailFrieze", 5)(n =>
      s"""|def snail(turns: int) -> None:
          |    radius: float = 3
          |    for _ in range(turns):
          |        circle(radius, 180)
          |        radius = radius + 3
          |
          |
          |def main() -> None:
          |    for i in range(6):
          |        penup()
          |        goto(i * 60, 0)
          |        setheading(90)
          |        pendown()
          |        snail($n)
          |
          |
          |main()
          |""".stripMargin),
    recreate("plus-tiling", "plusTiling",
      """|def plus(x: float, y: float, size: float) -> None:
         |    penup()
         |    goto(x, y)
         |    setheading(0)
         |    pendown()
         |    for _ in range(4):
         |        forward(size)
         |        left(90)
         |        forward(size)
         |        right(90)
         |        forward(size)
         |        left(90)
         |
         |
         |def main() -> None:
         |    size: float = 20
         |    for i in range(-4, 5):
         |        for j in range(-4, 5):
         |            x: float = (2 * i - j) * size
         |            y: float = (i + 2 * j) * size
         |            if abs(x) < 160 and abs(y) < 160:
         |                plus(x, y, size)
         |
         |
         |main()
         |""".stripMargin),
    measured("ice-crystal-60-degrees", "iceCrystal", 60)(n =>
      s"""|def twig(length: float) -> None:
          |    left($n)
          |    forward(length)
          |    backward(length)
          |    right(${2 * n})
          |    forward(length)
          |    backward(length)
          |    left($n)
          |
          |
          |def arm(length: float) -> None:
          |    for _ in range(3):
          |        forward(length / 3)
          |        twig(length / 4)
          |    forward(length / 4)
          |    backward(length + length / 4)
          |
          |
          |def main() -> None:
          |    for _ in range(6):
          |        arm(150)
          |        left(60)
          |
          |
          |main()
          |""".stripMargin),
    measured("epicycloid-wheel-10", "epicycloid", 9)(n =>
      s"""|import math
          |
          |
          |def sine(degrees: float) -> float:
          |    x: float = (degrees % 360) * math.pi / 180
          |    if x > math.pi:
          |        x = x - 2 * math.pi
          |    term: float = x
          |    total: float = x
          |    for k in range(1, 12):
          |        term = -term * x * x / ((2 * k) * (2 * k + 1))
          |        total = total + term
          |    return total
          |
          |
          |def cosine(degrees: float) -> float:
          |    return sine(degrees + 90)
          |
          |def main() -> None:
          |    big: float = 90
          |    small: float = big / $n
          |    penup()
          |    for t in range(0, 361, 2):
          |        x: float = (big + small) * cosine(t) - small * cosine((big + small) / small * t)
          |        y: float = (big + small) * sine(t) - small * sine((big + small) / small * t)
          |        goto(x, y)
          |        pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("levy-curve", "levyCurve", 10)(n =>
      s"""|def levy(length: float, depth: int) -> None:
          |    if depth == 0:
          |        forward(length)
          |    else:
          |        left(45)
          |        levy(length / 1.41421, depth - 1)
          |        right(90)
          |        levy(length / 1.41421, depth - 1)
          |        left(45)
          |
          |
          |def main() -> None:
          |    levy(200, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("gear", "gear", 16)(n =>
      s"""|def tooth(size: float) -> None:
          |    left(90)
          |    forward(size)
          |    right(90)
          |    forward(size)
          |    right(90)
          |    forward(size)
          |    left(90)
          |
          |
          |def main() -> None:
          |    teeth: int = $n
          |    for _ in range(teeth):
          |        tooth(20)
          |        forward(20)
          |        left(360 / teeth)
          |
          |
          |main()
          |""".stripMargin),
    measured("circles-on-a-spiral", "circlesOnASpiral", 25)(n =>
      s"""|import math
          |
          |
          |def main() -> None:
          |    for i in range(1, 60):
          |        penup()
          |        home()
          |        setheading(i * $n)
          |        forward(4 * i)
          |        right(90)
          |        pendown()
          |        circle(math.sqrt(i) * 2.5)
          |
          |
          |main()
          |""".stripMargin),
    measured("arc-mandala-version-b", "arcMandala", 8)(n =>
      s"""|def petal(radius: float, angle: float) -> None:
          |    for _ in range(2):
          |        circle(radius, angle)
          |        left(180 - angle)
          |
          |
          |def ring(petals: int, radius: float, angle: float) -> None:
          |    for _ in range(petals):
          |        petal(radius, angle)
          |        left(360 / petals)
          |
          |
          |def main() -> None:
          |    ring($n, 160, 80)
          |    ring(16, 100, 50)
          |    ring(24, 60, 90)
          |    circle(-30)
          |
          |
          |main()
          |""".stripMargin),
    measured("gosper-curve-depth-4", "gosperCurve", 4)(n =>
      s"""|def gosper_a(length: float, depth: int) -> None:
          |    if depth == 0:
          |        forward(length)
          |        return
          |    gosper_a(length, depth - 1)
          |    left(60)
          |    gosper_b(length, depth - 1)
          |    left(120)
          |    gosper_b(length, depth - 1)
          |    right(60)
          |    gosper_a(length, depth - 1)
          |    right(120)
          |    gosper_a(length, depth - 1)
          |    gosper_a(length, depth - 1)
          |    right(60)
          |    gosper_b(length, depth - 1)
          |    left(60)
          |
          |
          |def gosper_b(length: float, depth: int) -> None:
          |    if depth == 0:
          |        forward(length)
          |        return
          |    right(60)
          |    gosper_a(length, depth - 1)
          |    left(60)
          |    gosper_b(length, depth - 1)
          |    gosper_b(length, depth - 1)
          |    left(120)
          |    gosper_b(length, depth - 1)
          |    left(60)
          |    gosper_a(length, depth - 1)
          |    right(120)
          |    gosper_a(length, depth - 1)
          |    right(60)
          |    gosper_b(length, depth - 1)
          |
          |
          |def main() -> None:
          |    gosper_a(5, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("hypocycloid-7-cusps", "hypocycloid", 7)(n =>
      s"""|import math
          |
          |
          |def sine(degrees: float) -> float:
          |    x: float = (degrees % 360) * math.pi / 180
          |    if x > math.pi:
          |        x = x - 2 * math.pi
          |    term: float = x
          |    total: float = x
          |    for k in range(1, 12):
          |        term = -term * x * x / ((2 * k) * (2 * k + 1))
          |        total = total + term
          |    return total
          |
          |
          |def cosine(degrees: float) -> float:
          |    return sine(degrees + 90)
          |
          |def main() -> None:
          |    cusps: int = $n
          |    big: float = 150
          |    small: float = big / cusps
          |    penup()
          |    for t in range(0, 361, 2):
          |        x: float = (big - small) * cosine(t) + small * cosine((big - small) / small * t)
          |        y: float = (big - small) * sine(t) - small * sine((big - small) / small * t)
          |        goto(x, y)
          |        pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("star-polygon-14-3", "starPolygon", 14)(n =>
      s"""|def star(points: int, step: int, length: float) -> None:
          |    for _ in range(points):
          |        forward(length)
          |        right(360 * step / points)
          |
          |
          |def main() -> None:
          |    star($n, 3, 200)
          |
          |
          |main()
          |""".stripMargin),
    recreate("koch-snowflake-square", "kochSquare",
      """|def koch(length: float, depth: int) -> None:
         |    if depth == 0:
         |        forward(length)
         |    else:
         |        koch(length / 3, depth - 1)
         |        left(60)
         |        koch(length / 3, depth - 1)
         |        right(120)
         |        koch(length / 3, depth - 1)
         |        left(60)
         |        koch(length / 3, depth - 1)
         |
         |
         |def main() -> None:
         |    for _ in range(4):
         |        koch(300, 3)
         |        right(90)
         |
         |
         |main()
         |""".stripMargin),
    measured("square-spiral-91-degrees", "squareSpiral", 91)(n =>
      s"""|def main() -> None:
          |    length: float = 5
          |    for _ in range(60):
          |        forward(length)
          |        left($n)
          |        length = length + 5
          |
          |
          |main()
          |""".stripMargin),
    measured("arc-blossom-10-leaves", "arcBlossom", 10)(n =>
      s"""|def arc(radius: float, angle: float) -> None:
          |    steps: int = int(angle / 5)
          |    step_length: float = 2 * 3.14159 * radius * 5 / 360
          |    for _ in range(steps):
          |        forward(step_length)
          |        left(5)
          |
          |
          |def petal(radius: float) -> None:
          |    for _ in range(2):
          |        arc(radius, 90)
          |        left(90)
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        petal(120)
          |        left(36)
          |
          |
          |main()
          |""".stripMargin),
    measured("truchet-tiles-seed-365", "truchetTiles", 365)(n =>
      s"""|def quarter(x: float, y: float, radius: float, heading: float) -> None:
          |    penup()
          |    goto(x, y)
          |    setheading(heading)
          |    pendown()
          |    circle(radius, 90)
          |
          |
          |def main() -> None:
          |    size: float = 40
          |    r: float = size / 2
          |    seed: int = $n
          |    for row in range(8):
          |        for col in range(8):
          |            x: float = col * size
          |            y: float = row * size
          |            seed = (seed * 75 + 74) % 65537
          |            if seed < 32768:
          |                quarter(x + r, y, r, 90)
          |                quarter(x + r, y + size, r, 270)
          |            else:
          |                quarter(x + size, y + r, r, 180)
          |                quarter(x, y + r, r, 0)
          |
          |
          |main()
          |""".stripMargin),
    measured("spirograph-wheel-40", "spirograph", 3)(n =>
      s"""|import math
          |
          |
          |def sine(degrees: float) -> float:
          |    x: float = (degrees % 360) * math.pi / 180
          |    if x > math.pi:
          |        x = x - 2 * math.pi
          |    term: float = x
          |    total: float = x
          |    for k in range(1, 12):
          |        term = -term * x * x / ((2 * k) * (2 * k + 1))
          |        total = total + term
          |    return total
          |
          |
          |def main() -> None:
          |    big: float = 120
          |    small: float = big / $n
          |    pen: float = 80
          |    penup()
          |    for step in range(0, 1 * 360 + 1, 3):
          |        rolled: float = (big - small) / small * step
          |        x: float = (big - small) * sine(step + 90) + pen * sine(rolled + 90)
          |        y: float = (big - small) * sine(step) - pen * sine(rolled)
          |        goto(x, y)
          |        pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("square-flower", "squareFlower", 36)(n =>
      s"""|def square(side: float) -> None:
          |    for _ in range(4):
          |        forward(side)
          |        left(90)
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        square(120)
          |        left(10)
          |
          |
          |main()
          |""".stripMargin),
    measured("three-branch-tree-depth-4", "threeBranchTree", 4)(n =>
      s"""|def tree(length: float, depth: int) -> None:
          |    if depth == 0:
          |        return
          |    forward(length)
          |    left(40)
          |    for _ in range(3):
          |        tree(length * 0.55, depth - 1)
          |        right(40)
          |    left(80)
          |    penup()
          |    backward(length)
          |    pendown()
          |
          |
          |def main() -> None:
          |    left(90)
          |    tree(110, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("maurer-rose-6-71", "maurerRose", 6, 71)((n, k) =>
      s"""|import math
          |
          |
          |def sine(degrees: float) -> float:
          |    x: float = (degrees % 360) * math.pi / 180
          |    if x > math.pi:
          |        x = x - 2 * math.pi
          |    term: float = x
          |    total: float = x
          |    for k in range(1, 12):
          |        term = -term * x * x / ((2 * k) * (2 * k + 1))
          |        total = total + term
          |    return total
          |
          |
          |def main() -> None:
          |    n: int = $n
          |    d: int = $k
          |    penup()
          |    for k in range(361):
          |        angle: float = k * d
          |        r: float = 150 * sine(n * angle)
          |        goto(r * sine(angle + 90), r * sine(angle))
          |        pendown()
          |
          |
          |main()
          |""".stripMargin),
    recreate("pixel-font-python", "pixelFont",
      """|def pixel(x: float, y: float, size: float) -> None:
         |    penup()
         |    goto(x, y)
         |    setheading(0)
         |    pendown()
         |    for _ in range(4):
         |        forward(size)
         |        left(90)
         |
         |
         |def letter(rows: list[str], x: float, size: float) -> None:
         |    for row in range(len(rows)):
         |        line: str = rows[row]
         |        for col in range(len(line)):
         |            if line[col] == "#":
         |                pixel(x + col * size, -row * size, size)
         |
         |
         |def main() -> None:
         |    size: float = 10
         |    letter(["###.", "#..#", "###.", "#...", "#..."], 0, size)
         |    letter(["#..#", "#..#", ".##.", ".##.", ".##."], 50, size)
         |    letter(["####", ".##.", ".##.", ".##.", ".##."], 100, size)
         |    letter(["#..#", "#..#", "####", "#..#", "#..#"], 150, size)
         |    letter(["####", "#..#", "#..#", "#..#", "####"], 200, size)
         |    letter(["#..#", "##.#", "#.##", "#..#", "#..#"], 250, size)
         |
         |
         |main()
         |""".stripMargin, Some("PYTHON")))
}

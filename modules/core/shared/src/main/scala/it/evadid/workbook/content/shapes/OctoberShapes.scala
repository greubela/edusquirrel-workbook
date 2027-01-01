package it.evadid.workbook.content.shapes

import it.evadid.workbook.content.shapes.ShapeExercise.*
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice

/** The shapes of the days of October, in their order. */
private[content] object OctoberShapes {
  val patterns: Seq[Choice] = Seq(
    measured("circle-of-circles-12-circles", "circleOfCircles", 12)(n =>
      s"""|def main() -> None:
          |    for _ in range($n):
          |        circle(60)
          |        left(30)
          |
          |
          |main()
          |""".stripMargin),
    recreate("meander", "meander",
      """|def line(x1: float, y1: float, x2: float, y2: float) -> None:
         |    penup()
         |    goto(x1, y1)
         |    pendown()
         |    goto(x2, y2)
         |
         |
         |def hook(unit: float) -> None:
         |    left(90)
         |    forward(4 * unit)
         |    right(90)
         |    forward(3 * unit)
         |    right(90)
         |    forward(2 * unit)
         |    right(90)
         |    forward(unit)
         |    right(90)
         |    forward(unit)
         |
         |
         |def main() -> None:
         |    unit: float = 10
         |    keys: int = 7
         |    line(0, -unit, keys * 5 * unit, -unit)
         |    line(0, 6 * unit, keys * 5 * unit, 6 * unit)
         |    for i in range(keys):
         |        penup()
         |        goto(i * 5 * unit, 0)
         |        setheading(0)
         |        pendown()
         |        forward(5 * unit)
         |        backward(4 * unit)
         |        hook(unit)
         |
         |
         |main()
         |""".stripMargin),
    measured("whirl-170-degrees", "whirl", 170)(n =>
      s"""|def main() -> None:
          |    length: float = 2
          |    for _ in range(120):
          |        forward(length)
          |        left($n)
          |        length = length + 2.5
          |
          |
          |main()
          |""".stripMargin),
    measured("pythagoras-tree-depth-7", "pythagorasTree", 7)(n =>
      s"""|def square(side: float) -> None:
          |    for _ in range(4):
          |        forward(side)
          |        left(90)
          |
          |
          |def pythagoras(side: float, depth: int) -> None:
          |    square(side)
          |    if depth == 0:
          |        return
          |    small: float = side * 0.70711
          |    left(90)
          |    penup()
          |    forward(side)
          |    pendown()
          |    right(45)
          |    pythagoras(small, depth - 1)
          |    penup()
          |    forward(small)
          |    right(90)
          |    pendown()
          |    pythagoras(small, depth - 1)
          |    left(90)
          |    penup()
          |    backward(small)
          |    left(45)
          |    backward(side)
          |    pendown()
          |    right(90)
          |
          |
          |def main() -> None:
          |    pythagoras(70, $n)
          |
          |
          |main()
          |""".stripMargin),
    recreate("pixel-font-mathe", "pixelFont",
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
         |    letter(["#..#", "####", "#..#", "#..#", "#..#"], 0, size)
         |    letter([".##.", "#..#", "####", "#..#", "#..#"], 50, size)
         |    letter(["####", ".##.", ".##.", ".##.", ".##."], 100, size)
         |    letter(["#..#", "#..#", "####", "#..#", "#..#"], 150, size)
         |    letter(["####", "#...", "###.", "#...", "####"], 200, size)
         |
         |
         |main()
         |""".stripMargin, Some("MATHE")),
    measured("spirolateral-5-90", "spirolateral", 5)(n =>
      s"""|def spirolateral(segments: int, angle: float, unit: float) -> None:
          |    for length in range(1, segments + 1):
          |        forward(length * unit)
          |        right(angle)
          |
          |
          |def main() -> None:
          |    for _ in range(4):
          |        spirolateral($n, 90, 20)
          |
          |
          |main()
          |""".stripMargin),
    measured("leaf-wreath-30-leaves", "leafWreath", 30)(n =>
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
    measured("koch-antisnowflake-depth-3", "kochAntisnowflake", 3)(n =>
      s"""|def koch(length: float, depth: int) -> None:
          |    if depth == 0:
          |        forward(length)
          |    else:
          |        koch(length / 3, depth - 1)
          |        right(60)
          |        koch(length / 3, depth - 1)
          |        left(120)
          |        koch(length / 3, depth - 1)
          |        right(60)
          |        koch(length / 3, depth - 1)
          |
          |
          |def main() -> None:
          |    for _ in range(3):
          |        koch(300, $n)
          |        right(120)
          |
          |
          |main()
          |""".stripMargin),
    measured("epicycloid-wheel-15", "epicycloid", 6)(n =>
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
    measured("star-polygon-11-3", "starPolygon", 11, 3)((n, k) =>
      s"""|def star(points: int, step: int, length: float) -> None:
          |    for _ in range(points):
          |        forward(length)
          |        right(360 * step / points)
          |
          |
          |def main() -> None:
          |    star($n, $k, 200)
          |
          |
          |main()
          |""".stripMargin),
    measured("square-spiral-60-degrees", "squareSpiral", 60)(n =>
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
    measured("star-fractal-depth-1", "starFractal", 1)(n =>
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
    measured("maurer-rose-8-53", "maurerRose", 8, 53)((n, k) =>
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
    recreate("cross-stitch-fir", "crossStitchFir",
      """|def cross(x: float, y: float, size: float) -> None:
         |    penup()
         |    goto(x + 2, y + 2)
         |    pendown()
         |    goto(x + size - 2, y + size - 2)
         |    penup()
         |    goto(x + 2, y + size - 2)
         |    pendown()
         |    goto(x + size - 2, y + 2)
         |
         |
         |def main() -> None:
         |    pattern: list[str] = [
         |        "....#....",
         |        "...###...",
         |        "..#####..",
         |        "...###...",
         |        ".#######.",
         |        "..#####..",
         |        "#########",
         |        "....#....",
         |        "...###...",
         |    ]
         |    size: float = 20
         |    for row in range(len(pattern)):
         |        line: str = pattern[row]
         |        for col in range(len(line)):
         |            if line[col] == "#":
         |                cross(col * size, -row * size, size)
         |
         |
         |main()
         |""".stripMargin),
    measured("star-ornament", "starOrnament", 12)(n =>
      s"""|def star(points: int, step: int, radius: float) -> None:
          |    xs: list[float] = []
          |    ys: list[float] = []
          |    for i in range(points):
          |        penup()
          |        home()
          |        setheading(90 + i * 360 / points)
          |        forward(radius)
          |        xs.append(xcor())
          |        ys.append(ycor())
          |    penup()
          |    goto(xs[0], ys[0])
          |    pendown()
          |    for i in range(1, points + 1):
          |        k: int = i * step % points
          |        goto(xs[k], ys[k])
          |
          |
          |def main() -> None:
          |    star($n, 5, 150)
          |    star(12, 1, 150)
          |    star(12, 4, 110)
          |    star(6, 1, 60)
          |
          |
          |main()
          |""".stripMargin),
    measured("times-table", "timesTable", 2)(n =>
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
    measured("argyle-size-40", "argyle", 40)(n =>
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
          |    for k in range(-7, 8):
          |        c: float = k * step
          |        line(max(c, 0), max(-c, 0), min(size, size + c), min(size, size - c))
          |        line(max(0, c), min(size, size + c), min(size, size + c), max(0, c))
          |    for k in range(-7, 8):
          |        c: float = k * step + step / 2
          |        x0: float = max(c, 0)
          |        y0: float = max(-c, 0)
          |        dashes(x0, y0, 45, (size - abs(c)) * 1.41421)
          |        dashes(max(0, c), min(size, size + c), 315, (size - abs(c)) * 1.41421)
          |
          |
          |main()
          |""".stripMargin),
    measured("levy-curve-depth-4", "levyCurve", 4)(n =>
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
    measured("square-whirl-offset-5", "squareWhirl", 45)(n =>
      s"""|def whirl(size: float, turn: int) -> None:
          |    side: float = size
          |    for _ in range($n):
          |        for _ in range(4):
          |            forward(side)
          |            left(90 * turn)
          |        forward(side * 0.05)
          |        left(3.01 * turn)
          |        side = side * 0.9513
          |
          |
          |def main() -> None:
          |    size: float = 120
          |    for row in range(2):
          |        for col in range(2):
          |            penup()
          |            setheading(0)
          |            if (row + col) % 2 == 0:
          |                goto(col * size, row * size)
          |                pendown()
          |                whirl(size, 1)
          |            else:
          |                goto(col * size, row * size + size)
          |                pendown()
          |                whirl(size, -1)
          |
          |
          |main()
          |""".stripMargin),
    measured("polygon-rosette-pentagons", "polygonRosette", 5)(n =>
      s"""|def polygon(corners: int, length: float) -> None:
          |    for _ in range(corners):
          |        forward(length)
          |        left(360 / corners)
          |
          |
          |def main() -> None:
          |    for _ in range(10):
          |        polygon($n, 70)
          |        left(36)
          |
          |
          |main()
          |""".stripMargin),
    measured("circles-on-a-spiral-45-degrees", "circlesOnASpiral", 45)(n =>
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
    recreate("rings", "rings",
      """|def ring(x: float, y: float, radius: float) -> None:
         |    penup()
         |    goto(x, y - radius)
         |    setheading(0)
         |    pendown()
         |    circle(radius)
         |
         |
         |def main() -> None:
         |    radius: float = 50
         |    for i in range(3):
         |        ring(i * 115, 0, radius)
         |    for i in range(2):
         |        ring(57 + i * 115, -50, radius)
         |
         |
         |main()
         |""".stripMargin),
    measured("ice-crystal", "iceCrystal", 45)(n =>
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
    measured("hypocycloid-3-cusps", "hypocycloid", 3)(n =>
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
    measured("maze", "maze", 10)(n =>
      s"""|def main() -> None:
          |    size: float = 20
          |    seed: int = $n
          |    for row in range(16):
          |        for col in range(16):
          |            seed = (seed * 75 + 74) % 65537
          |            penup()
          |            if seed < 32768:
          |                goto(col * size, row * size)
          |                pendown()
          |                goto(col * size + size, row * size + size)
          |            else:
          |                goto(col * size, row * size + size)
          |                pendown()
          |                goto(col * size + size, row * size)
          |
          |
          |main()
          |""".stripMargin),
    measured("star-polygon-9-2", "starPolygon", 9, 2)((n, k) =>
      s"""|def star(points: int, step: int, length: float) -> None:
          |    for _ in range(points):
          |        forward(length)
          |        right(360 * step / points)
          |
          |
          |def main() -> None:
          |    star($n, $k, 200)
          |
          |
          |main()
          |""".stripMargin),
    measured("lissajous-figure-2-3", "lissajousFigure", 2, 3)((n, k) =>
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
    measured("circle-fractal", "circleFractal", 3)(n =>
      s"""|def ring(x: float, y: float, radius: float) -> None:
          |    penup()
          |    goto(x, y - radius)
          |    setheading(0)
          |    pendown()
          |    circle(radius)
          |
          |
          |def circles(x: float, y: float, radius: float, depth: int) -> None:
          |    ring(x, y, radius)
          |    if depth == 0:
          |        return
          |    half: float = radius / 2
          |    circles(x - half, y, half, depth - 1)
          |    circles(x + half, y, half, depth - 1)
          |    circles(x, y + half, half, depth - 1)
          |    circles(x, y - half, half, depth - 1)
          |
          |
          |def main() -> None:
          |    circles(0, 0, 160, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("truchet-tiles-seed-42", "truchetTiles", 42)(n =>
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
    measured("polygon-spiral-triangles", "polygonSpiral", 3)(n =>
      s"""|def polygon(corners: int, length: float) -> None:
          |    for _ in range(corners):
          |        forward(length)
          |        left(360 / corners)
          |
          |
          |def main() -> None:
          |    side: float = 200
          |    for _ in range(20):
          |        polygon($n, side)
          |        forward(side / 4)
          |        left(14)
          |        side = side * 0.9
          |
          |
          |main()
          |""".stripMargin),
    measured("koch-snowflake-depth-2", "kochSnowflake", 2)(n =>
      s"""|def koch(length: float, depth: int) -> None:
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
          |    for _ in range(3):
          |        koch(300, $n)
          |        right(120)
          |
          |
          |main()
          |""".stripMargin))
}

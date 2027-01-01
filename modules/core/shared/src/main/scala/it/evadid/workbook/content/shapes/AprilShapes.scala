package it.evadid.workbook.content.shapes

import it.evadid.workbook.content.shapes.ShapeExercise.*
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice

/** The shapes of the days of April, in their order. */
private[content] object AprilShapes {
  val patterns: Seq[Choice] = Seq(
    recreate("fern", "fern",
      """|def fern(length: float, depth: int) -> None:
         |    if depth == 0 or length < 6:
         |        return
         |    forward(length * 0.3)
         |    left(60)
         |    fern(length * 0.38, depth - 1)
         |    right(60)
         |    forward(length * 0.15)
         |    right(55)
         |    fern(length * 0.38, depth - 1)
         |    left(55)
         |    forward(length * 0.15)
         |    right(4)
         |    fern(length * 0.75, depth - 1)
         |    left(4)
         |    penup()
         |    backward(length * 0.6)
         |    pendown()
         |
         |
         |def main() -> None:
         |    left(90)
         |    fern(260, 8)
         |
         |
         |main()
         |""".stripMargin),
    measured("star-polygon-13-6", "starPolygon", 13)(n =>
      s"""|def star(points: int, step: int, length: float) -> None:
          |    for _ in range(points):
          |        forward(length)
          |        right(360 * step / points)
          |
          |
          |def main() -> None:
          |    star($n, 6, 200)
          |
          |
          |main()
          |""".stripMargin),
    measured("spirograph-wheel-50", "spirograph", 12)(n =>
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
          |    small: float = big * 5 / $n
          |    pen: float = 70
          |    penup()
          |    for step in range(0, 5 * 360 + 1, 5):
          |        rolled: float = (big - small) / small * step
          |        x: float = (big - small) * sine(step + 90) + pen * sine(rolled + 90)
          |        y: float = (big - small) * sine(step) - pen * sine(rolled)
          |        goto(x, y)
          |        pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("sierpinski-carpet", "sierpinskiCarpet", 3)(n =>
      s"""|def square(x: float, y: float, side: float) -> None:
          |    penup()
          |    goto(x, y)
          |    setheading(0)
          |    pendown()
          |    for _ in range(4):
          |        forward(side)
          |        left(90)
          |
          |
          |def carpet(x: float, y: float, side: float, depth: int) -> None:
          |    third: float = side / 3
          |    square(x + third, y + third, third)
          |    if depth == 0:
          |        return
          |    for row in range(3):
          |        for col in range(3):
          |            if row != 1 or col != 1:
          |                carpet(x + col * third, y + row * third, third, depth - 1)
          |
          |
          |def main() -> None:
          |    square(0, 0, 300)
          |    carpet(0, 0, 300, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("nested-polygons-3-to-6", "nestedPolygons", 6)(n =>
      s"""|def polygon(corners: int, length: float) -> None:
          |    for _ in range(corners):
          |        forward(length)
          |        left(360 / corners)
          |
          |
          |def main() -> None:
          |    for corners in range(3, ${n + 1}):
          |        polygon(corners, 50)
          |
          |
          |main()
          |""".stripMargin),
    recreate("hatched-chessboard", "hatchedChessboard",
      """|def square(x: float, y: float, size: float) -> None:
         |    penup()
         |    goto(x, y)
         |    setheading(0)
         |    pendown()
         |    for _ in range(4):
         |        forward(size)
         |        left(90)
         |
         |
         |def hatch(x: float, y: float, size: float) -> None:
         |    for k in range(1, 6):
         |        offset: float = size * k / 6
         |        penup()
         |        goto(x + offset, y)
         |        pendown()
         |        goto(x, y + offset)
         |        penup()
         |        goto(x + size, y + size - offset)
         |        pendown()
         |        goto(x + size - offset, y + size)
         |
         |
         |def main() -> None:
         |    size: float = 36
         |    for row in range(8):
         |        for col in range(8):
         |            square(col * size, row * size, size)
         |            if (row + col) % 2 == 0:
         |                hatch(col * size, row * size, size)
         |
         |
         |main()
         |""".stripMargin),
    measured("epicycloid-wheel-45", "epicycloid", 2)(n =>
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
    measured("three-branch-tree-depth-5", "threeBranchTree", 5)(n =>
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
    measured("square-flower-72-squares", "squareFlower", 72)(n =>
      s"""|def square(side: float) -> None:
          |    for _ in range(4):
          |        forward(side)
          |        left(90)
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        square(120)
          |        left(5)
          |
          |
          |main()
          |""".stripMargin),
    measured("maurer-rose-7-19", "maurerRose", 7, 19)((n, k) =>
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
    measured("peano-curve", "peanoCurve", 3)(n =>
      s"""|def peano(length: float, depth: int, turn: int) -> None:
          |    if depth == 0:
          |        return
          |    peano(length, depth - 1, turn)
          |    forward(length)
          |    peano(length, depth - 1, -turn)
          |    forward(length)
          |    peano(length, depth - 1, turn)
          |    right(90 * turn)
          |    forward(length)
          |    right(90 * turn)
          |    peano(length, depth - 1, -turn)
          |    forward(length)
          |    peano(length, depth - 1, turn)
          |    forward(length)
          |    peano(length, depth - 1, -turn)
          |    left(90 * turn)
          |    forward(length)
          |    left(90 * turn)
          |    peano(length, depth - 1, turn)
          |    forward(length)
          |    peano(length, depth - 1, -turn)
          |    forward(length)
          |    peano(length, depth - 1, turn)
          |
          |
          |def main() -> None:
          |    left(90)
          |    peano(12, $n, 1)
          |
          |
          |main()
          |""".stripMargin),
    measured("circle-of-circles-8-circles", "circleOfCircles", 8)(n =>
      s"""|def main() -> None:
          |    for _ in range($n):
          |        circle(60)
          |        left(45)
          |
          |
          |main()
          |""".stripMargin),
    measured("times-table-factor-11", "timesTable", 11)(n =>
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
    recreate("pixel-font-code", "pixelFont",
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
         |    letter([".###", "#...", "#...", "#...", ".###"], 0, size)
         |    letter(["####", "#..#", "#..#", "#..#", "####"], 50, size)
         |    letter(["###.", "#..#", "#..#", "#..#", "###."], 100, size)
         |    letter(["####", "#...", "###.", "#...", "####"], 150, size)
         |
         |
         |main()
         |""".stripMargin, Some("CODE")),
    measured("star-polygon-16-7", "starPolygon", 16)(n =>
      s"""|def star(points: int, step: int, length: float) -> None:
          |    for _ in range(points):
          |        forward(length)
          |        right(360 * step / points)
          |
          |
          |def main() -> None:
          |    star($n, 7, 200)
          |
          |
          |main()
          |""".stripMargin),
    measured("spirolateral-7-90", "spirolateral", 7)(n =>
      s"""|def spirolateral(segments: int, angle: float, unit: float) -> None:
          |    for length in range(1, segments + 1):
          |        forward(length * unit)
          |        right(angle)
          |
          |
          |def main() -> None:
          |    for _ in range(4):
          |        spirolateral($n, 90, 16)
          |
          |
          |main()
          |""".stripMargin),
    recreate("cross-stitch-anchor", "crossStitchAnchor",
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
         |        "...###...",
         |        "...#.#...",
         |        "...###...",
         |        "....#....",
         |        "..#####..",
         |        "....#....",
         |        "#...#...#",
         |        ".#..#..#.",
         |        "..#####..",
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
    measured("sierpinski-arrowhead-depth-4", "sierpinskiArrowhead", 4)(n =>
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
    measured("square-spiral-92-degrees", "squareSpiral", 92)(n =>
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
    measured("mystic-rose-7-points", "mysticRose", 7)(n =>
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
    measured("koch-snowflake-depth-3", "kochSnowflake", 3)(n =>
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
          |""".stripMargin),
    measured("starry-sky-seed-7", "starrySky", 7)(n =>
      s"""|def star(size: float) -> None:
          |    for _ in range(5):
          |        forward(size)
          |        right(144)
          |
          |
          |def main() -> None:
          |    seed: int = $n
          |    for _ in range(40):
          |        seed = (seed * 75 + 74) % 65537
          |        x: float = seed % 400
          |        seed = (seed * 75 + 74) % 65537
          |        y: float = seed % 300
          |        seed = (seed * 75 + 74) % 65537
          |        size: float = 6 + seed % 20
          |        penup()
          |        goto(x, y)
          |        setheading(0)
          |        pendown()
          |        star(size)
          |
          |
          |main()
          |""".stripMargin),
    measured("lissajous-figure-2-5", "lissajousFigure", 2, 5)((n, k) =>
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
    measured("dragon-curve-depth-6", "dragonCurve", 6)(n =>
      s"""|def dragon(length: float, depth: int, turn: int) -> None:
          |    if depth == 0:
          |        forward(length)
          |    else:
          |        left(45 * turn)
          |        dragon(length / 1.41421, depth - 1, 1)
          |        right(90 * turn)
          |        dragon(length / 1.41421, depth - 1, -1)
          |        left(45 * turn)
          |
          |
          |def main() -> None:
          |    dragon(300, $n, 1)
          |
          |
          |main()
          |""".stripMargin),
    measured("arc-mandala", "arcMandala", 12, 24)((n, k) =>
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
          |    ring($n, 160, 60)
          |    ring(12, 110, 70)
          |    ring($k, 60, 90)
          |    circle(-30)
          |
          |
          |main()
          |""".stripMargin),
    measured("arc-star", "arcStar", 9)(n =>
      s"""|def main() -> None:
          |    points: int = $n
          |    for _ in range(points):
          |        circle(120, 80)
          |        left(180 - 80 + 360 / points)
          |
          |
          |main()
          |""".stripMargin),
    measured("archimedean-spiral", "archimedeanSpiral", 5)(n =>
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
          |    turns: int = $n
          |    penup()
          |    for t in range(0, turns * 360 + 1, 4):
          |        r: float = t / 12
          |        goto(r * cosine(t), r * sine(t))
          |        pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("vicsek-cross-depth-3", "vicsekCross", 3)(n =>
      s"""|def square(x: float, y: float, side: float) -> None:
          |    penup()
          |    goto(x, y)
          |    setheading(0)
          |    pendown()
          |    for _ in range(4):
          |        forward(side)
          |        left(90)
          |
          |
          |def vicsek(x: float, y: float, side: float, depth: int) -> None:
          |    if depth == 0:
          |        square(x, y, side)
          |        return
          |    third: float = side / 3
          |    vicsek(x + third, y + third, third, depth - 1)
          |    vicsek(x, y + third, third, depth - 1)
          |    vicsek(x + 2 * third, y + third, third, depth - 1)
          |    vicsek(x + third, y, third, depth - 1)
          |    vicsek(x + third, y + 2 * third, third, depth - 1)
          |
          |
          |def main() -> None:
          |    vicsek(0, 0, 324, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("star-polygon-15-4", "starPolygon", 15)(n =>
      s"""|def star(points: int, step: int, length: float) -> None:
          |    for _ in range(points):
          |        forward(length)
          |        right(360 * step / points)
          |
          |
          |def main() -> None:
          |    star($n, 4, 200)
          |
          |
          |main()
          |""".stripMargin),
    measured("hypocycloid-6-cusps", "hypocycloid", 6)(n =>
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
          |""".stripMargin))
}

package it.evadid.workbook.content.shapes

import it.evadid.workbook.content.shapes.ShapeExercise.*
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice

/** The shapes of the days of April, in their order. */
private[content] object AprilShapes {
  val patterns: Seq[Choice] = Seq(
    recreate("fern", "fern",
      """|import turtle
         |
         |
         |def fern(length: float, depth: int) -> None:
         |    if depth == 0 or length < 6:
         |        return
         |    turtle.forward(length * 0.3)
         |    turtle.left(60)
         |    fern(length * 0.38, depth - 1)
         |    turtle.right(60)
         |    turtle.forward(length * 0.15)
         |    turtle.right(55)
         |    fern(length * 0.38, depth - 1)
         |    turtle.left(55)
         |    turtle.forward(length * 0.15)
         |    turtle.right(4)
         |    fern(length * 0.75, depth - 1)
         |    turtle.left(4)
         |    turtle.penup()
         |    turtle.backward(length * 0.6)
         |    turtle.pendown()
         |
         |
         |def main() -> None:
         |    turtle.left(90)
         |    fern(260, 8)
         |
         |
         |main()
         |""".stripMargin),
    measured("star-polygon-13-6", "starPolygon", 13)(n =>
      s"""|import turtle
          |
          |
          |def star(points: int, step: int, length: float) -> None:
          |    for _ in range(points):
          |        turtle.forward(length)
          |        turtle.right(360 * step / points)
          |
          |
          |def main() -> None:
          |    star($n, 6, 200)
          |
          |
          |main()
          |""".stripMargin),
    measured("spirograph-12", "spirograph", 12)(n =>
      s"""|import math
          |import turtle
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
          |    turtle.penup()
          |    for step in range(0, 5 * 360 + 1, 5):
          |        rolled: float = (big - small) / small * step
          |        x: float = (big - small) * sine(step + 90) + pen * sine(rolled + 90)
          |        y: float = (big - small) * sine(step) - pen * sine(rolled)
          |        turtle.goto(x, y)
          |        turtle.pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("sierpinski-carpet", "sierpinskiCarpet", 3)(n =>
      s"""|import turtle
          |
          |
          |def square(x: float, y: float, side: float) -> None:
          |    turtle.penup()
          |    turtle.goto(x, y)
          |    turtle.setheading(0)
          |    turtle.pendown()
          |    for _ in range(4):
          |        turtle.forward(side)
          |        turtle.left(90)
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
      s"""|import turtle
          |
          |
          |def polygon(corners: int, length: float) -> None:
          |    for _ in range(corners):
          |        turtle.forward(length)
          |        turtle.left(360 / corners)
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
      """|import turtle
         |
         |
         |def square(x: float, y: float, size: float) -> None:
         |    turtle.penup()
         |    turtle.goto(x, y)
         |    turtle.setheading(0)
         |    turtle.pendown()
         |    for _ in range(4):
         |        turtle.forward(size)
         |        turtle.left(90)
         |
         |
         |def hatch(x: float, y: float, size: float) -> None:
         |    for k in range(1, 6):
         |        offset: float = size * k / 6
         |        turtle.penup()
         |        turtle.goto(x + offset, y)
         |        turtle.pendown()
         |        turtle.goto(x, y + offset)
         |        turtle.penup()
         |        turtle.goto(x + size, y + size - offset)
         |        turtle.pendown()
         |        turtle.goto(x + size - offset, y + size)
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
    measured("epicycloid-2", "epicycloid", 2)(n =>
      s"""|import math
          |import turtle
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
          |    turtle.penup()
          |    for t in range(0, 361, 2):
          |        x: float = (big + small) * cosine(t) - small * cosine((big + small) / small * t)
          |        y: float = (big + small) * sine(t) - small * sine((big + small) / small * t)
          |        turtle.goto(x, y)
          |        turtle.pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("three-branch-tree-depth-5", "threeBranchTree", 5)(n =>
      s"""|import turtle
          |
          |
          |def tree(length: float, depth: int) -> None:
          |    if depth == 0:
          |        return
          |    turtle.forward(length)
          |    turtle.left(40)
          |    for _ in range(3):
          |        tree(length * 0.55, depth - 1)
          |        turtle.right(40)
          |    turtle.left(80)
          |    turtle.penup()
          |    turtle.backward(length)
          |    turtle.pendown()
          |
          |
          |def main() -> None:
          |    turtle.left(90)
          |    tree(110, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("square-flower-72-squares", "squareFlower", 72)(n =>
      s"""|import turtle
          |
          |
          |def square(side: float) -> None:
          |    for _ in range(4):
          |        turtle.forward(side)
          |        turtle.left(90)
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        square(120)
          |        turtle.left(5)
          |
          |
          |main()
          |""".stripMargin),
    measured("maurer-rose-7-19", "maurerRose", 7, 19)((n, k) =>
      s"""|import math
          |import turtle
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
          |    turtle.penup()
          |    for k in range(361):
          |        angle: float = k * d
          |        r: float = 150 * sine(n * angle)
          |        turtle.goto(r * sine(angle + 90), r * sine(angle))
          |        turtle.pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("peano-curve", "peanoCurve", 3)(n =>
      s"""|import turtle
          |
          |
          |def peano(length: float, depth: int, turn: int) -> None:
          |    if depth == 0:
          |        return
          |    peano(length, depth - 1, turn)
          |    turtle.forward(length)
          |    peano(length, depth - 1, -turn)
          |    turtle.forward(length)
          |    peano(length, depth - 1, turn)
          |    turtle.right(90 * turn)
          |    turtle.forward(length)
          |    turtle.right(90 * turn)
          |    peano(length, depth - 1, -turn)
          |    turtle.forward(length)
          |    peano(length, depth - 1, turn)
          |    turtle.forward(length)
          |    peano(length, depth - 1, -turn)
          |    turtle.left(90 * turn)
          |    turtle.forward(length)
          |    turtle.left(90 * turn)
          |    peano(length, depth - 1, turn)
          |    turtle.forward(length)
          |    peano(length, depth - 1, -turn)
          |    turtle.forward(length)
          |    peano(length, depth - 1, turn)
          |
          |
          |def main() -> None:
          |    turtle.left(90)
          |    peano(12, $n, 1)
          |
          |
          |main()
          |""".stripMargin),
    measured("circle-of-circles-8-circles", "circleOfCircles", 8)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        turtle.circle(60)
          |        turtle.left(45)
          |
          |
          |main()
          |""".stripMargin),
    measured("times-table-factor-11", "timesTable", 11)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    points: int = 120
          |    factor: int = $n
          |    xs: list[float] = []
          |    ys: list[float] = []
          |    turtle.penup()
          |    for _ in range(points):
          |        xs.append(turtle.xcor())
          |        ys.append(turtle.ycor())
          |        turtle.forward(8)
          |        turtle.left(360 / points)
          |    for i in range(points):
          |        j: int = i * factor % points
          |        turtle.penup()
          |        turtle.goto(xs[i], ys[i])
          |        turtle.pendown()
          |        turtle.goto(xs[j], ys[j])
          |
          |
          |main()
          |""".stripMargin),
    recreate("pixel-font-code", "pixelFont",
      """|import turtle
         |
         |
         |def pixel(x: float, y: float, size: float) -> None:
         |    turtle.penup()
         |    turtle.goto(x, y)
         |    turtle.setheading(0)
         |    turtle.pendown()
         |    for _ in range(4):
         |        turtle.forward(size)
         |        turtle.left(90)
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
      s"""|import turtle
          |
          |
          |def star(points: int, step: int, length: float) -> None:
          |    for _ in range(points):
          |        turtle.forward(length)
          |        turtle.right(360 * step / points)
          |
          |
          |def main() -> None:
          |    star($n, 7, 200)
          |
          |
          |main()
          |""".stripMargin),
    measured("spirolateral-7-90", "spirolateral", 7)(n =>
      s"""|import turtle
          |
          |
          |def spirolateral(segments: int, angle: float, unit: float) -> None:
          |    for length in range(1, segments + 1):
          |        turtle.forward(length * unit)
          |        turtle.right(angle)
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
      """|import turtle
         |
         |
         |def cross(x: float, y: float, size: float) -> None:
         |    turtle.penup()
         |    turtle.goto(x + 2, y + 2)
         |    turtle.pendown()
         |    turtle.goto(x + size - 2, y + size - 2)
         |    turtle.penup()
         |    turtle.goto(x + 2, y + size - 2)
         |    turtle.pendown()
         |    turtle.goto(x + size - 2, y + 2)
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
      s"""|import turtle
          |
          |
          |def arrowhead(length: float, depth: int, turn: int) -> None:
          |    if depth == 0:
          |        turtle.forward(length)
          |    else:
          |        turtle.left(60 * turn)
          |        arrowhead(length / 2, depth - 1, -turn)
          |        turtle.right(60 * turn)
          |        arrowhead(length / 2, depth - 1, turn)
          |        turtle.right(60 * turn)
          |        arrowhead(length / 2, depth - 1, -turn)
          |        turtle.left(60 * turn)
          |
          |
          |def main() -> None:
          |    arrowhead(320, $n, 1)
          |
          |
          |main()
          |""".stripMargin),
    measured("square-spiral-92-degrees", "squareSpiral", 92)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    length: float = 5
          |    for _ in range(60):
          |        turtle.forward(length)
          |        turtle.left($n)
          |        length = length + 5
          |
          |
          |main()
          |""".stripMargin),
    measured("mystic-rose-7-points", "mysticRose", 7)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    points: int = $n
          |    side: float = 60
          |    xs: list[float] = []
          |    ys: list[float] = []
          |    turtle.penup()
          |    for _ in range(points):
          |        xs.append(turtle.xcor())
          |        ys.append(turtle.ycor())
          |        turtle.forward(side)
          |        turtle.left(360 / points)
          |    for a in range(points):
          |        for b in range(a + 1, points):
          |            turtle.penup()
          |            turtle.goto(xs[a], ys[a])
          |            turtle.pendown()
          |            turtle.goto(xs[b], ys[b])
          |
          |
          |main()
          |""".stripMargin),
    measured("koch-snowflake-depth-3", "kochSnowflake", 3)(n =>
      s"""|import turtle
          |
          |
          |def koch(length: float, depth: int) -> None:
          |    if depth == 0:
          |        turtle.forward(length)
          |    else:
          |        koch(length / 3, depth - 1)
          |        turtle.left(60)
          |        koch(length / 3, depth - 1)
          |        turtle.right(120)
          |        koch(length / 3, depth - 1)
          |        turtle.left(60)
          |        koch(length / 3, depth - 1)
          |
          |
          |def main() -> None:
          |    for _ in range(3):
          |        koch(300, $n)
          |        turtle.right(120)
          |
          |
          |main()
          |""".stripMargin),
    measured("starry-sky-seed-7", "starrySky", 7)(n =>
      s"""|import turtle
          |
          |
          |def star(size: float) -> None:
          |    for _ in range(5):
          |        turtle.forward(size)
          |        turtle.right(144)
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
          |        turtle.penup()
          |        turtle.goto(x, y)
          |        turtle.setheading(0)
          |        turtle.pendown()
          |        star(size)
          |
          |
          |main()
          |""".stripMargin),
    measured("lissajous-figure-2-5", "lissajousFigure", 2, 5)((n, k) =>
      s"""|import math
          |import turtle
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
          |    turtle.penup()
          |    for t in range(0, 361, 2):
          |        turtle.goto(150 * sine($n * t + 90), 150 * sine($k * t))
          |        turtle.pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("dragon-curve-depth-6", "dragonCurve", 6)(n =>
      s"""|import turtle
          |
          |
          |def dragon(length: float, depth: int, turn: int) -> None:
          |    if depth == 0:
          |        turtle.forward(length)
          |    else:
          |        turtle.left(45 * turn)
          |        dragon(length / 1.41421, depth - 1, 1)
          |        turtle.right(90 * turn)
          |        dragon(length / 1.41421, depth - 1, -1)
          |        turtle.left(45 * turn)
          |
          |
          |def main() -> None:
          |    dragon(300, $n, 1)
          |
          |
          |main()
          |""".stripMargin),
    measured("arc-mandala", "arcMandala", 12, 24)((n, k) =>
      s"""|import turtle
          |
          |
          |def petal(radius: float, angle: float) -> None:
          |    for _ in range(2):
          |        turtle.circle(radius, angle)
          |        turtle.left(180 - angle)
          |
          |
          |def ring(petals: int, radius: float, angle: float) -> None:
          |    for _ in range(petals):
          |        petal(radius, angle)
          |        turtle.left(360 / petals)
          |
          |
          |def main() -> None:
          |    ring($n, 160, 60)
          |    ring(12, 110, 70)
          |    ring($k, 60, 90)
          |    turtle.circle(-30)
          |
          |
          |main()
          |""".stripMargin),
    measured("arc-star", "arcStar", 9)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    points: int = $n
          |    for _ in range(points):
          |        turtle.circle(120, 80)
          |        turtle.left(180 - 80 + 360 / points)
          |
          |
          |main()
          |""".stripMargin),
    measured("archimedean-spiral", "archimedeanSpiral", 5)(n =>
      s"""|import math
          |import turtle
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
          |    turtle.penup()
          |    for t in range(0, turns * 360 + 1, 4):
          |        r: float = t / 12
          |        turtle.goto(r * cosine(t), r * sine(t))
          |        turtle.pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("vicsek-cross-depth-3", "vicsekCross", 3)(n =>
      s"""|import turtle
          |
          |
          |def square(x: float, y: float, side: float) -> None:
          |    turtle.penup()
          |    turtle.goto(x, y)
          |    turtle.setheading(0)
          |    turtle.pendown()
          |    for _ in range(4):
          |        turtle.forward(side)
          |        turtle.left(90)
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
      s"""|import turtle
          |
          |
          |def star(points: int, step: int, length: float) -> None:
          |    for _ in range(points):
          |        turtle.forward(length)
          |        turtle.right(360 * step / points)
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
          |import turtle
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
          |    turtle.penup()
          |    for t in range(0, 361, 2):
          |        x: float = (big - small) * cosine(t) + small * cosine((big - small) / small * t)
          |        y: float = (big - small) * sine(t) - small * sine((big - small) / small * t)
          |        turtle.goto(x, y)
          |        turtle.pendown()
          |
          |
          |main()
          |""".stripMargin))
}

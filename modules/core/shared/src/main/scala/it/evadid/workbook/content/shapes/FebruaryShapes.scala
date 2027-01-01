package it.evadid.workbook.content.shapes

import it.evadid.workbook.content.shapes.ShapeExercise.*
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice

/** The shapes of the days of February, in their order. */
private[content] object FebruaryShapes {
  val patterns: Seq[Choice] = Seq(
    measured("levy-curve-depth-6", "levyCurve", 6)(n =>
      s"""|import turtle
          |
          |
          |def levy(length: float, depth: int) -> None:
          |    if depth == 0:
          |        turtle.forward(length)
          |    else:
          |        turtle.left(45)
          |        levy(length / 1.41421, depth - 1)
          |        turtle.right(90)
          |        levy(length / 1.41421, depth - 1)
          |        turtle.left(45)
          |
          |
          |def main() -> None:
          |    levy(200, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("hypocycloid-5-cusps", "hypocycloid", 5)(n =>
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
          |""".stripMargin),
    measured("concentric-polygons-4-corners", "concentricPolygons", 4)(n =>
      s"""|import turtle
          |
          |
          |def polygon(corners: int, side: float) -> None:
          |    for _ in range(corners):
          |        turtle.forward(side)
          |        turtle.left(360 / corners)
          |
          |
          |def main() -> None:
          |    corners: int = $n
          |    for i in range(1, 11):
          |        turtle.penup()
          |        turtle.home()
          |        turtle.right(90)
          |        turtle.forward(i * 14)
          |        turtle.left(90)
          |        turtle.backward(i * 14 * 1)
          |        turtle.pendown()
          |        polygon(corners, i * 14 * 2)
          |
          |
          |main()
          |""".stripMargin),
    measured("string-star-8-threads", "stringStar", 8)(n =>
      s"""|import turtle
          |
          |
          |def line(x1: float, y1: float, x2: float, y2: float) -> None:
          |    turtle.penup()
          |    turtle.goto(x1, y1)
          |    turtle.pendown()
          |    turtle.goto(x2, y2)
          |
          |
          |def main() -> None:
          |    steps: int = $n
          |    size: float = 150
          |    for sx in [1, -1]:
          |        for sy in [1, -1]:
          |            for k in range(steps + 1):
          |                line(0, sy * size * k / steps, sx * size * (steps - k) / steps, 0)
          |
          |
          |main()
          |""".stripMargin),
    measured("maurer-rose-4-31", "maurerRose", 4, 31)((n, k) =>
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
    measured("triangle-rosette", "triangleRosette", 18)(n =>
      s"""|import turtle
          |
          |
          |def triangle(side: float) -> None:
          |    for _ in range(3):
          |        turtle.forward(side)
          |        turtle.left(120)
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        triangle(150)
          |        turtle.left(20)
          |
          |
          |main()
          |""".stripMargin),
    measured("maze-seed-365", "maze", 365)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    size: float = 20
          |    seed: int = $n
          |    for row in range(16):
          |        for col in range(16):
          |            seed = (seed * 75 + 74) % 65537
          |            turtle.penup()
          |            if seed < 32768:
          |                turtle.goto(col * size, row * size)
          |                turtle.pendown()
          |                turtle.goto(col * size + size, row * size + size)
          |            else:
          |                turtle.goto(col * size, row * size + size)
          |                turtle.pendown()
          |                turtle.goto(col * size + size, row * size)
          |
          |
          |main()
          |""".stripMargin),
    measured("times-table-factor-13", "timesTable", 13)(n =>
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
    measured("arc-star-12-arcs", "arcStar", 12)(n =>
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
    measured("whirl-61-degrees", "whirl", 61)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    length: float = 2
          |    for _ in range(120):
          |        turtle.forward(length)
          |        turtle.left($n)
          |        length = length + 2.5
          |
          |
          |main()
          |""".stripMargin),
    measured("terdragon-depth-4", "terdragon", 4)(n =>
      s"""|import turtle
          |
          |
          |def terdragon(length: float, depth: int) -> None:
          |    if depth == 0:
          |        turtle.forward(length)
          |        return
          |    part: float = length / 1.73205
          |    terdragon(part, depth - 1)
          |    turtle.left(120)
          |    terdragon(part, depth - 1)
          |    turtle.right(120)
          |    terdragon(part, depth - 1)
          |
          |
          |def main() -> None:
          |    for _ in range(3):
          |        terdragon(240, $n)
          |        turtle.right(120)
          |
          |
          |main()
          |""".stripMargin),
    measured("circle-of-circles-48-circles", "circleOfCircles", 48)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        turtle.circle(60)
          |        turtle.left(7.5)
          |
          |
          |main()
          |""".stripMargin),
    measured("archimedean-spiral-3-turns", "archimedeanSpiral", 3)(n =>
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
    measured("truchet-tiles-seed-99", "truchetTiles", 99)(n =>
      s"""|import turtle
          |
          |
          |def quarter(x: float, y: float, radius: float, heading: float) -> None:
          |    turtle.penup()
          |    turtle.goto(x, y)
          |    turtle.setheading(heading)
          |    turtle.pendown()
          |    turtle.circle(radius, 90)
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
    measured("star-polygon-9-4", "starPolygon", 9, 4)((n, k) =>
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
          |    star($n, $k, 200)
          |
          |
          |main()
          |""".stripMargin),
    measured("square-spiral-120-degrees", "squareSpiral", 120)(n =>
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
    measured("sierpinski-arrowhead-depth-3", "sierpinskiArrowhead", 3)(n =>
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
    measured("epicycloid-5", "epicycloid", 5)(n =>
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
    recreate("pixel-font-turtle", "pixelFont",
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
         |    letter(["####", ".##.", ".##.", ".##.", ".##."], 0, size)
         |    letter(["#..#", "#..#", "#..#", "#..#", ".##."], 50, size)
         |    letter(["###.", "#..#", "###.", "#.#.", "#..#"], 100, size)
         |    letter(["####", ".##.", ".##.", ".##.", ".##."], 150, size)
         |    letter(["#...", "#...", "#...", "#...", "####"], 200, size)
         |    letter(["####", "#...", "###.", "#...", "####"], 250, size)
         |
         |
         |main()
         |""".stripMargin, Some("TURTLE")),
    measured("square-koch-island-depth-1", "squareKochIsland", 1)(n =>
      s"""|import turtle
          |
          |
          |def minkowski(length: float, depth: int) -> None:
          |    if depth == 0:
          |        turtle.forward(length)
          |        return
          |    part: float = length / 4
          |    minkowski(part, depth - 1)
          |    turtle.left(90)
          |    minkowski(part, depth - 1)
          |    turtle.right(90)
          |    minkowski(part, depth - 1)
          |    turtle.right(90)
          |    minkowski(part, depth - 1)
          |    minkowski(part, depth - 1)
          |    turtle.left(90)
          |    minkowski(part, depth - 1)
          |    turtle.left(90)
          |    minkowski(part, depth - 1)
          |    turtle.right(90)
          |    minkowski(part, depth - 1)
          |
          |
          |def main() -> None:
          |    for _ in range(4):
          |        minkowski(256, $n)
          |        turtle.right(90)
          |
          |
          |main()
          |""".stripMargin),
    measured("star-whirl-medium", "starWhirl", 15)(n =>
      s"""|import turtle
          |
          |
          |def star(length: float) -> None:
          |    for _ in range(5):
          |        turtle.forward(length)
          |        turtle.right(144)
          |
          |
          |def main() -> None:
          |    length: float = 300
          |    for _ in range(30):
          |        star(length)
          |        turtle.forward(length * 0.05)
          |        turtle.left($n)
          |        length = length * 0.9
          |
          |
          |main()
          |""".stripMargin),
    measured("pinwheel-10-wings", "pinwheel", 10)(n =>
      s"""|import turtle
          |
          |
          |def blade(length: float) -> None:
          |    turtle.forward(length)
          |    turtle.left(90)
          |    turtle.forward(length / 2)
          |    turtle.left(153.435)
          |    turtle.forward(length * 1.11803)
          |    turtle.left(116.565)
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        blade(150)
          |        turtle.left(36)
          |
          |
          |main()
          |""".stripMargin),
    recreate("cross-stitch-cat", "crossStitchCat",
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
         |        "#.....#",
         |        "##...##",
         |        "#######",
         |        "#.###.#",
         |        "#######",
         |        ".#####.",
         |        "..###..",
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
    measured("sunflower-90-5-degrees", "sunflower", 90.5)(n =>
      s"""|import math
          |import turtle
          |
          |
          |def main() -> None:
          |    for i in range(1, 400):
          |        turtle.penup()
          |        turtle.home()
          |        turtle.setheading(i * $n)
          |        turtle.forward(7 * math.sqrt(i))
          |        turtle.pendown()
          |        turtle.circle(2 + i / 120)
          |
          |
          |main()
          |""".stripMargin),
    measured("snowflake-fractal-depth-2", "snowflakeFractal", 2)(n =>
      s"""|import turtle
          |
          |
          |def arm(length: float, depth: int) -> None:
          |    if depth == 0:
          |        turtle.forward(length)
          |        turtle.backward(length)
          |        return
          |    turtle.forward(length / 2)
          |    turtle.left(60)
          |    arm(length / 3, depth - 1)
          |    turtle.right(120)
          |    arm(length / 3, depth - 1)
          |    turtle.left(60)
          |    arm(length / 2, depth - 1)
          |    turtle.backward(length / 2)
          |
          |
          |def main() -> None:
          |    for _ in range(6):
          |        arm(160, $n)
          |        turtle.left(60)
          |
          |
          |main()
          |""".stripMargin),
    measured("argyle-size-100", "argyle", 100)(n =>
      s"""|import turtle
          |
          |
          |def line(x1: float, y1: float, x2: float, y2: float) -> None:
          |    turtle.penup()
          |    turtle.goto(x1, y1)
          |    turtle.pendown()
          |    turtle.goto(x2, y2)
          |
          |
          |def dashes(x: float, y: float, heading: float, length: float) -> None:
          |    turtle.penup()
          |    turtle.goto(x, y)
          |    turtle.setheading(heading)
          |    for _ in range(int(length / 8)):
          |        turtle.pendown()
          |        turtle.forward(4)
          |        turtle.penup()
          |        turtle.forward(4)
          |
          |
          |def main() -> None:
          |    size: float = 300
          |    step: float = $n
          |    for k in range(-3, 4):
          |        c: float = k * step
          |        line(max(c, 0), max(-c, 0), min(size, size + c), min(size, size - c))
          |        line(max(0, c), min(size, size + c), min(size, size + c), max(0, c))
          |    for k in range(-3, 4):
          |        c: float = k * step + step / 2
          |        x0: float = max(c, 0)
          |        y0: float = max(-c, 0)
          |        dashes(x0, y0, 45, (size - abs(c)) * 1.41421)
          |        dashes(max(0, c), min(size, size + c), 315, (size - abs(c)) * 1.41421)
          |
          |
          |main()
          |""".stripMargin),
    measured("lissajous-figure-3-2", "lissajousFigure", 3, 2)((n, k) =>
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
    measured("polygon-rosette-triangles", "polygonRosette", 3)(n =>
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
          |    for _ in range(24):
          |        polygon($n, 120)
          |        turtle.left(15)
          |
          |
          |main()
          |""".stripMargin))
}

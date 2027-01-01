package it.evadid.workbook.content.shapes

import it.evadid.workbook.content.shapes.ShapeExercise.*
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice

/** The shapes of the days of June, in their order. */
private[content] object JuneShapes {
  val patterns: Seq[Choice] = Seq(
    measured("lissajous-figure-4-5", "lissajousFigure", 4, 5)((n, k) =>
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
    measured("eight-star-tiling-spacing-1-6", "eightStarTiling", 1.6)(n =>
      s"""|import turtle
          |
          |
          |def square_around(cx: float, cy: float, side: float, heading: float) -> None:
          |    turtle.penup()
          |    turtle.goto(cx, cy)
          |    turtle.setheading(heading + 225)
          |    turtle.forward(side * 0.70711)
          |    turtle.setheading(heading)
          |    turtle.pendown()
          |    for _ in range(4):
          |        turtle.forward(side)
          |        turtle.left(90)
          |
          |
          |def eight_star(cx: float, cy: float, side: float) -> None:
          |    square_around(cx, cy, side, 0)
          |    square_around(cx, cy, side, 45)
          |
          |
          |def main() -> None:
          |    side: float = 50
          |    spacing: float = side * $n
          |    for row in range(5):
          |        for col in range(5):
          |            eight_star(col * spacing, row * spacing, side)
          |
          |
          |main()
          |""".stripMargin),
    measured("hilbert-curve-depth-4", "hilbertCurve", 4)(n =>
      s"""|import turtle
          |
          |
          |def hilbert(depth: int, angle: float, step: float) -> None:
          |    if depth == 0:
          |        return
          |    turtle.right(angle)
          |    hilbert(depth - 1, -angle, step)
          |    turtle.forward(step)
          |    turtle.left(angle)
          |    hilbert(depth - 1, angle, step)
          |    turtle.forward(step)
          |    hilbert(depth - 1, angle, step)
          |    turtle.left(angle)
          |    turtle.forward(step)
          |    hilbert(depth - 1, -angle, step)
          |    turtle.right(angle)
          |
          |
          |def main() -> None:
          |    hilbert($n, 90, 20)
          |
          |
          |main()
          |""".stripMargin),
    measured("spider-web", "spiderWeb", 12)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    spokes: int = $n
          |    rings: int = 8
          |    for _ in range(spokes):
          |        turtle.forward(160)
          |        turtle.backward(160)
          |        turtle.left(360 / spokes)
          |    for ring in range(1, rings + 1):
          |        radius: float = ring * 20
          |        turtle.penup()
          |        turtle.home()
          |        turtle.forward(radius)
          |        turtle.left(90 + 180 / spokes)
          |        turtle.pendown()
          |        side: float = 2 * radius * 0.25882
          |        for _ in range(spokes):
          |            turtle.forward(side)
          |            turtle.left(360 / spokes)
          |
          |
          |main()
          |""".stripMargin),
    measured("rose-curve-3", "roseCurve", 3)(n =>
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
          |    k: int = $n
          |    turtle.penup()
          |    for t in range(0, 361, 1):
          |        r: float = 150 * cosine(k * t)
          |        turtle.goto(r * cosine(t), r * sine(t))
          |        turtle.pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("circle-fractal-depth-2", "circleFractal", 2)(n =>
      s"""|import turtle
          |
          |
          |def ring(x: float, y: float, radius: float) -> None:
          |    turtle.penup()
          |    turtle.goto(x, y - radius)
          |    turtle.setheading(0)
          |    turtle.pendown()
          |    turtle.circle(radius)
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
    recreate("pixel-font-hallo", "pixelFont",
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
         |    letter(["#..#", "#..#", "####", "#..#", "#..#"], 0, size)
         |    letter([".##.", "#..#", "####", "#..#", "#..#"], 50, size)
         |    letter(["#...", "#...", "#...", "#...", "####"], 100, size)
         |    letter(["#...", "#...", "#...", "#...", "####"], 150, size)
         |    letter(["####", "#..#", "#..#", "#..#", "####"], 200, size)
         |
         |
         |main()
         |""".stripMargin, Some("HALLO")),
    measured("spirolateral-10-120", "spirolateral", 10)(n =>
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
          |    for _ in range(3):
          |        spirolateral($n, 120, 10)
          |
          |
          |main()
          |""".stripMargin),
    measured("concentric-polygons-8-corners", "concentricPolygons", 8)(n =>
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
          |        turtle.backward(i * 14 * 0.41421)
          |        turtle.pendown()
          |        polygon(corners, i * 14 * 0.82843)
          |
          |
          |main()
          |""".stripMargin),
    measured("wave-blossom", "waveBlossom", 7)(n =>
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
          |    petals: int = $n
          |    turtle.penup()
          |    for t in range(0, 361, 2):
          |        r: float = 120 + 30 * sine(petals * t)
          |        turtle.goto(r * cosine(t), r * sine(t))
          |        turtle.pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("h-tree-depth-3", "hTree", 3)(n =>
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
          |def h_tree(x: float, y: float, length: float, depth: int) -> None:
          |    if depth == 0:
          |        return
          |    half: float = length / 2
          |    line(x - half, y, x + half, y)
          |    line(x - half, y - half, x - half, y + half)
          |    line(x + half, y - half, x + half, y + half)
          |    for tip_x in [x - half, x + half]:
          |        for tip_y in [y - half, y + half]:
          |            h_tree(tip_x, tip_y, length / 2, depth - 1)
          |
          |
          |def main() -> None:
          |    h_tree(0, 0, 200, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("square-whirl", "squareWhirl", 25)(n =>
      s"""|import turtle
          |
          |
          |def whirl(size: float, turn: int) -> None:
          |    side: float = size
          |    for _ in range($n):
          |        for _ in range(4):
          |            turtle.forward(side)
          |            turtle.left(90 * turn)
          |        turtle.forward(side * 0.1)
          |        turtle.left(6.34 * turn)
          |        side = side * 0.9055
          |
          |
          |def main() -> None:
          |    size: float = 120
          |    for row in range(2):
          |        for col in range(2):
          |            turtle.penup()
          |            turtle.setheading(0)
          |            if (row + col) % 2 == 0:
          |                turtle.goto(col * size, row * size)
          |                turtle.pendown()
          |                whirl(size, 1)
          |            else:
          |                turtle.goto(col * size, row * size + size)
          |                turtle.pendown()
          |                whirl(size, -1)
          |
          |
          |main()
          |""".stripMargin),
    measured("string-triangle-25-threads", "stringTriangle", 25)(n =>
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
          |    xs: list[float] = [0, 300, 150]
          |    ys: list[float] = [0, 0, 259.8]
          |    steps: int = $n
          |    for corner in range(3):
          |        a: int = corner
          |        b: int = (corner + 1) % 3
          |        c: int = (corner + 2) % 3
          |        for k in range(steps + 1):
          |            t: float = k / steps
          |            line(xs[a] + t * (xs[b] - xs[a]), ys[a] + t * (ys[b] - ys[a]),
          |                 xs[b] + t * (xs[c] - xs[b]), ys[b] + t * (ys[c] - ys[b]))
          |
          |
          |main()
          |""".stripMargin),
    recreate("row-of-stars", "rowOfStars",
      """|import turtle
         |
         |
         |def star(points: int, length: float) -> None:
         |    for _ in range(points):
         |        turtle.forward(length)
         |        turtle.right(180 - 180 / points)
         |
         |
         |def main() -> None:
         |    size: float = 30
         |    for points in [5, 7, 9, 11, 13]:
         |        star(points, size)
         |        turtle.penup()
         |        turtle.forward(size + 20)
         |        turtle.pendown()
         |        size = size + 15
         |
         |
         |main()
         |""".stripMargin),
    measured("logarithmic-spiral-narrow", "logarithmicSpiral", 5)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    length: float = 0.4
          |    for _ in range(400):
          |        turtle.forward(length)
          |        turtle.left($n)
          |        length = length * 1.012
          |
          |
          |main()
          |""".stripMargin),
    measured("truchet-tiles-seed-31415", "truchetTiles", 31415)(n =>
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
    measured("star-whirl-narrow", "starWhirl", 6)(n =>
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
    measured("cesaro-square-depth-3", "cesaroSquare", 3)(n =>
      s"""|import turtle
          |
          |
          |def cesaro(length: float, depth: int) -> None:
          |    if depth == 0:
          |        turtle.forward(length)
          |        return
          |    part: float = length / 2.2
          |    cesaro(part, depth - 1)
          |    turtle.left(85)
          |    cesaro(part * 0.6, depth - 1)
          |    turtle.right(170)
          |    cesaro(part * 0.6, depth - 1)
          |    turtle.left(85)
          |    cesaro(part, depth - 1)
          |
          |
          |def main() -> None:
          |    for _ in range(4):
          |        cesaro(300, $n)
          |        turtle.left(90)
          |
          |
          |main()
          |""".stripMargin),
    measured("circle-of-circles", "circleOfCircles", 24)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        turtle.circle(60)
          |        turtle.left(15)
          |
          |
          |main()
          |""".stripMargin),
    measured("whirl", "whirl", 121)(n =>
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
    recreate("hexaflake", "hexaflake",
      """|import turtle
         |
         |
         |def hexagon(x: float, y: float, radius: float) -> None:
         |    turtle.penup()
         |    turtle.goto(x + radius, y)
         |    turtle.setheading(120)
         |    turtle.pendown()
         |    for _ in range(6):
         |        turtle.forward(radius)
         |        turtle.left(60)
         |
         |
         |def flake(x: float, y: float, radius: float, depth: int) -> None:
         |    if depth == 0:
         |        hexagon(x, y, radius)
         |        return
         |    small: float = radius / 3
         |    flake(x, y, small, depth - 1)
         |    for k in range(6):
         |        turtle.penup()
         |        turtle.goto(x, y)
         |        turtle.setheading(k * 60)
         |        turtle.forward(2 * small)
         |        flake(turtle.xcor(), turtle.ycor(), small, depth - 1)
         |
         |
         |def main() -> None:
         |    flake(0, 0, 270, 3)
         |
         |
         |main()
         |""".stripMargin),
    measured("pursuit-curve-4-corners", "pursuitCurve", 4)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    corners: int = $n
          |    side: float = 250
          |    for _ in range(40):
          |        for _ in range(corners):
          |            turtle.forward(side)
          |            turtle.left(360 / corners)
          |        turtle.forward(side * 0.08)
          |        turtle.left(4)
          |        side = side * 0.935
          |
          |
          |main()
          |""".stripMargin),
    measured("circle-grid", "circleGrid", 5)(n =>
      s"""|import turtle
          |
          |
          |def ring(x: float, y: float, radius: float) -> None:
          |    turtle.penup()
          |    turtle.goto(x, y - radius)
          |    turtle.setheading(0)
          |    turtle.pendown()
          |    turtle.circle(radius)
          |
          |
          |def main() -> None:
          |    radius: float = 40
          |    for row in range($n):
          |        for col in range($n):
          |            ring(col * radius, row * radius, radius)
          |
          |
          |main()
          |""".stripMargin),
    measured("arc-star-5-arcs", "arcStar", 5)(n =>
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
    recreate("heart", "heart",
      """|import turtle
         |
         |
         |def main() -> None:
         |    turtle.left(45)
         |    turtle.forward(150)
         |    turtle.circle(75, 180)
         |    turtle.right(90)
         |    turtle.circle(75, 180)
         |    turtle.forward(150)
         |
         |
         |main()
         |""".stripMargin),
    measured("string-star", "stringStar", 16)(n =>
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
    measured("star-ornament-8-points", "starOrnament", 8)(n =>
      s"""|import turtle
          |
          |
          |def star(points: int, step: int, radius: float) -> None:
          |    xs: list[float] = []
          |    ys: list[float] = []
          |    for i in range(points):
          |        turtle.penup()
          |        turtle.home()
          |        turtle.setheading(90 + i * 360 / points)
          |        turtle.forward(radius)
          |        xs.append(turtle.xcor())
          |        ys.append(turtle.ycor())
          |    turtle.penup()
          |    turtle.goto(xs[0], ys[0])
          |    turtle.pendown()
          |    for i in range(1, points + 1):
          |        k: int = i * step % points
          |        turtle.goto(xs[k], ys[k])
          |
          |
          |def main() -> None:
          |    star($n, 3, 150)
          |    star($n, 1, 150)
          |    star($n, 2, 110)
          |    star(${n / 2}, 1, 50)
          |
          |
          |main()
          |""".stripMargin),
    measured("polygon-spiral-octagons", "polygonSpiral", 8)(n =>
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
          |    side: float = 200
          |    for _ in range(20):
          |        polygon($n, side)
          |        turtle.forward(side / 4)
          |        turtle.left(10)
          |        side = side * 0.9
          |
          |
          |main()
          |""".stripMargin),
    recreate("cross-stitch-house", "crossStitchHouse",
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
         |        "....#....",
         |        "...###...",
         |        "..#####..",
         |        ".#######.",
         |        "#########",
         |        ".#.....#.",
         |        ".#.##..#.",
         |        ".#.##..#.",
         |        ".#######.",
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
    measured("maurer-rose-5-13", "maurerRose", 5, 13)((n, k) =>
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
          |""".stripMargin))
}

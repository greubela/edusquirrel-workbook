package it.evadid.workbook.content.shapes

import it.evadid.workbook.content.shapes.ShapeExercise.*
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice

/** The shapes of the days of December, in their order. */
private[content] object DecemberShapes {
  val patterns: Seq[Choice] = Seq(
    recreate("cross-stitch-rocket", "crossStitchRocket",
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
         |        "...#...",
         |        "..###..",
         |        "..#.#..",
         |        "..###..",
         |        "..###..",
         |        ".#####.",
         |        "##.#.##",
         |        "#..#..#",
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
    measured("three-branch-tree", "threeBranchTree", 6)(n =>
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
    measured("semicircle-spiral-30", "semicircleSpiral", 30)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    radius: float = 5
          |    for _ in range($n):
          |        turtle.circle(radius, 180)
          |        radius = radius + 2
          |
          |
          |main()
          |""".stripMargin),
    recreate("pixel-font", "pixelFont",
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
         |    letter(["####", "#...", "###.", "#...", "####"], 50, size)
         |    letter(["#...", "#...", "#...", "#...", "####"], 100, size)
         |    letter(["#...", "#...", "#...", "#...", "####"], 150, size)
         |    letter(["####", "#..#", "#..#", "#..#", "####"], 200, size)
         |
         |
         |main()
         |""".stripMargin, Some("HELLO")),
    measured("star-wreath-12-stars", "starWreath", 12)(n =>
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
          |    for _ in range($n):
          |        star(70)
          |        turtle.penup()
          |        turtle.forward(70)
          |        turtle.pendown()
          |        turtle.right(30)
          |
          |
          |main()
          |""".stripMargin),
    measured("square-koch-island-depth-3", "squareKochIsland", 3)(n =>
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
    measured("wave-blossom-3-waves", "waveBlossom", 3)(n =>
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
    measured("truchet-tiles-seed-1219", "truchetTiles", 1219)(n =>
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
    measured("circle-of-circles-36-circles", "circleOfCircles", 36)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        turtle.circle(60)
          |        turtle.left(10)
          |
          |
          |main()
          |""".stripMargin),
    measured("square-spiral-89-degrees", "squareSpiral", 89)(n =>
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
    measured("snowflake-fractal", "snowflakeFractal", 3)(n =>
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
    measured("epicycloid-4", "epicycloid", 4)(n =>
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
    measured("pointed-star-7-points", "pointedStar", 7)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        turtle.forward(200)
          |        turtle.right(154.2857)
          |
          |
          |main()
          |""".stripMargin),
    measured("starry-sky-seed-2026", "starrySky", 2026)(n =>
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
    measured("snail-frieze", "snailFrieze", 8)(n =>
      s"""|import turtle
          |
          |
          |def snail(turns: int) -> None:
          |    radius: float = 3
          |    for _ in range(turns):
          |        turtle.circle(radius, 180)
          |        radius = radius + 3
          |
          |
          |def main() -> None:
          |    for i in range(6):
          |        turtle.penup()
          |        turtle.goto(i * 60, 0)
          |        turtle.setheading(90)
          |        turtle.pendown()
          |        snail($n)
          |
          |
          |main()
          |""".stripMargin),
    measured("triangle-rosette-9-triangles", "triangleRosette", 9)(n =>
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
          |        turtle.left(40)
          |
          |
          |main()
          |""".stripMargin),
    measured("terdragon-depth-3", "terdragon", 3)(n =>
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
    measured("hypocycloid", "hypocycloid", 4)(n =>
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
    measured("leaf-wreath-12-leaves", "leafWreath", 12)(n =>
      s"""|import turtle
          |
          |
          |def leaf(size: float) -> None:
          |    turtle.circle(size, 90)
          |    turtle.left(90)
          |    turtle.circle(size, 90)
          |    turtle.left(90)
          |
          |
          |def main() -> None:
          |    leaves: int = $n
          |    for _ in range(leaves):
          |        turtle.penup()
          |        turtle.forward(4)
          |        turtle.pendown()
          |        turtle.circle(140, 360 / leaves / 2)
          |        turtle.right(45)
          |        leaf(30)
          |        turtle.left(45)
          |        turtle.circle(140, 360 / leaves / 2)
          |
          |
          |main()
          |""".stripMargin),
    measured("maurer-rose-5-97", "maurerRose", 5, 97)((n, k) =>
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
    measured("maze-seed-99", "maze", 99)(n =>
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
    measured("whirl-91-degrees", "whirl", 91)(n =>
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
    measured("arc-blossom-6-leaves", "arcBlossom", 6)(n =>
      s"""|import turtle
          |
          |
          |def arc(radius: float, angle: float) -> None:
          |    steps: int = int(angle / 5)
          |    step_length: float = 2 * 3.14159 * radius * 5 / 360
          |    for _ in range(steps):
          |        turtle.forward(step_length)
          |        turtle.left(5)
          |
          |
          |def petal(radius: float) -> None:
          |    for _ in range(2):
          |        arc(radius, 90)
          |        turtle.left(90)
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        petal(120)
          |        turtle.left(60)
          |
          |
          |main()
          |""".stripMargin),
    measured("pythagoras-tree-depth-4", "pythagorasTree", 4)(n =>
      s"""|import turtle
          |
          |
          |def square(side: float) -> None:
          |    for _ in range(4):
          |        turtle.forward(side)
          |        turtle.left(90)
          |
          |
          |def pythagoras(side: float, depth: int) -> None:
          |    square(side)
          |    if depth == 0:
          |        return
          |    small: float = side * 0.70711
          |    turtle.left(90)
          |    turtle.penup()
          |    turtle.forward(side)
          |    turtle.pendown()
          |    turtle.right(45)
          |    pythagoras(small, depth - 1)
          |    turtle.penup()
          |    turtle.forward(small)
          |    turtle.right(90)
          |    turtle.pendown()
          |    pythagoras(small, depth - 1)
          |    turtle.left(90)
          |    turtle.penup()
          |    turtle.backward(small)
          |    turtle.left(45)
          |    turtle.backward(side)
          |    turtle.pendown()
          |    turtle.right(90)
          |
          |
          |def main() -> None:
          |    pythagoras(70, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("lissajous-figure-5-6", "lissajousFigure", 5, 6)((n, k) =>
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
    measured("arc-star-7-arcs", "arcStar", 7)(n =>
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
    measured("sierpinski-arrowhead-depth-7", "sierpinskiArrowhead", 7)(n =>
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
    measured("spirolateral-13-90", "spirolateral", 13)(n =>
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
          |        spirolateral($n, 90, 8)
          |
          |
          |main()
          |""".stripMargin),
    measured("concentric-polygons", "concentricPolygons", 6)(n =>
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
          |        turtle.backward(i * 14 * 0.57735)
          |        turtle.pendown()
          |        polygon(corners, i * 14 * 1.1547)
          |
          |
          |main()
          |""".stripMargin),
    measured("circle-grid-denser", "circleGrid", 7)(n =>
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
          |    radius: float = 28
          |    for row in range($n):
          |        for col in range($n):
          |            ring(col * radius, row * radius, radius)
          |
          |
          |main()
          |""".stripMargin),
    measured("times-table-factor-4", "timesTable", 4)(n =>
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
          |""".stripMargin))
}

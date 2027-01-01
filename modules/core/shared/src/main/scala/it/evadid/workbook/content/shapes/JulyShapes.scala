package it.evadid.workbook.content.shapes

import it.evadid.workbook.content.shapes.ShapeExercise.*
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice

/** The shapes of the days of July, in their order. */
private[content] object JulyShapes {
  val patterns: Seq[Choice] = Seq(
    measured("leaf-wreath", "leafWreath", 18)(n =>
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
    measured("lissajous-figure-5-4", "lissajousFigure", 5, 4)((n, k) =>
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
    measured("star-fractal", "starFractal", 2)(n =>
      s"""|import turtle
          |
          |
          |def star(size: float, depth: int) -> None:
          |    for _ in range(5):
          |        turtle.forward(size)
          |        if depth > 0:
          |            turtle.right(36 + 180)
          |            star(size * 0.35, depth - 1)
          |            turtle.left(36 + 180)
          |        turtle.right(144)
          |
          |
          |def main() -> None:
          |    star(240, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("mystic-rose-21-points", "mysticRose", 21)(n =>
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
    measured("sunflower-137-3-degrees", "sunflower", 137.3)(n =>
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
    measured("sierpinski-arrowhead", "sierpinskiArrowhead", 6)(n =>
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
    measured("star-polygon-18-5", "starPolygon", 18)(n =>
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
          |    star($n, 5, 200)
          |
          |
          |main()
          |""".stripMargin),
    measured("times-table-factor-21", "timesTable", 21)(n =>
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
    measured("square-koch-island", "squareKochIsland", 2)(n =>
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
    measured("argyle", "argyle", 60)(n =>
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
          |        turtle.right(45)
          |
          |
          |main()
          |""".stripMargin),
    measured("snail-frieze-short", "snailFrieze", 5)(n =>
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
    recreate("plus-tiling", "plusTiling",
      """|import turtle
         |
         |
         |def plus(x: float, y: float, size: float) -> None:
         |    turtle.penup()
         |    turtle.goto(x, y)
         |    turtle.setheading(0)
         |    turtle.pendown()
         |    for _ in range(4):
         |        turtle.forward(size)
         |        turtle.left(90)
         |        turtle.forward(size)
         |        turtle.right(90)
         |        turtle.forward(size)
         |        turtle.left(90)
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
      s"""|import turtle
          |
          |
          |def twig(length: float) -> None:
          |    turtle.left($n)
          |    turtle.forward(length)
          |    turtle.backward(length)
          |    turtle.right(${2 * n})
          |    turtle.forward(length)
          |    turtle.backward(length)
          |    turtle.left($n)
          |
          |
          |def arm(length: float) -> None:
          |    for _ in range(3):
          |        turtle.forward(length / 3)
          |        twig(length / 4)
          |    turtle.forward(length / 4)
          |    turtle.backward(length + length / 4)
          |
          |
          |def main() -> None:
          |    for _ in range(6):
          |        arm(150)
          |        turtle.left(60)
          |
          |
          |main()
          |""".stripMargin),
    measured("epicycloid-9", "epicycloid", 9)(n =>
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
    measured("levy-curve", "levyCurve", 10)(n =>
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
    measured("gear", "gear", 16)(n =>
      s"""|import turtle
          |
          |
          |def tooth(size: float) -> None:
          |    turtle.left(90)
          |    turtle.forward(size)
          |    turtle.right(90)
          |    turtle.forward(size)
          |    turtle.right(90)
          |    turtle.forward(size)
          |    turtle.left(90)
          |
          |
          |def main() -> None:
          |    teeth: int = $n
          |    for _ in range(teeth):
          |        tooth(20)
          |        turtle.forward(20)
          |        turtle.left(360 / teeth)
          |
          |
          |main()
          |""".stripMargin),
    measured("circles-on-a-spiral", "circlesOnASpiral", 25)(n =>
      s"""|import math
          |import turtle
          |
          |
          |def main() -> None:
          |    for i in range(1, 60):
          |        turtle.penup()
          |        turtle.home()
          |        turtle.setheading(i * $n)
          |        turtle.forward(4 * i)
          |        turtle.right(90)
          |        turtle.pendown()
          |        turtle.circle(math.sqrt(i) * 2.5)
          |
          |
          |main()
          |""".stripMargin),
    measured("arc-mandala-version-b", "arcMandala", 8)(n =>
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
          |    ring($n, 160, 80)
          |    ring(16, 100, 50)
          |    ring(24, 60, 90)
          |    turtle.circle(-30)
          |
          |
          |main()
          |""".stripMargin),
    measured("gosper-curve-depth-4", "gosperCurve", 4)(n =>
      s"""|import turtle
          |
          |
          |def gosper_a(length: float, depth: int) -> None:
          |    if depth == 0:
          |        turtle.forward(length)
          |        return
          |    gosper_a(length, depth - 1)
          |    turtle.left(60)
          |    gosper_b(length, depth - 1)
          |    turtle.left(120)
          |    gosper_b(length, depth - 1)
          |    turtle.right(60)
          |    gosper_a(length, depth - 1)
          |    turtle.right(120)
          |    gosper_a(length, depth - 1)
          |    gosper_a(length, depth - 1)
          |    turtle.right(60)
          |    gosper_b(length, depth - 1)
          |    turtle.left(60)
          |
          |
          |def gosper_b(length: float, depth: int) -> None:
          |    if depth == 0:
          |        turtle.forward(length)
          |        return
          |    turtle.right(60)
          |    gosper_a(length, depth - 1)
          |    turtle.left(60)
          |    gosper_b(length, depth - 1)
          |    gosper_b(length, depth - 1)
          |    turtle.left(120)
          |    gosper_b(length, depth - 1)
          |    turtle.left(60)
          |    gosper_a(length, depth - 1)
          |    turtle.right(120)
          |    gosper_a(length, depth - 1)
          |    turtle.right(60)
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
    measured("star-polygon-14-3", "starPolygon", 14)(n =>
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
          |    star($n, 3, 200)
          |
          |
          |main()
          |""".stripMargin),
    recreate("koch-snowflake-square", "kochSquare",
      """|import turtle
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
         |    for _ in range(4):
         |        koch(300, 3)
         |        turtle.right(90)
         |
         |
         |main()
         |""".stripMargin),
    measured("square-spiral-91-degrees", "squareSpiral", 91)(n =>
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
    measured("arc-blossom-10-leaves", "arcBlossom", 10)(n =>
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
          |        turtle.left(36)
          |
          |
          |main()
          |""".stripMargin),
    measured("truchet-tiles-seed-365", "truchetTiles", 365)(n =>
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
    measured("spirograph-3", "spirograph", 3)(n =>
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
          |    small: float = big / $n
          |    pen: float = 80
          |    turtle.penup()
          |    for step in range(0, 1 * 360 + 1, 3):
          |        rolled: float = (big - small) / small * step
          |        x: float = (big - small) * sine(step + 90) + pen * sine(rolled + 90)
          |        y: float = (big - small) * sine(step) - pen * sine(rolled)
          |        turtle.goto(x, y)
          |        turtle.pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("square-flower", "squareFlower", 36)(n =>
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
          |        turtle.left(10)
          |
          |
          |main()
          |""".stripMargin),
    measured("three-branch-tree-depth-4", "threeBranchTree", 4)(n =>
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
    measured("maurer-rose-6-71", "maurerRose", 6, 71)((n, k) =>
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
    recreate("pixel-font-python", "pixelFont",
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

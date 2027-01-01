package it.evadid.workbook.content.shapes

import it.evadid.workbook.content.shapes.ShapeExercise.*
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice

/** The shapes of the days of November, in their order. */
private[content] object NovemberShapes {
  val patterns: Seq[Choice] = Seq(
    measured("arc-wreath-8-arcs", "arcWreath", 8)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        turtle.circle(80, 180)
          |        turtle.left(180 - 45)
          |
          |
          |main()
          |""".stripMargin),
    measured("pursuit-curve-6-corners", "pursuitCurve", 6)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    corners: int = $n
          |    side: float = 150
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
    measured("fractal-tree-factor-0-65", "fractalTree", 25, 65)((n, k) =>
      s"""|import turtle
          |
          |
          |def tree(length: float, depth: int) -> None:
          |    if depth == 0:
          |        return
          |    turtle.forward(length)
          |    turtle.left($n)
          |    tree(length * 0.$k, depth - 1)
          |    turtle.right(${2 * n})
          |    tree(length * 0.$k, depth - 1)
          |    turtle.left($n)
          |    turtle.penup()
          |    turtle.backward(length)
          |    turtle.pendown()
          |
          |
          |def main() -> None:
          |    turtle.left(90)
          |    tree(110, 9)
          |
          |
          |main()
          |""".stripMargin),
    measured("concentric-polygons-5-corners", "concentricPolygons", 5)(n =>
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
          |        turtle.backward(i * 14 * 0.72654)
          |        turtle.pendown()
          |        polygon(corners, i * 14 * 1.45309)
          |
          |
          |main()
          |""".stripMargin),
    measured("maurer-rose-3-59", "maurerRose", 3, 59)((n, k) =>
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
    recreate("cross-stitch-butterfly", "crossStitchButterfly",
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
         |        "##.....##",
         |        "###...###",
         |        "####.####",
         |        ".#######.",
         |        "...###...",
         |        ".#######.",
         |        "####.####",
         |        "###...###",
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
    measured("arc-blossom", "arcBlossom", 8)(n =>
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
          |        turtle.left(45)
          |
          |
          |main()
          |""".stripMargin),
    measured("sunflower-137-7-degrees", "sunflower", 137.7)(n =>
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
    measured("eight-star-tiling-spacing-1-2", "eightStarTiling", 1.2)(n =>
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
    measured("h-tree", "hTree", 4)(n =>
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
    measured("archimedean-spiral-12-turns", "archimedeanSpiral", 12)(n =>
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
    measured("string-star-24-threads", "stringStar", 24)(n =>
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
    measured("sierpinski-triangle", "sierpinskiTriangle", 5)(n =>
      s"""|import turtle
          |
          |
          |def sierpinski(length: float, depth: int) -> None:
          |    if depth == 0:
          |        for _ in range(3):
          |            turtle.forward(length)
          |            turtle.left(120)
          |    else:
          |        sierpinski(length / 2, depth - 1)
          |        turtle.forward(length / 2)
          |        sierpinski(length / 2, depth - 1)
          |        turtle.backward(length / 2)
          |        turtle.left(60)
          |        turtle.forward(length / 2)
          |        turtle.right(60)
          |        sierpinski(length / 2, depth - 1)
          |        turtle.left(60)
          |        turtle.backward(length / 2)
          |        turtle.right(60)
          |
          |
          |def main() -> None:
          |    sierpinski(320, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("gear-10-teeth", "gear", 10)(n =>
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
    measured("times-table-factor-9", "timesTable", 9)(n =>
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
    measured("cesaro-square", "cesaroSquare", 4)(n =>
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
    measured("soap-bubbles-seed-2026", "soapBubbles", 2026)(n =>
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
          |    seed: int = $n
          |    for _ in range(45):
          |        seed = (seed * 75 + 74) % 65537
          |        x: float = seed % 300
          |        seed = (seed * 75 + 74) % 65537
          |        y: float = seed % 300
          |        seed = (seed * 75 + 74) % 65537
          |        radius: float = 5 + seed % 35
          |        ring(x, y, radius)
          |        ring(x + radius * 0.3, y + radius * 0.3, radius * 0.25)
          |
          |
          |main()
          |""".stripMargin),
    measured("whirl-100-degrees", "whirl", 100)(n =>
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
    recreate("willow", "willow",
      """|import turtle
         |
         |
         |def branch(length: float, depth: int) -> None:
         |    if depth == 0:
         |        return
         |    turtle.forward(length)
         |    turtle.left(32)
         |    branch(length * 0.5, depth - 1)
         |    turtle.right(50)
         |    branch(length * 0.72, depth - 1)
         |    turtle.left(18)
         |    turtle.penup()
         |    turtle.backward(length)
         |    turtle.pendown()
         |
         |
         |def main() -> None:
         |    turtle.left(90)
         |    branch(100, 10)
         |
         |
         |main()
         |""".stripMargin),
    measured("nested-polygons", "nestedPolygons", 10)(n =>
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
    measured("zigzag-spiral", "zigzagSpiral", 91)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    length: float = 10
          |    for i in range(80):
          |        turtle.left(30)
          |        turtle.forward(length / 2)
          |        turtle.right(60)
          |        turtle.forward(length / 2)
          |        turtle.left(30)
          |        turtle.left($n)
          |        length = length + 2
          |
          |
          |main()
          |""".stripMargin),
    measured("vicsek-cross", "vicsekCross", 4)(n =>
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
    measured("square-flower-18-squares", "squareFlower", 18)(n =>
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
          |        turtle.left(20)
          |
          |
          |main()
          |""".stripMargin),
    measured("rose-curve-9", "roseCurve", 9)(n =>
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
    measured("moire-circles", "moireCircles", 40)(n =>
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
          |    for i in range(1, 21):
          |        ring(0, 0, i * 8)
          |        ring($n, 0, i * 8)
          |
          |
          |main()
          |""".stripMargin),
    measured("star-polygon-8-3", "starPolygon", 8)(n =>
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
    measured("spirograph-30", "spirograph", 30)(n =>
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
          |    small: float = big * 7 / $n
          |    pen: float = 45
          |    turtle.penup()
          |    for step in range(0, 7 * 360 + 1, 6):
          |        rolled: float = (big - small) / small * step
          |        x: float = (big - small) * sine(step + 90) + pen * sine(rolled + 90)
          |        y: float = (big - small) * sine(step) - pen * sine(rolled)
          |        turtle.goto(x, y)
          |        turtle.pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("gosper-curve-depth-2", "gosperCurve", 2)(n =>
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
          |    gosper_a(30, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("spider-web-8-spokes", "spiderWeb", 8)(n =>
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
          |        side: float = 2 * radius * 0.38268
          |        for _ in range(spokes):
          |            turtle.forward(side)
          |            turtle.left(360 / spokes)
          |
          |
          |main()
          |""".stripMargin),
    measured("logarithmic-spiral", "logarithmicSpiral", 10)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    length: float = 1
          |    for _ in range(140):
          |        turtle.forward(length)
          |        turtle.left($n)
          |        length = length * 1.03
          |
          |
          |main()
          |""".stripMargin))
}

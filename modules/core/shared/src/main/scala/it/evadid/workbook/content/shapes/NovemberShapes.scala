package it.evadid.workbook.content.shapes

import it.evadid.workbook.content.shapes.ShapeExercise.*
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice

/** The shapes of the days of November, in their order. */
private[content] object NovemberShapes {
  val patterns: Seq[Choice] = Seq(
    measured("arc-wreath-8-arcs", "arcWreath", 8)(n =>
      s"""|def main() -> None:
          |    for _ in range($n):
          |        circle(80, 180)
          |        left(180 - 45)
          |
          |
          |main()
          |""".stripMargin),
    measured("pursuit-curve-6-corners", "pursuitCurve", 6)(n =>
      s"""|def main() -> None:
          |    corners: int = $n
          |    side: float = 150
          |    for _ in range(40):
          |        for _ in range(corners):
          |            forward(side)
          |            left(360 / corners)
          |        forward(side * 0.08)
          |        left(4)
          |        side = side * 0.935
          |
          |
          |main()
          |""".stripMargin),
    measured("fractal-tree-factor-0-65", "fractalTree", 25, 65)((n, k) =>
      s"""|def tree(length: float, depth: int) -> None:
          |    if depth == 0:
          |        return
          |    forward(length)
          |    left($n)
          |    tree(length * 0.$k, depth - 1)
          |    right(${2 * n})
          |    tree(length * 0.$k, depth - 1)
          |    left($n)
          |    penup()
          |    backward(length)
          |    pendown()
          |
          |
          |def main() -> None:
          |    left(90)
          |    tree(110, 9)
          |
          |
          |main()
          |""".stripMargin),
    measured("concentric-polygons-5-corners", "concentricPolygons", 5)(n =>
      s"""|def polygon(corners: int, side: float) -> None:
          |    for _ in range(corners):
          |        forward(side)
          |        left(360 / corners)
          |
          |
          |def main() -> None:
          |    corners: int = $n
          |    for i in range(1, 11):
          |        penup()
          |        home()
          |        right(90)
          |        forward(i * 14)
          |        left(90)
          |        backward(i * 14 * 0.72654)
          |        pendown()
          |        polygon(corners, i * 14 * 1.45309)
          |
          |
          |main()
          |""".stripMargin),
    measured("maurer-rose-3-59", "maurerRose", 3, 59)((n, k) =>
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
    recreate("cross-stitch-butterfly", "crossStitchButterfly",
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
          |        left(45)
          |
          |
          |main()
          |""".stripMargin),
    measured("sunflower-137-7-degrees", "sunflower", 137.7)(n =>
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
    measured("eight-star-tiling-spacing-1-2", "eightStarTiling", 1.2)(n =>
      s"""|def square_around(cx: float, cy: float, side: float, heading: float) -> None:
          |    penup()
          |    goto(cx, cy)
          |    setheading(heading + 225)
          |    forward(side * 0.70711)
          |    setheading(heading)
          |    pendown()
          |    for _ in range(4):
          |        forward(side)
          |        left(90)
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
      s"""|def line(x1: float, y1: float, x2: float, y2: float) -> None:
          |    penup()
          |    goto(x1, y1)
          |    pendown()
          |    goto(x2, y2)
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
    measured("string-star-24-threads", "stringStar", 24)(n =>
      s"""|def line(x1: float, y1: float, x2: float, y2: float) -> None:
          |    penup()
          |    goto(x1, y1)
          |    pendown()
          |    goto(x2, y2)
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
      s"""|def sierpinski(length: float, depth: int) -> None:
          |    if depth == 0:
          |        for _ in range(3):
          |            forward(length)
          |            left(120)
          |    else:
          |        sierpinski(length / 2, depth - 1)
          |        forward(length / 2)
          |        sierpinski(length / 2, depth - 1)
          |        backward(length / 2)
          |        left(60)
          |        forward(length / 2)
          |        right(60)
          |        sierpinski(length / 2, depth - 1)
          |        left(60)
          |        backward(length / 2)
          |        right(60)
          |
          |
          |def main() -> None:
          |    sierpinski(320, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("gear-10-teeth", "gear", 10)(n =>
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
    measured("times-table-factor-9", "timesTable", 9)(n =>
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
    measured("cesaro-square", "cesaroSquare", 4)(n =>
      s"""|def cesaro(length: float, depth: int) -> None:
          |    if depth == 0:
          |        forward(length)
          |        return
          |    part: float = length / 2.2
          |    cesaro(part, depth - 1)
          |    left(85)
          |    cesaro(part * 0.6, depth - 1)
          |    right(170)
          |    cesaro(part * 0.6, depth - 1)
          |    left(85)
          |    cesaro(part, depth - 1)
          |
          |
          |def main() -> None:
          |    for _ in range(4):
          |        cesaro(300, $n)
          |        left(90)
          |
          |
          |main()
          |""".stripMargin),
    measured("soap-bubbles-seed-2026", "soapBubbles", 2026)(n =>
      s"""|def ring(x: float, y: float, radius: float) -> None:
          |    penup()
          |    goto(x, y - radius)
          |    setheading(0)
          |    pendown()
          |    circle(radius)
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
    recreate("willow", "willow",
      """|def branch(length: float, depth: int) -> None:
         |    if depth == 0:
         |        return
         |    forward(length)
         |    left(32)
         |    branch(length * 0.5, depth - 1)
         |    right(50)
         |    branch(length * 0.72, depth - 1)
         |    left(18)
         |    penup()
         |    backward(length)
         |    pendown()
         |
         |
         |def main() -> None:
         |    left(90)
         |    branch(100, 10)
         |
         |
         |main()
         |""".stripMargin),
    measured("nested-polygons", "nestedPolygons", 10)(n =>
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
    measured("zigzag-spiral", "zigzagSpiral", 91)(n =>
      s"""|def main() -> None:
          |    length: float = 10
          |    for i in range(80):
          |        left(30)
          |        forward(length / 2)
          |        right(60)
          |        forward(length / 2)
          |        left(30)
          |        left($n)
          |        length = length + 2
          |
          |
          |main()
          |""".stripMargin),
    measured("vicsek-cross", "vicsekCross", 4)(n =>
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
    measured("square-flower-18-squares", "squareFlower", 18)(n =>
      s"""|def square(side: float) -> None:
          |    for _ in range(4):
          |        forward(side)
          |        left(90)
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        square(120)
          |        left(20)
          |
          |
          |main()
          |""".stripMargin),
    measured("rose-curve-k-9", "roseCurve", 9)(n =>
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
          |    k: int = $n
          |    penup()
          |    for t in range(0, 361, 1):
          |        r: float = 150 * cosine(k * t)
          |        goto(r * cosine(t), r * sine(t))
          |        pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("moire-circles", "moireCircles", 40)(n =>
      s"""|def ring(x: float, y: float, radius: float) -> None:
          |    penup()
          |    goto(x, y - radius)
          |    setheading(0)
          |    pendown()
          |    circle(radius)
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
    measured("spirograph-wheel-28", "spirograph", 30)(n =>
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
          |    small: float = big * 7 / $n
          |    pen: float = 45
          |    penup()
          |    for step in range(0, 7 * 360 + 1, 6):
          |        rolled: float = (big - small) / small * step
          |        x: float = (big - small) * sine(step + 90) + pen * sine(rolled + 90)
          |        y: float = (big - small) * sine(step) - pen * sine(rolled)
          |        goto(x, y)
          |        pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("gosper-curve-depth-2", "gosperCurve", 2)(n =>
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
          |    gosper_a(30, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("spider-web-8-spokes", "spiderWeb", 8)(n =>
      s"""|def main() -> None:
          |    spokes: int = $n
          |    rings: int = 8
          |    for _ in range(spokes):
          |        forward(160)
          |        backward(160)
          |        left(360 / spokes)
          |    for ring in range(1, rings + 1):
          |        radius: float = ring * 20
          |        penup()
          |        home()
          |        forward(radius)
          |        left(90 + 180 / spokes)
          |        pendown()
          |        side: float = 2 * radius * 0.38268
          |        for _ in range(spokes):
          |            forward(side)
          |            left(360 / spokes)
          |
          |
          |main()
          |""".stripMargin),
    measured("logarithmic-spiral", "logarithmicSpiral", 10)(n =>
      s"""|def main() -> None:
          |    length: float = 1
          |    for _ in range(140):
          |        forward(length)
          |        left($n)
          |        length = length * 1.03
          |
          |
          |main()
          |""".stripMargin))
}

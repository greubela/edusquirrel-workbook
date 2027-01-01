package it.evadid.workbook.content.shapes

import it.evadid.workbook.content.shapes.ShapeExercise.*
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice

/** The shapes of the days of January, in their order. */
private[content] object JanuaryShapes {
  val patterns: Seq[Choice] = Seq(
    recreate("pentagram", "pentagram",
      """|import turtle
         |
         |
         |def main() -> None:
         |    for _ in range(5):
         |        turtle.forward(200)
         |        turtle.right(144)
         |
         |
         |main()
         |""".stripMargin),
    measured("square-spiral", "squareSpiral", 90)(n =>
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
    recreate("hexagon-rosette", "hexagonRosette",
      """|import turtle
         |
         |
         |def polygon(corners: int, length: float) -> None:
         |    for _ in range(corners):
         |        turtle.forward(length)
         |        turtle.left(360 / corners)
         |
         |
         |def main() -> None:
         |    for _ in range(12):
         |        polygon(6, 60)
         |        turtle.left(30)
         |
         |
         |main()
         |""".stripMargin),
    recreate("hexagon-spiral", "hexagonSpiral",
      """|import turtle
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
         |        polygon(6, side)
         |        turtle.forward(side / 4)
         |        turtle.left(14)
         |        side = side * 0.9
         |
         |
         |main()
         |""".stripMargin),
    recreate("yin-yang", "yinYang",
      """|import turtle
         |
         |
         |def main() -> None:
         |    r: float = 120
         |    turtle.circle(r)
         |    turtle.circle(r / 2, 180)
         |    turtle.circle(-r / 2, 180)
         |    turtle.penup()
         |    turtle.setheading(0)
         |    turtle.goto(0, r / 2 - r / 8)
         |    turtle.pendown()
         |    turtle.circle(r / 8)
         |    turtle.penup()
         |    turtle.goto(0, 3 * r / 2 - r / 8)
         |    turtle.pendown()
         |    turtle.circle(r / 8)
         |
         |
         |main()
         |""".stripMargin),
    measured("spirolateral", "spirolateral", 9)(n =>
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
          |        spirolateral($n, 90, 14)
          |
          |
          |main()
          |""".stripMargin),
    recreate("cross-stitch", "crossStitchStar",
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
         |        "#########",
         |        ".#######.",
         |        "..#####..",
         |        ".###.###.",
         |        "##.....##",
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
         |""".stripMargin, Some("9")),
    measured("mystic-rose", "mysticRose", 15)(n =>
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
    measured("truchet-tiles", "truchetTiles", 2026)(n =>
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
    measured("sunflower", "sunflower", 137.508)(n =>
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
    recreate("cube-illusion", "cubeIllusion",
      """|import turtle
         |
         |
         |def cube(x: float, y: float, size: float) -> None:
         |    turtle.penup()
         |    turtle.goto(x, y)
         |    turtle.setheading(270)
         |    turtle.forward(size)
         |    turtle.setheading(30)
         |    turtle.pendown()
         |    for _ in range(6):
         |        turtle.forward(size)
         |        turtle.left(60)
         |    for heading in [30, 150, 270]:
         |        turtle.penup()
         |        turtle.goto(x, y)
         |        turtle.setheading(heading)
         |        turtle.pendown()
         |        turtle.forward(size)
         |    for step in range(1, 5):
         |        turtle.penup()
         |        turtle.goto(x, y)
         |        turtle.setheading(150)
         |        turtle.forward(size * step / 5)
         |        turtle.setheading(270)
         |        turtle.pendown()
         |        turtle.forward(size)
         |
         |
         |def main() -> None:
         |    size: float = 30
         |    for row in range(5):
         |        for col in range(6):
         |            x: float = col * size * 1.73205
         |            if row % 2 == 1:
         |                x = x + size * 0.86603
         |            cube(x, row * size * 1.5, size)
         |
         |
         |main()
         |""".stripMargin),
    measured("maurer-rose", "maurerRose", 2, 39)((n, k) =>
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
    measured("op-art-waves", "opArtWaves", 14)(n =>
      s"""|import turtle
          |
          |
          |def wave(y: float, radius: float, count: int) -> None:
          |    turtle.penup()
          |    turtle.goto(0, y)
          |    turtle.setheading(270)
          |    turtle.pendown()
          |    for _ in range(count):
          |        turtle.circle(radius, 180)
          |        turtle.circle(-radius, 180)
          |
          |
          |def main() -> None:
          |    y: float = 0
          |    gap: float = $n
          |    for row in range(24):
          |        wave(y, 12, 6)
          |        if row < 12:
          |            gap = gap - 1
          |        else:
          |            gap = gap + 1
          |        y = y + gap
          |
          |
          |main()
          |""".stripMargin),
    measured("fractal-tree", "fractalTree", 25, 72)((n, k) =>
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
          |    tree(90, 9)
          |
          |
          |main()
          |""".stripMargin),
    measured("spirograph", "spirograph", 8)(n =>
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
          |    small: float = big * 3 / $n
          |    pen: float = 55
          |    turtle.penup()
          |    for step in range(0, 3 * 360 + 1, 3):
          |        rolled: float = (big - small) / small * step
          |        x: float = (big - small) * sine(step + 90) + pen * sine(rolled + 90)
          |        y: float = (big - small) * sine(step) - pen * sine(rolled)
          |        turtle.goto(x, y)
          |        turtle.pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("koch-snowflake", "kochSnowflake", 4)(n =>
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
    recreate("asanoha", "asanoha",
      """|import turtle
         |
         |
         |def line(x1: float, y1: float, x2: float, y2: float) -> None:
         |    turtle.penup()
         |    turtle.goto(x1, y1)
         |    turtle.pendown()
         |    turtle.goto(x2, y2)
         |
         |
         |def leaf(ax: float, ay: float, bx: float, by: float, cx: float, cy: float) -> None:
         |    mx: float = (ax + bx + cx) / 3
         |    my: float = (ay + by + cy) / 3
         |    line(ax, ay, bx, by)
         |    line(bx, by, cx, cy)
         |    line(cx, cy, ax, ay)
         |    line(mx, my, ax, ay)
         |    line(mx, my, bx, by)
         |    line(mx, my, cx, cy)
         |
         |
         |def main() -> None:
         |    side: float = 50
         |    height: float = side * 0.86603
         |    for row in range(6):
         |        for col in range(6):
         |            x: float = col * side
         |            if row % 2 == 1:
         |                x = x + side / 2
         |            y: float = row * height
         |            leaf(x, y, x + side, y, x + side / 2, y + height)
         |            leaf(x + side, y, x + 3 * side / 2, y + height, x + side / 2, y + height)
         |
         |
         |main()
         |""".stripMargin),
    measured("dragon-curve", "dragonCurve", 10)(n =>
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
    measured("pursuit-curve", "pursuitCurve", 3)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    corners: int = $n
          |    side: float = 300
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
    measured("hilbert-curve", "hilbertCurve", 5)(n =>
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
          |    hilbert($n, 90, 9)
          |
          |
          |main()
          |""".stripMargin),
    measured("arc-wreath-18-arcs", "arcWreath", 18)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        turtle.circle(80, 180)
          |        turtle.left(180 - 20)
          |
          |
          |main()
          |""".stripMargin),
    measured("lissajous-figure", "lissajousFigure", 3, 4)((n, k) =>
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
    measured("sierpinski-triangle-depth-3", "sierpinskiTriangle", 3)(n =>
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
    measured("semicircle-spiral-10", "semicircleSpiral", 10)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    radius: float = 5
          |    for _ in range($n):
          |        turtle.circle(radius, 180)
          |        radius = radius + 10
          |
          |
          |main()
          |""".stripMargin),
    measured("star-ornament-9-points", "starOrnament", 9)(n =>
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
          |    star($n, 4, 150)
          |    star($n, 1, 150)
          |    star($n, 2, 110)
          |    star($n, 3, 60)
          |
          |
          |main()
          |""".stripMargin),
    measured("circle-fractal-depth-4", "circleFractal", 4)(n =>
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
    measured("rose-curve-7", "roseCurve", 7)(n =>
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
    measured("string-triangle-8-threads", "stringTriangle", 8)(n =>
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
    measured("star-polygon-11-5", "starPolygon", 11, 5)((n, k) =>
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
    measured("beats", "beats", 3)(n =>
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
          |    for x in range(0, 601, 2):
          |        y: float = 60 * sine(x * $n) * sine(x / 2)
          |        turtle.goto(x, y)
          |        turtle.pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("arc-mandala-version-c", "arcMandala", 12, 36)((n, k) =>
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
          |    ring($k, 70, 40)
          |    turtle.circle(-30)
          |
          |
          |main()
          |""".stripMargin))
}

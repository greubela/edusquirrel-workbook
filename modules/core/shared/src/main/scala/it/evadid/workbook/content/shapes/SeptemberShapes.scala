package it.evadid.workbook.content.shapes

import it.evadid.workbook.content.shapes.ShapeExercise.*
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice

/** The shapes of the days of September, in their order. */
private[content] object SeptemberShapes {
  val patterns: Seq[Choice] = Seq(
    measured("semicircle-spiral", "semicircleSpiral", 14)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    radius: float = 5
          |    for _ in range($n):
          |        turtle.circle(radius, 180)
          |        radius = radius + 5
          |
          |
          |main()
          |""".stripMargin),
    recreate("compass-rose", "compassRose",
      """|import turtle
         |
         |
         |def kite(heading: float, length: float, width: float) -> None:
         |    turtle.penup()
         |    turtle.home()
         |    turtle.setheading(heading)
         |    turtle.forward(length)
         |    tip_x: float = turtle.xcor()
         |    tip_y: float = turtle.ycor()
         |    for side in [-1, 1]:
         |        turtle.penup()
         |        turtle.home()
         |        turtle.setheading(heading + side * 45)
         |        turtle.forward(width)
         |        turtle.pendown()
         |        turtle.goto(tip_x, tip_y)
         |        turtle.goto(0, 0)
         |
         |
         |def main() -> None:
         |    for i in range(16):
         |        length: float = 70
         |        if i % 4 == 0:
         |            length = 160
         |        elif i % 2 == 0:
         |            length = 110
         |        kite(i * 22.5, length, length / 6)
         |    turtle.penup()
         |    turtle.goto(0, -20)
         |    turtle.setheading(0)
         |    turtle.pendown()
         |    turtle.circle(20)
         |
         |
         |main()
         |""".stripMargin),
    measured("sierpinski-arrowhead-depth-5", "sierpinskiArrowhead", 5)(n =>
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
    measured("square-spiral-72-degrees", "squareSpiral", 72)(n =>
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
    measured("spider-web-16-spokes", "spiderWeb", 16)(n =>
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
          |        side: float = 2 * radius * 0.19509
          |        for _ in range(spokes):
          |            turtle.forward(side)
          |            turtle.left(360 / spokes)
          |
          |
          |main()
          |""".stripMargin),
    recreate("cross-stitch-flower", "crossStitchFlower",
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
         |        ".#.#.#.",
         |        "#######",
         |        ".#####.",
         |        "#######",
         |        ".#.#.#.",
         |        "...#...",
         |        "..###..",
         |        "...#...",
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
    measured("wave-blossom-5-waves", "waveBlossom", 5)(n =>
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
    measured("pointed-star-9-points", "pointedStar", 9)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        turtle.forward(200)
          |        turtle.right(160)
          |
          |
          |main()
          |""".stripMargin),
    measured("times-table-factor-5", "timesTable", 5)(n =>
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
    measured("truchet-tiles-seed-4711", "truchetTiles", 4711)(n =>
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
    measured("pinwheel", "pinwheel", 8)(n =>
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
          |        turtle.left(45)
          |
          |
          |main()
          |""".stripMargin),
    measured("lissajous-figure-1-3", "lissajousFigure", 1, 3)((n, k) =>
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
    measured("peano-curve-depth-2", "peanoCurve", 2)(n =>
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
          |    peano(30, $n, 1)
          |
          |
          |main()
          |""".stripMargin),
    measured("starry-sky", "starrySky", 1219)(n =>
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
    measured("maurer-rose-3-47", "maurerRose", 3, 47)((n, k) =>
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
    measured("mystic-rose-10-points", "mysticRose", 10)(n =>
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
    recreate("flower-of-life", "flowerOfLife",
      """|import math
         |import turtle
         |
         |
         |def circle(cx: float, cy: float, radius: float) -> None:
         |    turtle.penup()
         |    turtle.goto(cx, cy - radius)
         |    turtle.setheading(0)
         |    turtle.pendown()
         |    step_length: float = 2 * math.pi * radius / 72
         |    for _ in range(72):
         |        turtle.forward(step_length)
         |        turtle.left(5)
         |
         |
         |def main() -> None:
         |    r: float = 50
         |    for i in range(-2, 3):
         |        for j in range(-2, 3):
         |            if abs(i + j) <= 2:
         |                circle(r * (i + j / 2), r * j * 0.86603, r)
         |    circle(0, 0, 3 * r)
         |
         |
         |main()
         |""".stripMargin),
    measured("spirograph-5", "spirograph", 5)(n =>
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
          |    pen: float = 40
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
    measured("arc-blossom-16-leaves", "arcBlossom", 16)(n =>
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
          |        turtle.left(22.5)
          |
          |
          |main()
          |""".stripMargin),
    measured("string-triangle", "stringTriangle", 15)(n =>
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
    measured("rose-curve-8", "roseCurve", 8)(n =>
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
          |    k: int = ${n / 2}
          |    turtle.penup()
          |    for t in range(0, 361, 1):
          |        r: float = 150 * cosine(k * t)
          |        turtle.goto(r * cosine(t), r * sine(t))
          |        turtle.pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("arc-star-15-arcs", "arcStar", 15)(n =>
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
    recreate("cross-stitch-heart", "crossStitchHeart",
      """|import turtle
         |
         |
         |def cross(x: float, y: float, size: float) -> None:
         |    x = x + size * 0.15
         |    y = y + size * 0.15
         |    size = size * 0.7
         |    turtle.penup()
         |    turtle.goto(x, y)
         |    turtle.pendown()
         |    turtle.goto(x + size, y + size)
         |    turtle.penup()
         |    turtle.goto(x, y + size)
         |    turtle.pendown()
         |    turtle.goto(x + size, y)
         |
         |
         |def main() -> None:
         |    pattern: list[str] = [
         |        ".##...##.",
         |        "####.####",
         |        "#########",
         |        "#########",
         |        ".#######.",
         |        "..#####..",
         |        "...###...",
         |        "....#....",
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
    measured("star-whirl", "starWhirl", 12)(n =>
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
          |        length = length * 0.92
          |
          |
          |main()
          |""".stripMargin),
    measured("hilbert-curve-depth-3", "hilbertCurve", 3)(n =>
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
          |    hilbert($n, 90, 40)
          |
          |
          |main()
          |""".stripMargin),
    measured("pointed-star-11-points", "pointedStar", 11)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        turtle.forward(200)
          |        turtle.right(163.6364)
          |
          |
          |main()
          |""".stripMargin),
    measured("sunflower-137-1-degrees", "sunflower", 137.1)(n =>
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
    measured("sierpinski-carpet-depth-2", "sierpinskiCarpet", 2)(n =>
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
    measured("arc-mandala-version-d", "arcMandala", 6)(n =>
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
          |    ring($n, 150, 100)
          |    ring(12, 110, 70)
          |    ring(24, 60, 90)
          |    turtle.circle(-50)
          |
          |
          |main()
          |""".stripMargin),
    recreate("golden-spiral", "goldenSpiral",
      """|import turtle
         |
         |
         |def arc(radius: float, angle: float) -> None:
         |    steps: int = int(angle / 3)
         |    step_length: float = 2 * 3.14159 * radius * 3 / 360
         |    for _ in range(steps):
         |        turtle.forward(step_length)
         |        turtle.left(3)
         |
         |
         |def square(side: float) -> None:
         |    for _ in range(4):
         |        turtle.forward(side)
         |        turtle.left(90)
         |
         |
         |def main() -> None:
         |    a: float = 3
         |    b: float = 3
         |    for _ in range(10):
         |        square(b)
         |        arc(b, 90)
         |        next_side: float = a + b
         |        a = b
         |        b = next_side
         |
         |
         |main()
         |""".stripMargin))
}

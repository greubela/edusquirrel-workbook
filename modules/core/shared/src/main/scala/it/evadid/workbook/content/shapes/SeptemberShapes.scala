package it.evadid.workbook.content.shapes

import it.evadid.workbook.content.shapes.ShapeExercise.*
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice

/** The shapes of the days of September, in their order. */
private[content] object SeptemberShapes {
  val patterns: Seq[Choice] = Seq(
    measured("semicircle-spiral", "semicircleSpiral", 14)(n =>
      s"""|def main() -> None:
          |    radius: float = 5
          |    for _ in range($n):
          |        circle(radius, 180)
          |        radius = radius + 5
          |
          |
          |main()
          |""".stripMargin),
    recreate("compass-rose", "compassRose",
      """|def kite(heading: float, length: float, width: float) -> None:
         |    penup()
         |    home()
         |    setheading(heading)
         |    forward(length)
         |    tip_x: float = xcor()
         |    tip_y: float = ycor()
         |    for side in [-1, 1]:
         |        penup()
         |        home()
         |        setheading(heading + side * 45)
         |        forward(width)
         |        pendown()
         |        goto(tip_x, tip_y)
         |        goto(0, 0)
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
         |    penup()
         |    goto(0, -20)
         |    setheading(0)
         |    pendown()
         |    circle(20)
         |
         |
         |main()
         |""".stripMargin),
    measured("sierpinski-arrowhead-depth-5", "sierpinskiArrowhead", 5)(n =>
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
    measured("square-spiral-72-degrees", "squareSpiral", 72)(n =>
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
    measured("spider-web-16-spokes", "spiderWeb", 16)(n =>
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
          |        side: float = 2 * radius * 0.19509
          |        for _ in range(spokes):
          |            forward(side)
          |            left(360 / spokes)
          |
          |
          |main()
          |""".stripMargin),
    recreate("cross-stitch-flower", "crossStitchFlower",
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
          |    penup()
          |    for t in range(0, 361, 2):
          |        r: float = 120 + 30 * sine(petals * t)
          |        goto(r * cosine(t), r * sine(t))
          |        pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("pointed-star-9-points", "pointedStar", 9)(n =>
      s"""|def main() -> None:
          |    for _ in range($n):
          |        forward(200)
          |        right(160)
          |
          |
          |main()
          |""".stripMargin),
    measured("times-table-factor-5", "timesTable", 5)(n =>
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
    measured("truchet-tiles-seed-4711", "truchetTiles", 4711)(n =>
      s"""|def quarter(x: float, y: float, radius: float, heading: float) -> None:
          |    penup()
          |    goto(x, y)
          |    setheading(heading)
          |    pendown()
          |    circle(radius, 90)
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
      s"""|def blade(length: float) -> None:
          |    forward(length)
          |    left(90)
          |    forward(length / 2)
          |    left(153.435)
          |    forward(length * 1.11803)
          |    left(116.565)
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        blade(150)
          |        left(45)
          |
          |
          |main()
          |""".stripMargin),
    measured("lissajous-figure-1-3", "lissajousFigure", 1, 3)((n, k) =>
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
    measured("peano-curve-depth-2", "peanoCurve", 2)(n =>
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
          |    peano(30, $n, 1)
          |
          |
          |main()
          |""".stripMargin),
    measured("starry-sky", "starrySky", 1219)(n =>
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
    measured("maurer-rose-3-47", "maurerRose", 3, 47)((n, k) =>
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
    measured("mystic-rose-10-points", "mysticRose", 10)(n =>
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
    recreate("flower-of-life", "flowerOfLife",
      """|import math
         |
         |
         |def circle(cx: float, cy: float, radius: float) -> None:
         |    penup()
         |    goto(cx, cy - radius)
         |    setheading(0)
         |    pendown()
         |    step_length: float = 2 * math.pi * radius / 72
         |    for _ in range(72):
         |        forward(step_length)
         |        left(5)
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
    measured("spirograph-wheel-72", "spirograph", 5)(n =>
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
          |    small: float = big * 3 / $n
          |    pen: float = 40
          |    penup()
          |    for step in range(0, 3 * 360 + 1, 3):
          |        rolled: float = (big - small) / small * step
          |        x: float = (big - small) * sine(step + 90) + pen * sine(rolled + 90)
          |        y: float = (big - small) * sine(step) - pen * sine(rolled)
          |        goto(x, y)
          |        pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("arc-blossom-16-leaves", "arcBlossom", 16)(n =>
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
          |        left(22.5)
          |
          |
          |main()
          |""".stripMargin),
    measured("string-triangle", "stringTriangle", 15)(n =>
      s"""|def line(x1: float, y1: float, x2: float, y2: float) -> None:
          |    penup()
          |    goto(x1, y1)
          |    pendown()
          |    goto(x2, y2)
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
    measured("rose-curve-k-4", "roseCurve", 8)(n =>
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
          |    k: int = ${n / 2}
          |    penup()
          |    for t in range(0, 361, 1):
          |        r: float = 150 * cosine(k * t)
          |        goto(r * cosine(t), r * sine(t))
          |        pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("arc-star-15-arcs", "arcStar", 15)(n =>
      s"""|def main() -> None:
          |    points: int = $n
          |    for _ in range(points):
          |        circle(120, 80)
          |        left(180 - 80 + 360 / points)
          |
          |
          |main()
          |""".stripMargin),
    recreate("cross-stitch-heart", "crossStitchHeart",
      """|def cross(x: float, y: float, size: float) -> None:
         |    x = x + size * 0.15
         |    y = y + size * 0.15
         |    size = size * 0.7
         |    penup()
         |    goto(x, y)
         |    pendown()
         |    goto(x + size, y + size)
         |    penup()
         |    goto(x, y + size)
         |    pendown()
         |    goto(x + size, y)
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
      s"""|def star(length: float) -> None:
          |    for _ in range(5):
          |        forward(length)
          |        right(144)
          |
          |
          |def main() -> None:
          |    length: float = 300
          |    for _ in range(30):
          |        star(length)
          |        forward(length * 0.05)
          |        left($n)
          |        length = length * 0.92
          |
          |
          |main()
          |""".stripMargin),
    measured("hilbert-curve-depth-3", "hilbertCurve", 3)(n =>
      s"""|def hilbert(depth: int, angle: float, step: float) -> None:
          |    if depth == 0:
          |        return
          |    right(angle)
          |    hilbert(depth - 1, -angle, step)
          |    forward(step)
          |    left(angle)
          |    hilbert(depth - 1, angle, step)
          |    forward(step)
          |    hilbert(depth - 1, angle, step)
          |    left(angle)
          |    forward(step)
          |    hilbert(depth - 1, -angle, step)
          |    right(angle)
          |
          |
          |def main() -> None:
          |    hilbert($n, 90, 40)
          |
          |
          |main()
          |""".stripMargin),
    measured("pointed-star-11-points", "pointedStar", 11)(n =>
      s"""|def main() -> None:
          |    for _ in range($n):
          |        forward(200)
          |        right(163.6364)
          |
          |
          |main()
          |""".stripMargin),
    measured("sunflower-137-1-degrees", "sunflower", 137.1)(n =>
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
    measured("sierpinski-carpet-depth-2", "sierpinskiCarpet", 2)(n =>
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
    measured("arc-mandala-version-d", "arcMandala", 6)(n =>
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
          |    ring($n, 150, 100)
          |    ring(12, 110, 70)
          |    ring(24, 60, 90)
          |    circle(-50)
          |
          |
          |main()
          |""".stripMargin),
    recreate("golden-spiral", "goldenSpiral",
      """|def arc(radius: float, angle: float) -> None:
         |    steps: int = int(angle / 3)
         |    step_length: float = 2 * 3.14159 * radius * 3 / 360
         |    for _ in range(steps):
         |        forward(step_length)
         |        left(3)
         |
         |
         |def square(side: float) -> None:
         |    for _ in range(4):
         |        forward(side)
         |        left(90)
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

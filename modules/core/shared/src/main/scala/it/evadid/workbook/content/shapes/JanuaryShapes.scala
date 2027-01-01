package it.evadid.workbook.content.shapes

/** The shapes of the days of January, in their order. */
private[content] object JanuaryShapes {
  val patterns: Seq[ShapePattern] = Seq(
    ShapePattern("pentagram", "pentagram",
      """|def main() -> None:
         |    for _ in range(5):
         |        forward(200)
         |        right(144)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("square-spiral", "squareSpiral",
      """|def main() -> None:
         |    length: float = 5
         |    for _ in range(60):
         |        forward(length)
         |        left(90)
         |        length = length + 5
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("hexagon-rosette", "hexagonRosette",
      """|def polygon(corners: int, length: float) -> None:
         |    for _ in range(corners):
         |        forward(length)
         |        left(360 / corners)
         |
         |
         |def main() -> None:
         |    for _ in range(12):
         |        polygon(6, 60)
         |        left(30)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("hexagon-spiral", "hexagonSpiral",
      """|def polygon(corners: int, length: float) -> None:
         |    for _ in range(corners):
         |        forward(length)
         |        left(360 / corners)
         |
         |
         |def main() -> None:
         |    side: float = 200
         |    for _ in range(20):
         |        polygon(6, side)
         |        forward(side / 4)
         |        left(14)
         |        side = side * 0.9
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("yin-yang", "yinYang",
      """|def main() -> None:
         |    r: float = 120
         |    circle(r)
         |    circle(r / 2, 180)
         |    circle(-r / 2, 180)
         |    penup()
         |    setheading(0)
         |    goto(0, r / 2 - r / 8)
         |    pendown()
         |    circle(r / 8)
         |    penup()
         |    goto(0, 3 * r / 2 - r / 8)
         |    pendown()
         |    circle(r / 8)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("spirolateral", "spirolateral",
      """|def spirolateral(segments: int, angle: float, unit: float) -> None:
         |    for length in range(1, segments + 1):
         |        forward(length * unit)
         |        right(angle)
         |
         |
         |def main() -> None:
         |    for _ in range(4):
         |        spirolateral(9, 90, 14)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("cross-stitch", "crossStitch",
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
         |""".stripMargin),
    ShapePattern("mystic-rose", "mysticRose",
      """|def main() -> None:
         |    points: int = 15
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
    ShapePattern("truchet-tiles", "truchetTiles",
      """|def quarter(x: float, y: float, radius: float, heading: float) -> None:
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
         |    seed: int = 2026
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
    ShapePattern("sunflower", "sunflower",
      """|import math
         |
         |
         |def main() -> None:
         |    for i in range(1, 400):
         |        penup()
         |        home()
         |        setheading(i * 137.508)
         |        forward(7 * math.sqrt(i))
         |        pendown()
         |        circle(2 + i / 120)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("cube-illusion", "cubeIllusion",
      """|def cube(x: float, y: float, size: float) -> None:
         |    penup()
         |    goto(x, y)
         |    setheading(270)
         |    forward(size)
         |    setheading(30)
         |    pendown()
         |    for _ in range(6):
         |        forward(size)
         |        left(60)
         |    for heading in [30, 150, 270]:
         |        penup()
         |        goto(x, y)
         |        setheading(heading)
         |        pendown()
         |        forward(size)
         |    for step in range(1, 5):
         |        penup()
         |        goto(x, y)
         |        setheading(150)
         |        forward(size * step / 5)
         |        setheading(270)
         |        pendown()
         |        forward(size)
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
    ShapePattern("maurer-rose", "maurerRose",
      """|import math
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
         |    n: int = 2
         |    d: int = 39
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
    ShapePattern("op-art-waves", "opArtWaves",
      """|def wave(y: float, radius: float, count: int) -> None:
         |    penup()
         |    goto(0, y)
         |    setheading(270)
         |    pendown()
         |    for _ in range(count):
         |        circle(radius, 180)
         |        circle(-radius, 180)
         |
         |
         |def main() -> None:
         |    y: float = 0
         |    gap: float = 14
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
    ShapePattern("fractal-tree", "fractalTree",
      """|def tree(length: float, depth: int) -> None:
         |    if depth == 0:
         |        return
         |    forward(length)
         |    left(25)
         |    tree(length * 0.72, depth - 1)
         |    right(50)
         |    tree(length * 0.72, depth - 1)
         |    left(25)
         |    penup()
         |    backward(length)
         |    pendown()
         |
         |
         |def main() -> None:
         |    left(90)
         |    tree(90, 9)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("spirograph", "spirograph",
      """|import math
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
         |    small: float = 45
         |    pen: float = 55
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
    ShapePattern("koch-snowflake", "kochSnowflake",
      """|def koch(length: float, depth: int) -> None:
         |    if depth == 0:
         |        forward(length)
         |    else:
         |        koch(length / 3, depth - 1)
         |        left(60)
         |        koch(length / 3, depth - 1)
         |        right(120)
         |        koch(length / 3, depth - 1)
         |        left(60)
         |        koch(length / 3, depth - 1)
         |
         |
         |def main() -> None:
         |    for _ in range(3):
         |        koch(300, 4)
         |        right(120)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("asanoha", "asanoha",
      """|def line(x1: float, y1: float, x2: float, y2: float) -> None:
         |    penup()
         |    goto(x1, y1)
         |    pendown()
         |    goto(x2, y2)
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
    ShapePattern("dragon-curve", "dragonCurve",
      """|def dragon(length: float, depth: int, turn: int) -> None:
         |    if depth == 0:
         |        forward(length)
         |    else:
         |        left(45 * turn)
         |        dragon(length / 1.41421, depth - 1, 1)
         |        right(90 * turn)
         |        dragon(length / 1.41421, depth - 1, -1)
         |        left(45 * turn)
         |
         |
         |def main() -> None:
         |    dragon(300, 10, 1)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("pursuit-curve", "pursuitCurve",
      """|def main() -> None:
         |    corners: int = 3
         |    side: float = 300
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
    ShapePattern("hilbert-curve", "hilbertCurve",
      """|def hilbert(depth: int, angle: float, step: float) -> None:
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
         |    hilbert(5, 90, 9)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("arc-wreath-18-arcs", "arcWreath",
      """|def main() -> None:
         |    for _ in range(18):
         |        circle(80, 180)
         |        left(180 - 20)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("lissajous-figure", "lissajousFigure",
      """|import math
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
         |        goto(150 * sine(3 * t + 90), 150 * sine(4 * t))
         |        pendown()
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("sierpinski-triangle-depth-3", "sierpinskiTriangle",
      """|def sierpinski(length: float, depth: int) -> None:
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
         |    sierpinski(320, 3)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("semicircle-spiral-growth-10", "semicircleSpiral",
      """|def main() -> None:
         |    radius: float = 5
         |    for _ in range(10):
         |        circle(radius, 180)
         |        radius = radius + 10
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("star-ornament-9-points", "starOrnament",
      """|def star(points: int, step: int, radius: float) -> None:
         |    xs: list[float] = []
         |    ys: list[float] = []
         |    for i in range(points):
         |        penup()
         |        home()
         |        setheading(90 + i * 360 / points)
         |        forward(radius)
         |        xs.append(xcor())
         |        ys.append(ycor())
         |    penup()
         |    goto(xs[0], ys[0])
         |    pendown()
         |    for i in range(1, points + 1):
         |        k: int = i * step % points
         |        goto(xs[k], ys[k])
         |
         |
         |def main() -> None:
         |    star(9, 4, 150)
         |    star(9, 1, 150)
         |    star(9, 2, 110)
         |    star(9, 3, 60)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("circle-fractal-depth-4", "circleFractal",
      """|def ring(x: float, y: float, radius: float) -> None:
         |    penup()
         |    goto(x, y - radius)
         |    setheading(0)
         |    pendown()
         |    circle(radius)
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
         |    circles(0, 0, 160, 4)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("rose-curve-k-7", "roseCurve",
      """|import math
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
         |    k: int = 7
         |    penup()
         |    for t in range(0, 361, 1):
         |        r: float = 150 * cosine(k * t)
         |        goto(r * cosine(t), r * sine(t))
         |        pendown()
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("string-triangle-8-threads", "stringTriangle",
      """|def line(x1: float, y1: float, x2: float, y2: float) -> None:
         |    penup()
         |    goto(x1, y1)
         |    pendown()
         |    goto(x2, y2)
         |
         |
         |def main() -> None:
         |    xs: list[float] = [0, 300, 150]
         |    ys: list[float] = [0, 0, 259.8]
         |    steps: int = 8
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
    ShapePattern("star-polygon-11-5", "starPolygon",
      """|def star(points: int, step: int, length: float) -> None:
         |    for _ in range(points):
         |        forward(length)
         |        right(360 * step / points)
         |
         |
         |def main() -> None:
         |    star(11, 5, 200)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("beats", "beats",
      """|import math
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
         |    penup()
         |    for x in range(0, 601, 2):
         |        y: float = 60 * sine(x * 3) * sine(x / 2)
         |        goto(x, y)
         |        pendown()
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("arc-mandala-version-c", "arcMandala",
      """|def petal(radius: float, angle: float) -> None:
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
         |    ring(12, 160, 60)
         |    ring(12, 110, 70)
         |    ring(36, 70, 40)
         |    circle(-30)
         |
         |
         |main()
         |""".stripMargin))
}

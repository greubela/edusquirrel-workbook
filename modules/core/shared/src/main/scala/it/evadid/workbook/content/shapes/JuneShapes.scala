package it.evadid.workbook.content.shapes

/** The shapes of the days of June, in their order. */
private[content] object JuneShapes {
  val patterns: Seq[ShapePattern] = Seq(
    ShapePattern("lissajous-figure-4-5", "lissajousFigure",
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
         |        goto(150 * sine(4 * t + 90), 150 * sine(5 * t))
         |        pendown()
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("eight-star-tiling-spacing-1-6", "eightStarTiling",
      """|def square_around(cx: float, cy: float, side: float, heading: float) -> None:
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
         |    spacing: float = side * 1.6
         |    for row in range(5):
         |        for col in range(5):
         |            eight_star(col * spacing, row * spacing, side)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("hilbert-curve-depth-4", "hilbertCurve",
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
         |    hilbert(4, 90, 20)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("spider-web", "spiderWeb",
      """|def main() -> None:
         |    spokes: int = 12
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
         |        side: float = 2 * radius * 0.25882
         |        for _ in range(spokes):
         |            forward(side)
         |            left(360 / spokes)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("rose-curve-k-3", "roseCurve",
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
         |    k: int = 3
         |    penup()
         |    for t in range(0, 361, 1):
         |        r: float = 150 * cosine(k * t)
         |        goto(r * cosine(t), r * sine(t))
         |        pendown()
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("circle-fractal-depth-2", "circleFractal",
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
         |    circles(0, 0, 160, 2)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("pixel-font-hallo", "pixelFont",
      """|def pixel(x: float, y: float, size: float) -> None:
         |    penup()
         |    goto(x, y)
         |    setheading(0)
         |    pendown()
         |    for _ in range(4):
         |        forward(size)
         |        left(90)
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
         |""".stripMargin),
    ShapePattern("spirolateral-10-120", "spirolateral",
      """|def spirolateral(segments: int, angle: float, unit: float) -> None:
         |    for length in range(1, segments + 1):
         |        forward(length * unit)
         |        right(angle)
         |
         |
         |def main() -> None:
         |    for _ in range(3):
         |        spirolateral(10, 120, 10)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("concentric-polygons-8-corners", "concentricPolygons",
      """|def polygon(corners: int, side: float) -> None:
         |    for _ in range(corners):
         |        forward(side)
         |        left(360 / corners)
         |
         |
         |def main() -> None:
         |    corners: int = 8
         |    for i in range(1, 11):
         |        penup()
         |        home()
         |        right(90)
         |        forward(i * 14)
         |        left(90)
         |        backward(i * 14 * 0.41421)
         |        pendown()
         |        polygon(corners, i * 14 * 0.82843)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("wave-blossom", "waveBlossom",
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
         |    petals: int = 7
         |    penup()
         |    for t in range(0, 361, 2):
         |        r: float = 120 + 30 * sine(petals * t)
         |        goto(r * cosine(t), r * sine(t))
         |        pendown()
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("h-tree-depth-3", "hTree",
      """|def line(x1: float, y1: float, x2: float, y2: float) -> None:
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
         |    h_tree(0, 0, 200, 3)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("square-whirl", "squareWhirl",
      """|def whirl(size: float, turn: int) -> None:
         |    side: float = size
         |    for _ in range(25):
         |        for _ in range(4):
         |            forward(side)
         |            left(90 * turn)
         |        forward(side * 0.1)
         |        left(6.34 * turn)
         |        side = side * 0.9055
         |
         |
         |def main() -> None:
         |    size: float = 120
         |    for row in range(2):
         |        for col in range(2):
         |            penup()
         |            setheading(0)
         |            if (row + col) % 2 == 0:
         |                goto(col * size, row * size)
         |                pendown()
         |                whirl(size, 1)
         |            else:
         |                goto(col * size, row * size + size)
         |                pendown()
         |                whirl(size, -1)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("string-triangle-25-threads", "stringTriangle",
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
         |    steps: int = 25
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
    ShapePattern("row-of-stars", "rowOfStars",
      """|def star(points: int, length: float) -> None:
         |    for _ in range(points):
         |        forward(length)
         |        right(180 - 180 / points)
         |
         |
         |def main() -> None:
         |    size: float = 30
         |    for points in [5, 7, 9, 11, 13]:
         |        star(points, size)
         |        penup()
         |        forward(size + 20)
         |        pendown()
         |        size = size + 15
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("logarithmic-spiral-narrow", "logarithmicSpiral",
      """|def main() -> None:
         |    length: float = 0.4
         |    for _ in range(400):
         |        forward(length)
         |        left(5)
         |        length = length * 1.012
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("truchet-tiles-seed-31415", "truchetTiles",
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
         |    seed: int = 31415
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
    ShapePattern("star-whirl-narrow", "starWhirl",
      """|def star(length: float) -> None:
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
         |        left(6)
         |        length = length * 0.9
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("cesaro-square-depth-3", "cesaroSquare",
      """|def cesaro(length: float, depth: int) -> None:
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
         |        cesaro(300, 3)
         |        left(90)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("circle-of-circles", "circleOfCircles",
      """|def main() -> None:
         |    for _ in range(24):
         |        circle(60)
         |        left(15)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("whirl", "whirl",
      """|def main() -> None:
         |    length: float = 2
         |    for _ in range(120):
         |        forward(length)
         |        left(121)
         |        length = length + 2.5
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("hexaflake", "hexaflake",
      """|def hexagon(x: float, y: float, radius: float) -> None:
         |    penup()
         |    goto(x + radius, y)
         |    setheading(120)
         |    pendown()
         |    for _ in range(6):
         |        forward(radius)
         |        left(60)
         |
         |
         |def flake(x: float, y: float, radius: float, depth: int) -> None:
         |    if depth == 0:
         |        hexagon(x, y, radius)
         |        return
         |    small: float = radius / 3
         |    flake(x, y, small, depth - 1)
         |    for k in range(6):
         |        penup()
         |        goto(x, y)
         |        setheading(k * 60)
         |        forward(2 * small)
         |        flake(xcor(), ycor(), small, depth - 1)
         |
         |
         |def main() -> None:
         |    flake(0, 0, 270, 3)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("pursuit-curve-4-corners", "pursuitCurve",
      """|def main() -> None:
         |    corners: int = 4
         |    side: float = 250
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
    ShapePattern("circle-grid", "circleGrid",
      """|def ring(x: float, y: float, radius: float) -> None:
         |    penup()
         |    goto(x, y - radius)
         |    setheading(0)
         |    pendown()
         |    circle(radius)
         |
         |
         |def main() -> None:
         |    radius: float = 40
         |    for row in range(5):
         |        for col in range(5):
         |            ring(col * radius, row * radius, radius)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("arc-star-5-arcs", "arcStar",
      """|def main() -> None:
         |    points: int = 5
         |    for _ in range(points):
         |        circle(120, 80)
         |        left(180 - 80 + 360 / points)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("heart", "heart",
      """|def main() -> None:
         |    left(45)
         |    forward(150)
         |    circle(75, 180)
         |    right(90)
         |    circle(75, 180)
         |    forward(150)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("string-star", "stringStar",
      """|def line(x1: float, y1: float, x2: float, y2: float) -> None:
         |    penup()
         |    goto(x1, y1)
         |    pendown()
         |    goto(x2, y2)
         |
         |
         |def main() -> None:
         |    steps: int = 16
         |    size: float = 150
         |    for sx in [1, -1]:
         |        for sy in [1, -1]:
         |            for k in range(steps + 1):
         |                line(0, sy * size * k / steps, sx * size * (steps - k) / steps, 0)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("star-ornament-8-points", "starOrnament",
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
         |    star(8, 3, 150)
         |    star(8, 1, 150)
         |    star(8, 2, 110)
         |    star(4, 1, 50)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("polygon-spiral-octagons", "polygonSpiral",
      """|def polygon(corners: int, length: float) -> None:
         |    for _ in range(corners):
         |        forward(length)
         |        left(360 / corners)
         |
         |
         |def main() -> None:
         |    side: float = 200
         |    for _ in range(20):
         |        polygon(8, side)
         |        forward(side / 4)
         |        left(10)
         |        side = side * 0.9
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("cross-stitch-house", "crossStitch",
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
    ShapePattern("maurer-rose-5-13", "maurerRose",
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
         |    n: int = 5
         |    d: int = 13
         |    penup()
         |    for k in range(361):
         |        angle: float = k * d
         |        r: float = 150 * sine(n * angle)
         |        goto(r * sine(angle + 90), r * sine(angle))
         |        pendown()
         |
         |
         |main()
         |""".stripMargin))
}

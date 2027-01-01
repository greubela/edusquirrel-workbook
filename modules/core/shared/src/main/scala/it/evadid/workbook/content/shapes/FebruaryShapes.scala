package it.evadid.workbook.content.shapes

/** The shapes of the days of February, in their order. */
private[content] object FebruaryShapes {
  val patterns: Seq[ShapePattern] = Seq(
    ShapePattern("levy-curve-depth-6", "levyCurve",
      """|def levy(length: float, depth: int) -> None:
         |    if depth == 0:
         |        forward(length)
         |    else:
         |        left(45)
         |        levy(length / 1.41421, depth - 1)
         |        right(90)
         |        levy(length / 1.41421, depth - 1)
         |        left(45)
         |
         |
         |def main() -> None:
         |    levy(200, 6)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("hypocycloid-5-cusps", "hypocycloid",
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
         |    cusps: int = 5
         |    big: float = 150
         |    small: float = big / cusps
         |    penup()
         |    for t in range(0, 361, 2):
         |        x: float = (big - small) * cosine(t) + small * cosine((big - small) / small * t)
         |        y: float = (big - small) * sine(t) - small * sine((big - small) / small * t)
         |        goto(x, y)
         |        pendown()
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("concentric-polygons-4-corners", "concentricPolygons",
      """|def polygon(corners: int, side: float) -> None:
         |    for _ in range(corners):
         |        forward(side)
         |        left(360 / corners)
         |
         |
         |def main() -> None:
         |    corners: int = 4
         |    for i in range(1, 11):
         |        penup()
         |        home()
         |        right(90)
         |        forward(i * 14)
         |        left(90)
         |        backward(i * 14 * 1)
         |        pendown()
         |        polygon(corners, i * 14 * 2)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("string-star-8-threads", "stringStar",
      """|def line(x1: float, y1: float, x2: float, y2: float) -> None:
         |    penup()
         |    goto(x1, y1)
         |    pendown()
         |    goto(x2, y2)
         |
         |
         |def main() -> None:
         |    steps: int = 8
         |    size: float = 150
         |    for sx in [1, -1]:
         |        for sy in [1, -1]:
         |            for k in range(steps + 1):
         |                line(0, sy * size * k / steps, sx * size * (steps - k) / steps, 0)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("maurer-rose-4-31", "maurerRose",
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
         |    n: int = 4
         |    d: int = 31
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
    ShapePattern("triangle-rosette", "triangleRosette",
      """|def triangle(side: float) -> None:
         |    for _ in range(3):
         |        forward(side)
         |        left(120)
         |
         |
         |def main() -> None:
         |    for _ in range(18):
         |        triangle(150)
         |        left(20)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("maze-seed-365", "maze",
      """|def main() -> None:
         |    size: float = 20
         |    seed: int = 365
         |    for row in range(16):
         |        for col in range(16):
         |            seed = (seed * 75 + 74) % 65537
         |            penup()
         |            if seed < 32768:
         |                goto(col * size, row * size)
         |                pendown()
         |                goto(col * size + size, row * size + size)
         |            else:
         |                goto(col * size, row * size + size)
         |                pendown()
         |                goto(col * size + size, row * size)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("times-table-factor-13", "timesTable",
      """|def main() -> None:
         |    points: int = 120
         |    factor: int = 13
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
    ShapePattern("arc-star-12-arcs", "arcStar",
      """|def main() -> None:
         |    points: int = 12
         |    for _ in range(points):
         |        circle(120, 80)
         |        left(180 - 80 + 360 / points)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("whirl-61-degrees", "whirl",
      """|def main() -> None:
         |    length: float = 2
         |    for _ in range(120):
         |        forward(length)
         |        left(61)
         |        length = length + 2.5
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("terdragon-depth-4", "terdragon",
      """|def terdragon(length: float, depth: int) -> None:
         |    if depth == 0:
         |        forward(length)
         |        return
         |    part: float = length / 1.73205
         |    terdragon(part, depth - 1)
         |    left(120)
         |    terdragon(part, depth - 1)
         |    right(120)
         |    terdragon(part, depth - 1)
         |
         |
         |def main() -> None:
         |    for _ in range(3):
         |        terdragon(240, 4)
         |        right(120)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("circle-of-circles-48-circles", "circleOfCircles",
      """|def main() -> None:
         |    for _ in range(48):
         |        circle(60)
         |        left(7.5)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("archimedean-spiral-3-turns", "archimedeanSpiral",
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
         |    turns: int = 3
         |    penup()
         |    for t in range(0, turns * 360 + 1, 4):
         |        r: float = t / 12
         |        goto(r * cosine(t), r * sine(t))
         |        pendown()
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("truchet-tiles-seed-99", "truchetTiles",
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
         |    seed: int = 99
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
    ShapePattern("star-polygon-9-4", "starPolygon",
      """|def star(points: int, step: int, length: float) -> None:
         |    for _ in range(points):
         |        forward(length)
         |        right(360 * step / points)
         |
         |
         |def main() -> None:
         |    star(9, 4, 200)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("square-spiral-120-degrees", "squareSpiral",
      """|def main() -> None:
         |    length: float = 5
         |    for _ in range(60):
         |        forward(length)
         |        left(120)
         |        length = length + 5
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("sierpinski-arrowhead-depth-3", "sierpinskiArrowhead",
      """|def arrowhead(length: float, depth: int, turn: int) -> None:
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
         |    arrowhead(320, 3, 1)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("epicycloid-wheel-18", "epicycloid",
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
         |    big: float = 90
         |    small: float = 18
         |    penup()
         |    for t in range(0, 361, 2):
         |        x: float = (big + small) * cosine(t) - small * cosine((big + small) / small * t)
         |        y: float = (big + small) * sine(t) - small * sine((big + small) / small * t)
         |        goto(x, y)
         |        pendown()
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("pixel-font-turtle", "pixelFont",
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
         |    letter(["####", ".##.", ".##.", ".##.", ".##."], 0, size)
         |    letter(["#..#", "#..#", "#..#", "#..#", ".##."], 50, size)
         |    letter(["###.", "#..#", "###.", "#.#.", "#..#"], 100, size)
         |    letter(["####", ".##.", ".##.", ".##.", ".##."], 150, size)
         |    letter(["#...", "#...", "#...", "#...", "####"], 200, size)
         |    letter(["####", "#...", "###.", "#...", "####"], 250, size)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("square-koch-island-depth-1", "squareKochIsland",
      """|def minkowski(length: float, depth: int) -> None:
         |    if depth == 0:
         |        forward(length)
         |        return
         |    part: float = length / 4
         |    minkowski(part, depth - 1)
         |    left(90)
         |    minkowski(part, depth - 1)
         |    right(90)
         |    minkowski(part, depth - 1)
         |    right(90)
         |    minkowski(part, depth - 1)
         |    minkowski(part, depth - 1)
         |    left(90)
         |    minkowski(part, depth - 1)
         |    left(90)
         |    minkowski(part, depth - 1)
         |    right(90)
         |    minkowski(part, depth - 1)
         |
         |
         |def main() -> None:
         |    for _ in range(4):
         |        minkowski(256, 1)
         |        right(90)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("star-whirl-medium", "starWhirl",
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
         |        left(15)
         |        length = length * 0.9
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("pinwheel-10-wings", "pinwheel",
      """|def blade(length: float) -> None:
         |    forward(length)
         |    left(90)
         |    forward(length / 2)
         |    left(153.435)
         |    forward(length * 1.11803)
         |    left(116.565)
         |
         |
         |def main() -> None:
         |    for _ in range(10):
         |        blade(150)
         |        left(36)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("cross-stitch-cat", "crossStitch",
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
         |        "#.....#",
         |        "##...##",
         |        "#######",
         |        "#.###.#",
         |        "#######",
         |        ".#####.",
         |        "..###..",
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
    ShapePattern("sunflower-90-5-degrees", "sunflower",
      """|import math
         |
         |
         |def main() -> None:
         |    for i in range(1, 400):
         |        penup()
         |        home()
         |        setheading(i * 90.5)
         |        forward(7 * math.sqrt(i))
         |        pendown()
         |        circle(2 + i / 120)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("snowflake-fractal-depth-2", "snowflakeFractal",
      """|def arm(length: float, depth: int) -> None:
         |    if depth == 0:
         |        forward(length)
         |        backward(length)
         |        return
         |    forward(length / 2)
         |    left(60)
         |    arm(length / 3, depth - 1)
         |    right(120)
         |    arm(length / 3, depth - 1)
         |    left(60)
         |    arm(length / 2, depth - 1)
         |    backward(length / 2)
         |
         |
         |def main() -> None:
         |    for _ in range(6):
         |        arm(160, 2)
         |        left(60)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("argyle-size-100", "argyle",
      """|def line(x1: float, y1: float, x2: float, y2: float) -> None:
         |    penup()
         |    goto(x1, y1)
         |    pendown()
         |    goto(x2, y2)
         |
         |
         |def dashes(x: float, y: float, heading: float, length: float) -> None:
         |    penup()
         |    goto(x, y)
         |    setheading(heading)
         |    for _ in range(int(length / 8)):
         |        pendown()
         |        forward(4)
         |        penup()
         |        forward(4)
         |
         |
         |def main() -> None:
         |    size: float = 300
         |    step: float = 100
         |    for k in range(-3, 4):
         |        c: float = k * step
         |        line(max(c, 0), max(-c, 0), min(size, size + c), min(size, size - c))
         |        line(max(0, c), min(size, size + c), min(size, size + c), max(0, c))
         |    for k in range(-3, 4):
         |        c: float = k * step + step / 2
         |        x0: float = max(c, 0)
         |        y0: float = max(-c, 0)
         |        dashes(x0, y0, 45, (size - abs(c)) * 1.41421)
         |        dashes(max(0, c), min(size, size + c), 315, (size - abs(c)) * 1.41421)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("lissajous-figure-3-2", "lissajousFigure",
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
         |        goto(150 * sine(3 * t + 90), 150 * sine(2 * t))
         |        pendown()
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("polygon-rosette-triangles", "polygonRosette",
      """|def polygon(corners: int, length: float) -> None:
         |    for _ in range(corners):
         |        forward(length)
         |        left(360 / corners)
         |
         |
         |def main() -> None:
         |    for _ in range(24):
         |        polygon(3, 120)
         |        left(15)
         |
         |
         |main()
         |""".stripMargin))
}

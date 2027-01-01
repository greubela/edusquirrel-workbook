package it.evadid.workbook.content.shapes

/** The shapes of the days of December, in their order. */
private[content] object DecemberShapes {
  val patterns: Seq[ShapePattern] = Seq(
    ShapePattern("cross-stitch-rocket", "crossStitch",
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
    ShapePattern("three-branch-tree", "threeBranchTree",
      """|def tree(length: float, depth: int) -> None:
         |    if depth == 0:
         |        return
         |    forward(length)
         |    left(40)
         |    for _ in range(3):
         |        tree(length * 0.55, depth - 1)
         |        right(40)
         |    left(80)
         |    penup()
         |    backward(length)
         |    pendown()
         |
         |
         |def main() -> None:
         |    left(90)
         |    tree(110, 6)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("semicircle-spiral-growth-2", "semicircleSpiral",
      """|def main() -> None:
         |    radius: float = 5
         |    for _ in range(30):
         |        circle(radius, 180)
         |        radius = radius + 2
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("pixel-font", "pixelFont",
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
         |    letter(["####", "#...", "###.", "#...", "####"], 50, size)
         |    letter(["#...", "#...", "#...", "#...", "####"], 100, size)
         |    letter(["#...", "#...", "#...", "#...", "####"], 150, size)
         |    letter(["####", "#..#", "#..#", "#..#", "####"], 200, size)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("star-wreath-12-stars", "starWreath",
      """|def star(length: float) -> None:
         |    for _ in range(5):
         |        forward(length)
         |        right(144)
         |
         |
         |def main() -> None:
         |    for _ in range(12):
         |        star(70)
         |        penup()
         |        forward(70)
         |        pendown()
         |        right(30)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("square-koch-island-depth-3", "squareKochIsland",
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
         |        minkowski(256, 3)
         |        right(90)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("wave-blossom-3-waves", "waveBlossom",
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
         |    petals: int = 3
         |    penup()
         |    for t in range(0, 361, 2):
         |        r: float = 120 + 30 * sine(petals * t)
         |        goto(r * cosine(t), r * sine(t))
         |        pendown()
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("truchet-tiles-seed-1219", "truchetTiles",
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
         |    seed: int = 1219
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
    ShapePattern("circle-of-circles-36-circles", "circleOfCircles",
      """|def main() -> None:
         |    for _ in range(36):
         |        circle(60)
         |        left(10)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("square-spiral-89-degrees", "squareSpiral",
      """|def main() -> None:
         |    length: float = 5
         |    for _ in range(60):
         |        forward(length)
         |        left(89)
         |        length = length + 5
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("snowflake-fractal", "snowflakeFractal",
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
         |        arm(160, 3)
         |        left(60)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("epicycloid-wheel-22-5", "epicycloid",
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
         |    small: float = 22.5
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
    ShapePattern("pointed-star-7-points", "pointedStar",
      """|def main() -> None:
         |    for _ in range(7):
         |        forward(200)
         |        right(154.2857)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("starry-sky-seed-2026", "starrySky",
      """|def star(size: float) -> None:
         |    for _ in range(5):
         |        forward(size)
         |        right(144)
         |
         |
         |def main() -> None:
         |    seed: int = 2026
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
    ShapePattern("snail-frieze", "snailFrieze",
      """|def snail(turns: int) -> None:
         |    radius: float = 3
         |    for _ in range(turns):
         |        circle(radius, 180)
         |        radius = radius + 3
         |
         |
         |def main() -> None:
         |    for i in range(6):
         |        penup()
         |        goto(i * 60, 0)
         |        setheading(90)
         |        pendown()
         |        snail(8)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("triangle-rosette-9-triangles", "triangleRosette",
      """|def triangle(side: float) -> None:
         |    for _ in range(3):
         |        forward(side)
         |        left(120)
         |
         |
         |def main() -> None:
         |    for _ in range(9):
         |        triangle(150)
         |        left(40)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("terdragon-depth-3", "terdragon",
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
         |        terdragon(240, 3)
         |        right(120)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("hypocycloid", "hypocycloid",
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
         |    cusps: int = 4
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
    ShapePattern("leaf-wreath-12-leaves", "leafWreath",
      """|def leaf(size: float) -> None:
         |    circle(size, 90)
         |    left(90)
         |    circle(size, 90)
         |    left(90)
         |
         |
         |def main() -> None:
         |    leaves: int = 12
         |    for _ in range(leaves):
         |        penup()
         |        forward(4)
         |        pendown()
         |        circle(140, 360 / leaves / 2)
         |        right(45)
         |        leaf(30)
         |        left(45)
         |        circle(140, 360 / leaves / 2)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("maurer-rose-5-97", "maurerRose",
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
         |    d: int = 97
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
    ShapePattern("maze-seed-99", "maze",
      """|def main() -> None:
         |    size: float = 20
         |    seed: int = 99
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
    ShapePattern("whirl-91-degrees", "whirl",
      """|def main() -> None:
         |    length: float = 2
         |    for _ in range(120):
         |        forward(length)
         |        left(91)
         |        length = length + 2.5
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("arc-blossom-6-leaves", "arcBlossom",
      """|def arc(radius: float, angle: float) -> None:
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
         |    for _ in range(6):
         |        petal(120)
         |        left(60)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("pythagoras-tree-depth-4", "pythagorasTree",
      """|def square(side: float) -> None:
         |    for _ in range(4):
         |        forward(side)
         |        left(90)
         |
         |
         |def pythagoras(side: float, depth: int) -> None:
         |    square(side)
         |    if depth == 0:
         |        return
         |    small: float = side * 0.70711
         |    left(90)
         |    penup()
         |    forward(side)
         |    pendown()
         |    right(45)
         |    pythagoras(small, depth - 1)
         |    penup()
         |    forward(small)
         |    right(90)
         |    pendown()
         |    pythagoras(small, depth - 1)
         |    left(90)
         |    penup()
         |    backward(small)
         |    left(45)
         |    backward(side)
         |    pendown()
         |    right(90)
         |
         |
         |def main() -> None:
         |    pythagoras(70, 4)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("lissajous-figure-5-6", "lissajousFigure",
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
         |        goto(150 * sine(5 * t + 90), 150 * sine(6 * t))
         |        pendown()
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("arc-star-7-arcs", "arcStar",
      """|def main() -> None:
         |    points: int = 7
         |    for _ in range(points):
         |        circle(120, 80)
         |        left(180 - 80 + 360 / points)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("sierpinski-arrowhead-depth-7", "sierpinskiArrowhead",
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
         |    arrowhead(320, 7, 1)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("spirolateral-13-90", "spirolateral",
      """|def spirolateral(segments: int, angle: float, unit: float) -> None:
         |    for length in range(1, segments + 1):
         |        forward(length * unit)
         |        right(angle)
         |
         |
         |def main() -> None:
         |    for _ in range(4):
         |        spirolateral(13, 90, 8)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("concentric-polygons", "concentricPolygons",
      """|def polygon(corners: int, side: float) -> None:
         |    for _ in range(corners):
         |        forward(side)
         |        left(360 / corners)
         |
         |
         |def main() -> None:
         |    corners: int = 6
         |    for i in range(1, 11):
         |        penup()
         |        home()
         |        right(90)
         |        forward(i * 14)
         |        left(90)
         |        backward(i * 14 * 0.57735)
         |        pendown()
         |        polygon(corners, i * 14 * 1.1547)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("circle-grid-denser", "circleGrid",
      """|def ring(x: float, y: float, radius: float) -> None:
         |    penup()
         |    goto(x, y - radius)
         |    setheading(0)
         |    pendown()
         |    circle(radius)
         |
         |
         |def main() -> None:
         |    radius: float = 28
         |    for row in range(7):
         |        for col in range(7):
         |            ring(col * radius, row * radius, radius)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("times-table-factor-4", "timesTable",
      """|def main() -> None:
         |    points: int = 120
         |    factor: int = 4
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
         |""".stripMargin))
}

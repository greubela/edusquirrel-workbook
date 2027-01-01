package it.evadid.workbook.content.shapes

/** The shapes of the days of August, in their order. */
private[content] object AugustShapes {
  val patterns: Seq[ShapePattern] = Seq(
    ShapePattern("arc-wreath-6-arcs", "arcWreath",
      """|def main() -> None:
         |    for _ in range(6):
         |        circle(80, 180)
         |        left(180 - 60)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("snowflake-fractal-depth-4", "snowflakeFractal",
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
         |        arm(160, 4)
         |        left(60)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("lissajous-figure-1-2", "lissajousFigure",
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
         |        goto(150 * sine(1 * t + 90), 150 * sine(2 * t))
         |        pendown()
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("nested-polygons-5-to-12", "nestedPolygons",
      """|def polygon(corners: int, length: float) -> None:
         |    for _ in range(corners):
         |        forward(length)
         |        left(360 / corners)
         |
         |
         |def main() -> None:
         |    for corners in range(5, 13):
         |        polygon(corners, 50)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("cross-stitch-star", "crossStitch",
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
         |        ".....#.....",
         |        "....###....",
         |        "###########",
         |        ".#########.",
         |        "..#######..",
         |        "..###.###..",
         |        ".##.....##.",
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
    ShapePattern("rose-curve-k-2", "roseCurve",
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
         |    k: int = 2
         |    penup()
         |    for t in range(0, 361, 1):
         |        r: float = 150 * cosine(k * t)
         |        goto(r * cosine(t), r * sine(t))
         |        pendown()
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("terdragon", "terdragon",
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
         |        terdragon(240, 6)
         |        right(120)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("star-polygon-10-3", "starPolygon",
      """|def star(points: int, step: int, length: float) -> None:
         |    for _ in range(points):
         |        forward(length)
         |        right(360 * step / points)
         |
         |
         |def main() -> None:
         |    star(10, 3, 200)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("times-table-factor-3", "timesTable",
      """|def main() -> None:
         |    points: int = 120
         |    factor: int = 3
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
    ShapePattern("soap-bubbles-seed-5", "soapBubbles",
      """|def ring(x: float, y: float, radius: float) -> None:
         |    penup()
         |    goto(x, y - radius)
         |    setheading(0)
         |    pendown()
         |    circle(radius)
         |
         |
         |def main() -> None:
         |    seed: int = 5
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
    ShapePattern("pythagoras-tree-depth-3", "pythagorasTree",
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
         |    pythagoras(70, 3)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("spirolateral-8-72", "spirolateral",
      """|def spirolateral(segments: int, angle: float, unit: float) -> None:
         |    for length in range(1, segments + 1):
         |        forward(length * unit)
         |        right(angle)
         |
         |
         |def main() -> None:
         |    for _ in range(5):
         |        spirolateral(8, 72, 14)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("hexagram-tiling", "hexagramTiling",
      """|def triangle(x: float, y: float, side: float, heading: float) -> None:
         |    penup()
         |    goto(x, y)
         |    setheading(heading)
         |    pendown()
         |    for _ in range(3):
         |        forward(side)
         |        left(120)
         |
         |
         |def hexagram(cx: float, cy: float, side: float) -> None:
         |    height: float = side * 0.86603
         |    triangle(cx - side / 2, cy - height / 3, side, 0)
         |    triangle(cx + side / 2, cy + height / 3, side, 180)
         |
         |
         |def main() -> None:
         |    side: float = 60
         |    for row in range(5):
         |        for col in range(5):
         |            x: float = col * side
         |            if row % 2 == 1:
         |                x = x + side / 2
         |            hexagram(x, row * side * 0.86603, side)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("archimedean-spiral-8-turns", "archimedeanSpiral",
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
         |    turns: int = 8
         |    penup()
         |    for t in range(0, turns * 360 + 1, 4):
         |        r: float = t / 12
         |        goto(r * cosine(t), r * sine(t))
         |        pendown()
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("polygon-rosette-octagons", "polygonRosette",
      """|def polygon(corners: int, length: float) -> None:
         |    for _ in range(corners):
         |        forward(length)
         |        left(360 / corners)
         |
         |
         |def main() -> None:
         |    for _ in range(8):
         |        polygon(8, 45)
         |        left(45)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("honeycomb", "honeycomb",
      """|def polygon(corners: int, length: float) -> None:
         |    for _ in range(corners):
         |        forward(length)
         |        left(360 / corners)
         |
         |
         |def main() -> None:
         |    side: float = 30
         |    height: float = side * 1.73205
         |    for col in range(8):
         |        for row in range(6):
         |            cx: float = col * 1.5 * side
         |            cy: float = row * height
         |            if col % 2 == 1:
         |                cy = cy + height / 2
         |            penup()
         |            goto(cx - side / 2, cy - height / 2)
         |            setheading(0)
         |            pendown()
         |            polygon(6, side)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("sunflower-100-degrees", "sunflower",
      """|import math
         |
         |
         |def main() -> None:
         |    for i in range(1, 400):
         |        penup()
         |        home()
         |        setheading(i * 100)
         |        forward(7 * math.sqrt(i))
         |        pendown()
         |        circle(2 + i / 120)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("vicsek-cross-depth-2", "vicsekCross",
      """|def square(x: float, y: float, side: float) -> None:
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
         |    vicsek(0, 0, 324, 2)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("op-art-waves-inverted", "opArtWaves",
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
         |    gap: float = 2
         |    for row in range(24):
         |        wave(y, 12, 6)
         |        if row < 12:
         |            gap = gap + 1
         |        else:
         |            gap = gap - 1
         |        y = y + gap
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("beats-fast", "beats",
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
         |        y: float = 60 * sine(x * 5) * sine(x / 3)
         |        goto(x, y)
         |        pendown()
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("fractal-tree-40-degrees", "fractalTree",
      """|def tree(length: float, depth: int) -> None:
         |    if depth == 0:
         |        return
         |    forward(length)
         |    left(40)
         |    tree(length * 0.72, depth - 1)
         |    right(80)
         |    tree(length * 0.72, depth - 1)
         |    left(40)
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
    ShapePattern("star-polygon-5-2", "starPolygon",
      """|def star(points: int, step: int, length: float) -> None:
         |    for _ in range(points):
         |        forward(length)
         |        right(360 * step / points)
         |
         |
         |def main() -> None:
         |    star(5, 2, 200)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("pursuit-curve-8-corners", "pursuitCurve",
      """|def main() -> None:
         |    corners: int = 8
         |    side: float = 120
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
    ShapePattern("maze-seed-2026", "maze",
      """|def main() -> None:
         |    size: float = 20
         |    seed: int = 2026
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
    ShapePattern("concentric-polygons-3-corners", "concentricPolygons",
      """|def polygon(corners: int, side: float) -> None:
         |    for _ in range(corners):
         |        forward(side)
         |        left(360 / corners)
         |
         |
         |def main() -> None:
         |    corners: int = 3
         |    for i in range(1, 11):
         |        penup()
         |        home()
         |        right(90)
         |        forward(i * 14)
         |        left(90)
         |        backward(i * 14 * 1.73205)
         |        pendown()
         |        polygon(corners, i * 14 * 3.4641)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("whirl-119-degrees", "whirl",
      """|def main() -> None:
         |    length: float = 2
         |    for _ in range(120):
         |        forward(length)
         |        left(119)
         |        length = length + 2.5
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("moire-circles-diagonal", "moireCircles",
      """|def ring(x: float, y: float, radius: float) -> None:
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
         |        ring(30, 30, i * 8)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("dragon-curve-depth-8", "dragonCurve",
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
         |    dragon(300, 8, 1)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("epicycloid-wheel-90", "epicycloid",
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
         |    small: float = 90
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
    ShapePattern("triangle-rosette-12-triangles", "triangleRosette",
      """|def triangle(side: float) -> None:
         |    for _ in range(3):
         |        forward(side)
         |        left(120)
         |
         |
         |def main() -> None:
         |    for _ in range(12):
         |        triangle(150)
         |        left(30)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("h-tree-depth-5", "hTree",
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
         |    h_tree(0, 0, 200, 5)
         |
         |
         |main()
         |""".stripMargin))
}

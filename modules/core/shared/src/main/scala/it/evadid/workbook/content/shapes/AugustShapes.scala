package it.evadid.workbook.content.shapes

import it.evadid.workbook.content.shapes.ShapeExercise.*
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice

/** The shapes of the days of August, in their order. */
private[content] object AugustShapes {
  val patterns: Seq[Choice] = Seq(
    measured("arc-wreath-6-arcs", "arcWreath", 6)(n =>
      s"""|def main() -> None:
          |    for _ in range($n):
          |        circle(80, 180)
          |        left(180 - 60)
          |
          |
          |main()
          |""".stripMargin),
    measured("snowflake-fractal-depth-4", "snowflakeFractal", 4)(n =>
      s"""|def arm(length: float, depth: int) -> None:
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
          |        arm(160, $n)
          |        left(60)
          |
          |
          |main()
          |""".stripMargin),
    measured("lissajous-figure-1-2", "lissajousFigure", 1, 2)((n, k) =>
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
    measured("nested-polygons-5-to-12", "nestedPolygons", 12)(n =>
      s"""|def polygon(corners: int, length: float) -> None:
          |    for _ in range(corners):
          |        forward(length)
          |        left(360 / corners)
          |
          |
          |def main() -> None:
          |    for corners in range(5, ${n + 1}):
          |        polygon(corners, 50)
          |
          |
          |main()
          |""".stripMargin),
    recreate("cross-stitch-star", "crossStitchStar",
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
         |""".stripMargin, Some("11")),
    measured("rose-curve-k-2", "roseCurve", 4)(n =>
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
    measured("terdragon", "terdragon", 6)(n =>
      s"""|def terdragon(length: float, depth: int) -> None:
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
          |        terdragon(240, $n)
          |        right(120)
          |
          |
          |main()
          |""".stripMargin),
    measured("star-polygon-10-3", "starPolygon", 10)(n =>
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
    measured("times-table-factor-3", "timesTable", 3)(n =>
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
    measured("soap-bubbles-seed-5", "soapBubbles", 5)(n =>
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
    measured("pythagoras-tree-depth-3", "pythagorasTree", 3)(n =>
      s"""|def square(side: float) -> None:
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
          |    pythagoras(70, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("spirolateral-8-72", "spirolateral", 8)(n =>
      s"""|def spirolateral(segments: int, angle: float, unit: float) -> None:
          |    for length in range(1, segments + 1):
          |        forward(length * unit)
          |        right(angle)
          |
          |
          |def main() -> None:
          |    for _ in range(5):
          |        spirolateral($n, 72, 14)
          |
          |
          |main()
          |""".stripMargin),
    recreate("hexagram-tiling", "hexagramTiling",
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
    measured("archimedean-spiral-8-turns", "archimedeanSpiral", 8)(n =>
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
    measured("polygon-rosette-octagons", "polygonRosette", 8)(n =>
      s"""|def polygon(corners: int, length: float) -> None:
          |    for _ in range(corners):
          |        forward(length)
          |        left(360 / corners)
          |
          |
          |def main() -> None:
          |    for _ in range(8):
          |        polygon($n, 45)
          |        left(45)
          |
          |
          |main()
          |""".stripMargin),
    measured("honeycomb", "honeycomb", 8)(n =>
      s"""|def polygon(corners: int, length: float) -> None:
          |    for _ in range(corners):
          |        forward(length)
          |        left(360 / corners)
          |
          |
          |def main() -> None:
          |    side: float = 30
          |    height: float = side * 1.73205
          |    for col in range($n):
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
    measured("sunflower-100-degrees", "sunflower", 100)(n =>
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
    measured("vicsek-cross-depth-2", "vicsekCross", 2)(n =>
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
    measured("op-art-waves-inverted", "opArtWaves", 2)(n =>
      s"""|def wave(y: float, radius: float, count: int) -> None:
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
          |    gap: float = $n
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
    measured("beats-fast", "beats", 5)(n =>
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
          |    penup()
          |    for x in range(0, 601, 2):
          |        y: float = 60 * sine(x * $n) * sine(x / 3)
          |        goto(x, y)
          |        pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("fractal-tree-40-degrees", "fractalTree", 40)(n =>
      s"""|def tree(length: float, depth: int) -> None:
          |    if depth == 0:
          |        return
          |    forward(length)
          |    left($n)
          |    tree(length * 0.72, depth - 1)
          |    right(${2 * n})
          |    tree(length * 0.72, depth - 1)
          |    left($n)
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
    measured("star-polygon-5-2", "starPolygon", 5)(n =>
      s"""|def star(points: int, step: int, length: float) -> None:
          |    for _ in range(points):
          |        forward(length)
          |        right(360 * step / points)
          |
          |
          |def main() -> None:
          |    star($n, 2, 200)
          |
          |
          |main()
          |""".stripMargin),
    measured("pursuit-curve-8-corners", "pursuitCurve", 8)(n =>
      s"""|def main() -> None:
          |    corners: int = $n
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
    measured("maze-seed-2026", "maze", 2026)(n =>
      s"""|def main() -> None:
          |    size: float = 20
          |    seed: int = $n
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
    measured("concentric-polygons-3-corners", "concentricPolygons", 3)(n =>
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
          |        backward(i * 14 * 1.73205)
          |        pendown()
          |        polygon(corners, i * 14 * 3.4641)
          |
          |
          |main()
          |""".stripMargin),
    measured("whirl-119-degrees", "whirl", 119)(n =>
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
    measured("moire-circles-diagonal", "moireCircles", 30)(n =>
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
          |        ring($n, 30, i * 8)
          |
          |
          |main()
          |""".stripMargin),
    measured("dragon-curve-depth-8", "dragonCurve", 8)(n =>
      s"""|def dragon(length: float, depth: int, turn: int) -> None:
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
          |    dragon(300, $n, 1)
          |
          |
          |main()
          |""".stripMargin),
    measured("epicycloid-wheel-90", "epicycloid", 1)(n =>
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
          |    big: float = 90
          |    small: float = big / $n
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
    measured("triangle-rosette-12-triangles", "triangleRosette", 12)(n =>
      s"""|def triangle(side: float) -> None:
          |    for _ in range(3):
          |        forward(side)
          |        left(120)
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        triangle(150)
          |        left(30)
          |
          |
          |main()
          |""".stripMargin),
    measured("h-tree-depth-5", "hTree", 5)(n =>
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
          |""".stripMargin))
}

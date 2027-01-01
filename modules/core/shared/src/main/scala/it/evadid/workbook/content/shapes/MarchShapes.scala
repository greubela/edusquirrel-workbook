package it.evadid.workbook.content.shapes

import it.evadid.workbook.content.shapes.ShapeExercise.*
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice

/** The shapes of the days of March, in their order. */
private[content] object MarchShapes {
  val patterns: Seq[Choice] = Seq(
    measured("eight-star-tiling", "eightStarTiling", 1.41421)(n =>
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
    measured("spirolateral-11-90", "spirolateral", 11)(n =>
      s"""|def spirolateral(segments: int, angle: float, unit: float) -> None:
          |    for length in range(1, segments + 1):
          |        forward(length * unit)
          |        right(angle)
          |
          |
          |def main() -> None:
          |    for _ in range(4):
          |        spirolateral($n, 90, 10)
          |
          |
          |main()
          |""".stripMargin),
    measured("pythagoras-tree", "pythagorasTree", 6)(n =>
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
    measured("star-polygon-12-5", "starPolygon", 12)(n =>
      s"""|def star(points: int, step: int, length: float) -> None:
          |    for _ in range(points):
          |        forward(length)
          |        right(360 * step / points)
          |
          |
          |def main() -> None:
          |    star($n, 5, 200)
          |
          |
          |main()
          |""".stripMargin),
    measured("circles-on-a-spiral-golden-angle", "circlesOnASpiral", 137.508)(n =>
      s"""|import math
          |
          |
          |def main() -> None:
          |    for i in range(1, 60):
          |        penup()
          |        home()
          |        setheading(i * $n)
          |        forward(4 * i)
          |        right(90)
          |        pendown()
          |        circle(math.sqrt(i) * 2.5)
          |
          |
          |main()
          |""".stripMargin),
    measured("koch-antisnowflake", "kochAntisnowflake", 4)(n =>
      s"""|def koch(length: float, depth: int) -> None:
          |    if depth == 0:
          |        forward(length)
          |    else:
          |        koch(length / 3, depth - 1)
          |        right(60)
          |        koch(length / 3, depth - 1)
          |        left(120)
          |        koch(length / 3, depth - 1)
          |        right(60)
          |        koch(length / 3, depth - 1)
          |
          |
          |def main() -> None:
          |    for _ in range(3):
          |        koch(300, $n)
          |        right(120)
          |
          |
          |main()
          |""".stripMargin),
    measured("square-whirl-offset-20", "squareWhirl", 15)(n =>
      s"""|def whirl(size: float, turn: int) -> None:
          |    side: float = size
          |    for _ in range($n):
          |        for _ in range(4):
          |            forward(side)
          |            left(90 * turn)
          |        forward(side * 0.2)
          |        left(14.04 * turn)
          |        side = side * 0.8246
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
    measured("arc-blossom-5-leaves", "arcBlossom", 5)(n =>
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
          |        left(72)
          |
          |
          |main()
          |""".stripMargin),
    measured("h-tree-depth-2", "hTree", 2)(n =>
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
    measured("logarithmic-spiral-wide", "logarithmicSpiral", 20)(n =>
      s"""|def main() -> None:
          |    length: float = 1
          |    for _ in range(90):
          |        forward(length)
          |        left($n)
          |        length = length * 1.05
          |
          |
          |main()
          |""".stripMargin),
    measured("ice-crystal-30-degrees", "iceCrystal", 30)(n =>
      s"""|def twig(length: float) -> None:
          |    left($n)
          |    forward(length)
          |    backward(length)
          |    right(${2 * n})
          |    forward(length)
          |    backward(length)
          |    left($n)
          |
          |
          |def arm(length: float) -> None:
          |    for _ in range(3):
          |        forward(length / 3)
          |        twig(length / 4)
          |    forward(length / 4)
          |    backward(length + length / 4)
          |
          |
          |def main() -> None:
          |    for _ in range(6):
          |        arm(150)
          |        left(60)
          |
          |
          |main()
          |""".stripMargin),
    measured("moire-circles-offset-80", "moireCircles", 80)(n =>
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
    measured("cesaro-square-depth-2", "cesaroSquare", 2)(n =>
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
    measured("times-table-factor-7", "timesTable", 7)(n =>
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
    measured("leaf-wreath-24-leaves", "leafWreath", 24)(n =>
      s"""|def leaf(size: float) -> None:
          |    circle(size, 90)
          |    left(90)
          |    circle(size, 90)
          |    left(90)
          |
          |
          |def main() -> None:
          |    leaves: int = $n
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
    measured("maurer-rose-2-29", "maurerRose", 2, 29)((n, k) =>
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
    recreate("cross-stitch-mushroom", "crossStitchMushroom",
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
         |        "..#####..",
         |        ".#######.",
         |        "##.###.##",
         |        "#########",
         |        "...###...",
         |        "...###...",
         |        "..#####..",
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
    measured("star-polygon-20-9", "starPolygon", 20)(n =>
      s"""|def star(points: int, step: int, length: float) -> None:
          |    for _ in range(points):
          |        forward(length)
          |        right(360 * step / points)
          |
          |
          |def main() -> None:
          |    star($n, 9, 200)
          |
          |
          |main()
          |""".stripMargin),
    measured("pursuit-curve-5-corners", "pursuitCurve", 5)(n =>
      s"""|def main() -> None:
          |    corners: int = $n
          |    side: float = 180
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
    measured("gosper-curve", "gosperCurve", 3)(n =>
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
          |    gosper_a(12, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("gear-24-teeth", "gear", 24)(n =>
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
    measured("whirl-135-degrees", "whirl", 135)(n =>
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
    measured("honeycomb-small", "honeycomb", 13)(n =>
      s"""|def polygon(corners: int, length: float) -> None:
          |    for _ in range(corners):
          |        forward(length)
          |        left(360 / corners)
          |
          |
          |def main() -> None:
          |    side: float = 18
          |    height: float = side * 1.73205
          |    for col in range($n):
          |        for row in range(10):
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
    measured("star-fractal-depth-3", "starFractal", 3)(n =>
      s"""|def star(size: float, depth: int) -> None:
          |    for _ in range(5):
          |        forward(size)
          |        if depth > 0:
          |            right(36 + 180)
          |            star(size * 0.35, depth - 1)
          |            left(36 + 180)
          |        right(144)
          |
          |
          |def main() -> None:
          |    star(240, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("rose-curve", "roseCurve", 5)(n =>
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
    measured("truchet-tiles-seed-7", "truchetTiles", 7)(n =>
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
    measured("spider-web-6-spokes", "spiderWeb", 6)(n =>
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
          |        side: float = 2 * radius * 0.5
          |        for _ in range(spokes):
          |            forward(side)
          |            left(360 / spokes)
          |
          |
          |main()
          |""".stripMargin),
    measured("polygon-spiral-squares", "polygonSpiral", 4)(n =>
      s"""|def polygon(corners: int, length: float) -> None:
          |    for _ in range(corners):
          |        forward(length)
          |        left(360 / corners)
          |
          |
          |def main() -> None:
          |    side: float = 200
          |    for _ in range(20):
          |        polygon($n, side)
          |        forward(side / 4)
          |        left(14)
          |        side = side * 0.9
          |
          |
          |main()
          |""".stripMargin),
    measured("maze-seed-1", "maze", 1)(n =>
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
    measured("star-wreath", "starWreath", 10)(n =>
      s"""|def star(length: float) -> None:
          |    for _ in range(5):
          |        forward(length)
          |        right(144)
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        star(70)
          |        penup()
          |        forward(70)
          |        pendown()
          |        right(36)
          |
          |
          |main()
          |""".stripMargin),
    measured("wave-blossom-12-waves", "waveBlossom", 12)(n =>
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
          |""".stripMargin))
}

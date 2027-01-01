package it.evadid.workbook.content.shapes

import it.evadid.workbook.content.shapes.ShapeExercise.*
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice

/** The shapes of the days of August, in their order. */
private[content] object AugustShapes {
  val patterns: Seq[Choice] = Seq(
    measured("arc-wreath-6-arcs", "arcWreath", 6)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        turtle.circle(80, 180)
          |        turtle.left(180 - 60)
          |
          |
          |main()
          |""".stripMargin),
    measured("snowflake-fractal-depth-4", "snowflakeFractal", 4)(n =>
      s"""|import turtle
          |
          |
          |def arm(length: float, depth: int) -> None:
          |    if depth == 0:
          |        turtle.forward(length)
          |        turtle.backward(length)
          |        return
          |    turtle.forward(length / 2)
          |    turtle.left(60)
          |    arm(length / 3, depth - 1)
          |    turtle.right(120)
          |    arm(length / 3, depth - 1)
          |    turtle.left(60)
          |    arm(length / 2, depth - 1)
          |    turtle.backward(length / 2)
          |
          |
          |def main() -> None:
          |    for _ in range(6):
          |        arm(160, $n)
          |        turtle.left(60)
          |
          |
          |main()
          |""".stripMargin),
    measured("lissajous-figure-1-2", "lissajousFigure", 1, 2)((n, k) =>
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
    measured("nested-polygons-5-to-12", "nestedPolygons", 12)(n =>
      s"""|import turtle
          |
          |
          |def polygon(corners: int, length: float) -> None:
          |    for _ in range(corners):
          |        turtle.forward(length)
          |        turtle.left(360 / corners)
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
    measured("rose-curve-4", "roseCurve", 4)(n =>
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
    measured("terdragon", "terdragon", 6)(n =>
      s"""|import turtle
          |
          |
          |def terdragon(length: float, depth: int) -> None:
          |    if depth == 0:
          |        turtle.forward(length)
          |        return
          |    part: float = length / 1.73205
          |    terdragon(part, depth - 1)
          |    turtle.left(120)
          |    terdragon(part, depth - 1)
          |    turtle.right(120)
          |    terdragon(part, depth - 1)
          |
          |
          |def main() -> None:
          |    for _ in range(3):
          |        terdragon(240, $n)
          |        turtle.right(120)
          |
          |
          |main()
          |""".stripMargin),
    measured("star-polygon-10-3", "starPolygon", 10)(n =>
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
          |    star($n, 3, 200)
          |
          |
          |main()
          |""".stripMargin),
    measured("times-table-factor-3", "timesTable", 3)(n =>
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
    measured("soap-bubbles-seed-5", "soapBubbles", 5)(n =>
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
      s"""|import turtle
          |
          |
          |def square(side: float) -> None:
          |    for _ in range(4):
          |        turtle.forward(side)
          |        turtle.left(90)
          |
          |
          |def pythagoras(side: float, depth: int) -> None:
          |    square(side)
          |    if depth == 0:
          |        return
          |    small: float = side * 0.70711
          |    turtle.left(90)
          |    turtle.penup()
          |    turtle.forward(side)
          |    turtle.pendown()
          |    turtle.right(45)
          |    pythagoras(small, depth - 1)
          |    turtle.penup()
          |    turtle.forward(small)
          |    turtle.right(90)
          |    turtle.pendown()
          |    pythagoras(small, depth - 1)
          |    turtle.left(90)
          |    turtle.penup()
          |    turtle.backward(small)
          |    turtle.left(45)
          |    turtle.backward(side)
          |    turtle.pendown()
          |    turtle.right(90)
          |
          |
          |def main() -> None:
          |    pythagoras(70, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("spirolateral-8-72", "spirolateral", 8)(n =>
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
          |    for _ in range(5):
          |        spirolateral($n, 72, 14)
          |
          |
          |main()
          |""".stripMargin),
    recreate("hexagram-tiling", "hexagramTiling",
      """|import turtle
         |
         |
         |def triangle(x: float, y: float, side: float, heading: float) -> None:
         |    turtle.penup()
         |    turtle.goto(x, y)
         |    turtle.setheading(heading)
         |    turtle.pendown()
         |    for _ in range(3):
         |        turtle.forward(side)
         |        turtle.left(120)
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
          |    turns: int = $n
          |    turtle.penup()
          |    for t in range(0, turns * 360 + 1, 4):
          |        r: float = t / 12
          |        turtle.goto(r * cosine(t), r * sine(t))
          |        turtle.pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("polygon-rosette-octagons", "polygonRosette", 8)(n =>
      s"""|import turtle
          |
          |
          |def polygon(corners: int, length: float) -> None:
          |    for _ in range(corners):
          |        turtle.forward(length)
          |        turtle.left(360 / corners)
          |
          |
          |def main() -> None:
          |    for _ in range(8):
          |        polygon($n, 45)
          |        turtle.left(45)
          |
          |
          |main()
          |""".stripMargin),
    measured("honeycomb", "honeycomb", 8)(n =>
      s"""|import turtle
          |
          |
          |def polygon(corners: int, length: float) -> None:
          |    for _ in range(corners):
          |        turtle.forward(length)
          |        turtle.left(360 / corners)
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
          |            turtle.penup()
          |            turtle.goto(cx - side / 2, cy - height / 2)
          |            turtle.setheading(0)
          |            turtle.pendown()
          |            polygon(6, side)
          |
          |
          |main()
          |""".stripMargin),
    measured("sunflower-100-degrees", "sunflower", 100)(n =>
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
    measured("vicsek-cross-depth-2", "vicsekCross", 2)(n =>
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
          |        y: float = 60 * sine(x * $n) * sine(x / 3)
          |        turtle.goto(x, y)
          |        turtle.pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("fractal-tree-40-degrees", "fractalTree", 40)(n =>
      s"""|import turtle
          |
          |
          |def tree(length: float, depth: int) -> None:
          |    if depth == 0:
          |        return
          |    turtle.forward(length)
          |    turtle.left($n)
          |    tree(length * 0.72, depth - 1)
          |    turtle.right(${2 * n})
          |    tree(length * 0.72, depth - 1)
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
    measured("star-polygon-5-2", "starPolygon", 5)(n =>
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
          |    star($n, 2, 200)
          |
          |
          |main()
          |""".stripMargin),
    measured("pursuit-curve-8-corners", "pursuitCurve", 8)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    corners: int = $n
          |    side: float = 120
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
    measured("maze-seed-2026", "maze", 2026)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    size: float = 20
          |    seed: int = $n
          |    for row in range(16):
          |        for col in range(16):
          |            seed = (seed * 75 + 74) % 65537
          |            turtle.penup()
          |            if seed < 32768:
          |                turtle.goto(col * size, row * size)
          |                turtle.pendown()
          |                turtle.goto(col * size + size, row * size + size)
          |            else:
          |                turtle.goto(col * size, row * size + size)
          |                turtle.pendown()
          |                turtle.goto(col * size + size, row * size)
          |
          |
          |main()
          |""".stripMargin),
    measured("concentric-polygons-3-corners", "concentricPolygons", 3)(n =>
      s"""|import turtle
          |
          |
          |def polygon(corners: int, side: float) -> None:
          |    for _ in range(corners):
          |        turtle.forward(side)
          |        turtle.left(360 / corners)
          |
          |
          |def main() -> None:
          |    corners: int = $n
          |    for i in range(1, 11):
          |        turtle.penup()
          |        turtle.home()
          |        turtle.right(90)
          |        turtle.forward(i * 14)
          |        turtle.left(90)
          |        turtle.backward(i * 14 * 1.73205)
          |        turtle.pendown()
          |        polygon(corners, i * 14 * 3.4641)
          |
          |
          |main()
          |""".stripMargin),
    measured("whirl-119-degrees", "whirl", 119)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    length: float = 2
          |    for _ in range(120):
          |        turtle.forward(length)
          |        turtle.left($n)
          |        length = length + 2.5
          |
          |
          |main()
          |""".stripMargin),
    measured("moire-circles-diagonal", "moireCircles", 30)(n =>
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
          |def main() -> None:
          |    for i in range(1, 21):
          |        ring(0, 0, i * 8)
          |        ring($n, 30, i * 8)
          |
          |
          |main()
          |""".stripMargin),
    measured("dragon-curve-depth-8", "dragonCurve", 8)(n =>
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
    measured("epicycloid-1", "epicycloid", 1)(n =>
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
          |    big: float = 90
          |    small: float = big / $n
          |    turtle.penup()
          |    for t in range(0, 361, 2):
          |        x: float = (big + small) * cosine(t) - small * cosine((big + small) / small * t)
          |        y: float = (big + small) * sine(t) - small * sine((big + small) / small * t)
          |        turtle.goto(x, y)
          |        turtle.pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("triangle-rosette-12-triangles", "triangleRosette", 12)(n =>
      s"""|import turtle
          |
          |
          |def triangle(side: float) -> None:
          |    for _ in range(3):
          |        turtle.forward(side)
          |        turtle.left(120)
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        triangle(150)
          |        turtle.left(30)
          |
          |
          |main()
          |""".stripMargin),
    measured("h-tree-depth-5", "hTree", 5)(n =>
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

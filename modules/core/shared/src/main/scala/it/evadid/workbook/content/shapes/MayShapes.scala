package it.evadid.workbook.content.shapes

/** The shapes of the days of May, in their order. */
private[content] object MayShapes {
  val patterns: Seq[ShapePattern] = Seq(
    ShapePattern("soap-bubbles", "soapBubbles",
      """|def ring(x: float, y: float, radius: float) -> None:
         |    penup()
         |    goto(x, y - radius)
         |    setheading(0)
         |    pendown()
         |    circle(radius)
         |
         |
         |def main() -> None:
         |    seed: int = 77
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
    ShapePattern("arc-blossom-12-leaves", "arcBlossom",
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
         |    for _ in range(12):
         |        petal(120)
         |        left(30)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("levy-curve-depth-8", "levyCurve",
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
         |    levy(200, 8)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("truchet-tiles-seed-1", "truchetTiles",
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
         |    seed: int = 1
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
    ShapePattern("beats-slow", "beats",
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
         |        y: float = 60 * sine(x * 2) * sine(x)
         |        goto(x, y)
         |        pendown()
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("terdragon-depth-5", "terdragon",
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
         |        terdragon(240, 5)
         |        right(120)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("polygon-rosette-squares", "polygonRosette",
      """|def polygon(corners: int, length: float) -> None:
         |    for _ in range(corners):
         |        forward(length)
         |        left(360 / corners)
         |
         |
         |def main() -> None:
         |    for _ in range(18):
         |        polygon(4, 80)
         |        left(20)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("whirl-145-degrees", "whirl",
      """|def main() -> None:
         |    length: float = 2
         |    for _ in range(120):
         |        forward(length)
         |        left(145)
         |        length = length + 2.5
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("triangle-kaleidoscope", "triangleKaleidoscope",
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
         |def nested(x: float, y: float, side: float, up: int) -> None:
         |    heading: float = 0
         |    if up == 0:
         |        heading = 180
         |    for k in range(4):
         |        shrink: float = 1 - k * 0.25
         |        offset: float = (1 - shrink) / 2
         |        triangle(x, y, side * shrink, heading)
         |        penup()
         |        goto(x, y)
         |        setheading(heading + 30)
         |        forward(side * offset * 1.1547)
         |        x = xcor()
         |        y = ycor()
         |
         |
         |def main() -> None:
         |    side: float = 60
         |    height: float = side * 0.86603
         |    for row in range(5):
         |        for col in range(5):
         |            x: float = col * side + (row % 2) * side / 2
         |            y: float = row * height
         |            nested(x, y, side, 1)
         |            nested(x + side * 1.5, y + height, side, 0)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("arc-wreath", "arcWreath",
      """|def main() -> None:
         |    for _ in range(12):
         |        circle(80, 180)
         |        left(180 - 30)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("times-table-factor-34", "timesTable",
      """|def main() -> None:
         |    points: int = 120
         |    factor: int = 34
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
    ShapePattern("sierpinski-triangle-depth-6", "sierpinskiTriangle",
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
         |    sierpinski(320, 6)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("sunflower-222-5-degrees", "sunflower",
      """|import math
         |
         |
         |def main() -> None:
         |    for i in range(1, 400):
         |        penup()
         |        home()
         |        setheading(i * 222.5)
         |        forward(7 * math.sqrt(i))
         |        pendown()
         |        circle(2 + i / 120)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("star-polygon", "starPolygon",
      """|def star(points: int, step: int, length: float) -> None:
         |    for _ in range(points):
         |        forward(length)
         |        right(360 * step / points)
         |
         |
         |def main() -> None:
         |    star(7, 3, 200)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("heart-curve", "heartCurve",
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
         |    for t in range(0, 361, 2):
         |        s: float = sine(t)
         |        x: float = 16 * s * s * s
         |        y: float = 13 * cosine(t) - 5 * cosine(2 * t) - 2 * cosine(3 * t) - cosine(4 * t)
         |        goto(8 * x, 8 * y)
         |        pendown()
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("zigzag-stripes", "zigzagStripes",
      """|def zigzag(x: float, y: float, teeth: int, size: float) -> None:
         |    penup()
         |    goto(x, y)
         |    setheading(45)
         |    pendown()
         |    for _ in range(teeth):
         |        forward(size)
         |        right(90)
         |        forward(size)
         |        left(90)
         |
         |
         |def main() -> None:
         |    for row in range(14):
         |        zigzag(0, row * 14, 7, 30)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("triangle-rosette-36-triangles", "triangleRosette",
      """|def triangle(side: float) -> None:
         |    for _ in range(3):
         |        forward(side)
         |        left(120)
         |
         |
         |def main() -> None:
         |    for _ in range(36):
         |        triangle(150)
         |        left(10)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("zigzag-spiral-121-degrees", "zigzagSpiral",
      """|def main() -> None:
         |    length: float = 10
         |    for i in range(80):
         |        left(30)
         |        forward(length / 2)
         |        right(60)
         |        forward(length / 2)
         |        left(30)
         |        left(121)
         |        length = length + 2
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("moire-circles-offset-16", "moireCircles",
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
         |        ring(16, 0, i * 8)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("square-spiral-144-degrees", "squareSpiral",
      """|def main() -> None:
         |    length: float = 5
         |    for _ in range(60):
         |        forward(length)
         |        left(144)
         |        length = length + 5
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("clock-face", "clockFace",
      """|def main() -> None:
         |    for minute in range(60):
         |        penup()
         |        home()
         |        setheading(90 - minute * 6)
         |        forward(150)
         |        pendown()
         |        if minute % 5 == 0:
         |            forward(25)
         |        else:
         |            forward(10)
         |    penup()
         |    goto(0, -180)
         |    setheading(0)
         |    pendown()
         |    circle(180)
         |    penup()
         |    home()
         |    pendown()
         |    setheading(90)
         |    forward(120)
         |    penup()
         |    home()
         |    pendown()
         |    setheading(-30)
         |    forward(80)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("cross-stitch-smiley", "crossStitch",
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
         |        ".#.....#.",
         |        "#..#.#..#",
         |        "#.......#",
         |        "#.#...#.#",
         |        "#..###..#",
         |        ".#.....#.",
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
    ShapePattern("spirograph-wheel-36", "spirograph",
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
         |    small: float = 36
         |    pen: float = 60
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
    ShapePattern("pythagoras-tree-depth-5", "pythagorasTree",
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
         |    pythagoras(70, 5)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("maze-seed-4711", "maze",
      """|def main() -> None:
         |    size: float = 20
         |    seed: int = 4711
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
    ShapePattern("epicycloid", "epicycloid",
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
         |    small: float = 30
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
    ShapePattern("pinwheel-12-wings", "pinwheel",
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
         |    for _ in range(12):
         |        blade(150)
         |        left(30)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("fractal-tree-15-degrees", "fractalTree",
      """|def tree(length: float, depth: int) -> None:
         |    if depth == 0:
         |        return
         |    forward(length)
         |    left(15)
         |    tree(length * 0.72, depth - 1)
         |    right(30)
         |    tree(length * 0.72, depth - 1)
         |    left(15)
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
    ShapePattern("maurer-rose-4-73", "maurerRose",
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
         |    d: int = 73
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
    ShapePattern("fan", "fan",
      """|def main() -> None:
         |    for i in range(1, 16):
         |        penup()
         |        home()
         |        setheading(0)
         |        forward(i * 10)
         |        setheading(90)
         |        pendown()
         |        circle(i * 10, 180)
         |    penup()
         |    home()
         |    pendown()
         |    for i in range(13):
         |        penup()
         |        home()
         |        setheading(i * 15)
         |        pendown()
         |        forward(150)
         |
         |
         |main()
         |""".stripMargin),
    ShapePattern("star-polygon-7-2", "starPolygon",
      """|def star(points: int, step: int, length: float) -> None:
         |    for _ in range(points):
         |        forward(length)
         |        right(360 * step / points)
         |
         |
         |def main() -> None:
         |    star(7, 2, 200)
         |
         |
         |main()
         |""".stripMargin))
}

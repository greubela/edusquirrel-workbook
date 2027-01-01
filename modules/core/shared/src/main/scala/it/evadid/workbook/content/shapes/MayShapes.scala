package it.evadid.workbook.content.shapes

import it.evadid.workbook.content.shapes.ShapeExercise.*
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice

/** The shapes of the days of May, in their order. */
private[content] object MayShapes {
  val patterns: Seq[Choice] = Seq(
    measured("soap-bubbles", "soapBubbles", 77)(n =>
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
    measured("arc-blossom-12-leaves", "arcBlossom", 12)(n =>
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
          |        left(30)
          |
          |
          |main()
          |""".stripMargin),
    measured("levy-curve-depth-8", "levyCurve", 8)(n =>
      s"""|def levy(length: float, depth: int) -> None:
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
          |    levy(200, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("truchet-tiles-seed-1", "truchetTiles", 1)(n =>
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
    measured("beats-slow", "beats", 2)(n =>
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
          |        y: float = 60 * sine(x * $n) * sine(x)
          |        goto(x, y)
          |        pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("terdragon-depth-5", "terdragon", 5)(n =>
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
    measured("polygon-rosette-squares", "polygonRosette", 4)(n =>
      s"""|def polygon(corners: int, length: float) -> None:
          |    for _ in range(corners):
          |        forward(length)
          |        left(360 / corners)
          |
          |
          |def main() -> None:
          |    for _ in range(18):
          |        polygon($n, 80)
          |        left(20)
          |
          |
          |main()
          |""".stripMargin),
    measured("whirl-145-degrees", "whirl", 145)(n =>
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
    recreate("triangle-kaleidoscope", "triangleKaleidoscope",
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
    measured("arc-wreath", "arcWreath", 12)(n =>
      s"""|def main() -> None:
          |    for _ in range($n):
          |        circle(80, 180)
          |        left(180 - 30)
          |
          |
          |main()
          |""".stripMargin),
    measured("times-table-factor-34", "timesTable", 34)(n =>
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
    measured("sierpinski-triangle-depth-6", "sierpinskiTriangle", 6)(n =>
      s"""|def sierpinski(length: float, depth: int) -> None:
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
          |    sierpinski(320, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("sunflower-222-5-degrees", "sunflower", 222.5)(n =>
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
    measured("star-polygon", "starPolygon", 7, 3)((n, k) =>
      s"""|def star(points: int, step: int, length: float) -> None:
          |    for _ in range(points):
          |        forward(length)
          |        right(360 * step / points)
          |
          |
          |def main() -> None:
          |    star($n, $k, 200)
          |
          |
          |main()
          |""".stripMargin),
    recreate("heart-curve", "heartCurve",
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
    recreate("zigzag-stripes", "zigzagStripes",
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
    measured("triangle-rosette-36-triangles", "triangleRosette", 36)(n =>
      s"""|def triangle(side: float) -> None:
          |    for _ in range(3):
          |        forward(side)
          |        left(120)
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        triangle(150)
          |        left(10)
          |
          |
          |main()
          |""".stripMargin),
    measured("zigzag-spiral-121-degrees", "zigzagSpiral", 121)(n =>
      s"""|def main() -> None:
          |    length: float = 10
          |    for i in range(80):
          |        left(30)
          |        forward(length / 2)
          |        right(60)
          |        forward(length / 2)
          |        left(30)
          |        left($n)
          |        length = length + 2
          |
          |
          |main()
          |""".stripMargin),
    measured("moire-circles-offset-16", "moireCircles", 16)(n =>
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
    measured("square-spiral-144-degrees", "squareSpiral", 144)(n =>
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
    recreate("clock-face", "clockFace",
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
    recreate("cross-stitch-smiley", "crossStitchSmiley",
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
    measured("spirograph-wheel-36", "spirograph", 10)(n =>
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
    measured("pythagoras-tree-depth-5", "pythagorasTree", 5)(n =>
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
    measured("maze-seed-4711", "maze", 4711)(n =>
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
    measured("epicycloid", "epicycloid", 3)(n =>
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
    measured("pinwheel-12-wings", "pinwheel", 12)(n =>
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
          |        left(30)
          |
          |
          |main()
          |""".stripMargin),
    measured("fractal-tree-15-degrees", "fractalTree", 15)(n =>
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
    measured("maurer-rose-4-73", "maurerRose", 4, 73)((n, k) =>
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
    recreate("fan", "fan",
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
    measured("star-polygon-7-2", "starPolygon", 7, 2)((n, k) =>
      s"""|def star(points: int, step: int, length: float) -> None:
          |    for _ in range(points):
          |        forward(length)
          |        right(360 * step / points)
          |
          |
          |def main() -> None:
          |    star($n, $k, 200)
          |
          |
          |main()
          |""".stripMargin))
}

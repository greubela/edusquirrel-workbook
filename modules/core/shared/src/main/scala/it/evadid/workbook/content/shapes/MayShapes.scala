package it.evadid.workbook.content.shapes

import it.evadid.workbook.content.shapes.ShapeExercise.*
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice

/** The shapes of the days of May, in their order. */
private[content] object MayShapes {
  val patterns: Seq[Choice] = Seq(
    measured("soap-bubbles", "soapBubbles", 77)(n =>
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
    measured("arc-blossom-12-leaves", "arcBlossom", 12)(n =>
      s"""|import turtle
          |
          |
          |def arc(radius: float, angle: float) -> None:
          |    steps: int = int(angle / 5)
          |    step_length: float = 2 * 3.14159 * radius * 5 / 360
          |    for _ in range(steps):
          |        turtle.forward(step_length)
          |        turtle.left(5)
          |
          |
          |def petal(radius: float) -> None:
          |    for _ in range(2):
          |        arc(radius, 90)
          |        turtle.left(90)
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        petal(120)
          |        turtle.left(30)
          |
          |
          |main()
          |""".stripMargin),
    measured("levy-curve-depth-8", "levyCurve", 8)(n =>
      s"""|import turtle
          |
          |
          |def levy(length: float, depth: int) -> None:
          |    if depth == 0:
          |        turtle.forward(length)
          |    else:
          |        turtle.left(45)
          |        levy(length / 1.41421, depth - 1)
          |        turtle.right(90)
          |        levy(length / 1.41421, depth - 1)
          |        turtle.left(45)
          |
          |
          |def main() -> None:
          |    levy(200, $n)
          |
          |
          |main()
          |""".stripMargin),
    measured("truchet-tiles-seed-1", "truchetTiles", 1)(n =>
      s"""|import turtle
          |
          |
          |def quarter(x: float, y: float, radius: float, heading: float) -> None:
          |    turtle.penup()
          |    turtle.goto(x, y)
          |    turtle.setheading(heading)
          |    turtle.pendown()
          |    turtle.circle(radius, 90)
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
          |        y: float = 60 * sine(x * $n) * sine(x)
          |        turtle.goto(x, y)
          |        turtle.pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("terdragon-depth-5", "terdragon", 5)(n =>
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
    measured("polygon-rosette-squares", "polygonRosette", 4)(n =>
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
          |    for _ in range(18):
          |        polygon($n, 80)
          |        turtle.left(20)
          |
          |
          |main()
          |""".stripMargin),
    measured("whirl-145-degrees", "whirl", 145)(n =>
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
    recreate("triangle-kaleidoscope", "triangleKaleidoscope",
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
         |def nested(x: float, y: float, side: float, up: int) -> None:
         |    heading: float = 0
         |    if up == 0:
         |        heading = 180
         |    for k in range(4):
         |        shrink: float = 1 - k * 0.25
         |        offset: float = (1 - shrink) / 2
         |        triangle(x, y, side * shrink, heading)
         |        turtle.penup()
         |        turtle.goto(x, y)
         |        turtle.setheading(heading + 30)
         |        turtle.forward(side * offset * 1.1547)
         |        x = turtle.xcor()
         |        y = turtle.ycor()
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
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        turtle.circle(80, 180)
          |        turtle.left(180 - 30)
          |
          |
          |main()
          |""".stripMargin),
    measured("times-table-factor-34", "timesTable", 34)(n =>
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
    measured("sierpinski-triangle-depth-6", "sierpinskiTriangle", 6)(n =>
      s"""|import turtle
          |
          |
          |def sierpinski(length: float, depth: int) -> None:
          |    if depth == 0:
          |        for _ in range(3):
          |            turtle.forward(length)
          |            turtle.left(120)
          |    else:
          |        sierpinski(length / 2, depth - 1)
          |        turtle.forward(length / 2)
          |        sierpinski(length / 2, depth - 1)
          |        turtle.backward(length / 2)
          |        turtle.left(60)
          |        turtle.forward(length / 2)
          |        turtle.right(60)
          |        sierpinski(length / 2, depth - 1)
          |        turtle.left(60)
          |        turtle.backward(length / 2)
          |        turtle.right(60)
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
    measured("star-polygon", "starPolygon", 7, 3)((n, k) =>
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
          |    star($n, $k, 200)
          |
          |
          |main()
          |""".stripMargin),
    recreate("heart-curve", "heartCurve",
      """|import math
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
         |    turtle.penup()
         |    for t in range(0, 361, 2):
         |        s: float = sine(t)
         |        x: float = 16 * s * s * s
         |        y: float = 13 * cosine(t) - 5 * cosine(2 * t) - 2 * cosine(3 * t) - cosine(4 * t)
         |        turtle.goto(8 * x, 8 * y)
         |        turtle.pendown()
         |
         |
         |main()
         |""".stripMargin),
    recreate("zigzag-stripes", "zigzagStripes",
      """|import turtle
         |
         |
         |def zigzag(x: float, y: float, teeth: int, size: float) -> None:
         |    turtle.penup()
         |    turtle.goto(x, y)
         |    turtle.setheading(45)
         |    turtle.pendown()
         |    for _ in range(teeth):
         |        turtle.forward(size)
         |        turtle.right(90)
         |        turtle.forward(size)
         |        turtle.left(90)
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
          |        turtle.left(10)
          |
          |
          |main()
          |""".stripMargin),
    measured("zigzag-spiral-121-degrees", "zigzagSpiral", 121)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    length: float = 10
          |    for i in range(80):
          |        turtle.left(30)
          |        turtle.forward(length / 2)
          |        turtle.right(60)
          |        turtle.forward(length / 2)
          |        turtle.left(30)
          |        turtle.left($n)
          |        length = length + 2
          |
          |
          |main()
          |""".stripMargin),
    measured("moire-circles-offset-16", "moireCircles", 16)(n =>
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
          |        ring($n, 0, i * 8)
          |
          |
          |main()
          |""".stripMargin),
    measured("square-spiral-144-degrees", "squareSpiral", 144)(n =>
      s"""|import turtle
          |
          |
          |def main() -> None:
          |    length: float = 5
          |    for _ in range(60):
          |        turtle.forward(length)
          |        turtle.left($n)
          |        length = length + 5
          |
          |
          |main()
          |""".stripMargin),
    recreate("clock-face", "clockFace",
      """|import turtle
         |
         |
         |def main() -> None:
         |    for minute in range(60):
         |        turtle.penup()
         |        turtle.home()
         |        turtle.setheading(90 - minute * 6)
         |        turtle.forward(150)
         |        turtle.pendown()
         |        if minute % 5 == 0:
         |            turtle.forward(25)
         |        else:
         |            turtle.forward(10)
         |    turtle.penup()
         |    turtle.goto(0, -180)
         |    turtle.setheading(0)
         |    turtle.pendown()
         |    turtle.circle(180)
         |    turtle.penup()
         |    turtle.home()
         |    turtle.pendown()
         |    turtle.setheading(90)
         |    turtle.forward(120)
         |    turtle.penup()
         |    turtle.home()
         |    turtle.pendown()
         |    turtle.setheading(-30)
         |    turtle.forward(80)
         |
         |
         |main()
         |""".stripMargin),
    recreate("cross-stitch-smiley", "crossStitchSmiley",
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
    measured("spirograph-10", "spirograph", 10)(n =>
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
          |    big: float = 120
          |    small: float = big * 3 / $n
          |    pen: float = 60
          |    turtle.penup()
          |    for step in range(0, 3 * 360 + 1, 3):
          |        rolled: float = (big - small) / small * step
          |        x: float = (big - small) * sine(step + 90) + pen * sine(rolled + 90)
          |        y: float = (big - small) * sine(step) - pen * sine(rolled)
          |        turtle.goto(x, y)
          |        turtle.pendown()
          |
          |
          |main()
          |""".stripMargin),
    measured("pythagoras-tree-depth-5", "pythagorasTree", 5)(n =>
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
    measured("maze-seed-4711", "maze", 4711)(n =>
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
    measured("epicycloid", "epicycloid", 3)(n =>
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
    measured("pinwheel-12-wings", "pinwheel", 12)(n =>
      s"""|import turtle
          |
          |
          |def blade(length: float) -> None:
          |    turtle.forward(length)
          |    turtle.left(90)
          |    turtle.forward(length / 2)
          |    turtle.left(153.435)
          |    turtle.forward(length * 1.11803)
          |    turtle.left(116.565)
          |
          |
          |def main() -> None:
          |    for _ in range($n):
          |        blade(150)
          |        turtle.left(30)
          |
          |
          |main()
          |""".stripMargin),
    measured("fractal-tree-15-degrees", "fractalTree", 15)(n =>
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
    measured("maurer-rose-4-73", "maurerRose", 4, 73)((n, k) =>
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
          |    n: int = $n
          |    d: int = $k
          |    turtle.penup()
          |    for k in range(361):
          |        angle: float = k * d
          |        r: float = 150 * sine(n * angle)
          |        turtle.goto(r * sine(angle + 90), r * sine(angle))
          |        turtle.pendown()
          |
          |
          |main()
          |""".stripMargin),
    recreate("fan", "fan",
      """|import turtle
         |
         |
         |def main() -> None:
         |    for i in range(1, 16):
         |        turtle.penup()
         |        turtle.home()
         |        turtle.setheading(0)
         |        turtle.forward(i * 10)
         |        turtle.setheading(90)
         |        turtle.pendown()
         |        turtle.circle(i * 10, 180)
         |    turtle.penup()
         |    turtle.home()
         |    turtle.pendown()
         |    for i in range(13):
         |        turtle.penup()
         |        turtle.home()
         |        turtle.setheading(i * 15)
         |        turtle.pendown()
         |        turtle.forward(150)
         |
         |
         |main()
         |""".stripMargin),
    measured("star-polygon-7-2", "starPolygon", 7, 2)((n, k) =>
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
          |    star($n, $k, 200)
          |
          |
          |main()
          |""".stripMargin))
}

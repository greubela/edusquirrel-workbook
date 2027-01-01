package it.evadid.vm.conversion

import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.intrinsics.TurtleIntrinsics

import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.execution.turtle.TurtlePathBuilder
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.state.*
import munit.FunSuite
import java.awt.Color

/** The Java `Turtle` class that printed programs need on a plain JVM draws what the shared turtle
  * simulation, which grades and previews answers, draws for the same program.
  */
class JavaTurtleLibrarySpec extends FunSuite {
  private def javaSegments(python: String): Vector[Vector[Double]] = compiled.run(python)(JavaTestRuntime.turtleSegments)

  /** Pen-down movements of the shared simulation, one segment per command, with Python's initial heading 0. */
  private def simulatedSegments(python: String): Vector[Vector[Double]] = {
    segmentsOf(ProgramFixtures.drawing(ProgramFixtures.python(python)))
  }

  /** The simulation's arcs as their individual chords: an arc command is replayed step by step. */
  private def simulatedArcSegments(python: String): Vector[Vector[Double]] = {
    import it.evadid.vm.execution.turtle.TurtleCommand.*
    val commands = ProgramFixtures.drawing(ProgramFixtures.python(python)).flatMap {
      case arc@(_: ArcLeft[Double] | _: ArcRight[Double] | _: Circle[Double]) =>
        val (radius, extent, left, steps) = arc match {
          case ArcLeft(radius, extent) => (radius, extent, true, None)
          case ArcRight(radius, extent) => (radius, extent, false, None)
          case Circle(radius, extent, steps) => (radius, extent.getOrElse(360.0), true, steps.map(_.toInt))
        }
        val (count, length, turn) = TurtlePathBuilder.arcSteps(radius, extent, left, steps)
        (Left(turn / 2) +: List.fill(count)(List(Forward(length), Left(turn))).flatten) :+ Left(-turn / 2)
      case other => List(other)
    }
    segmentsOf(commands)
  }

  private def segmentsOf(commands: List[TurtleCommand[Double]]): Vector[Vector[Double]] =
    commands.foldLeft((TurtlePathBuilder[Double](), Vector.empty[Vector[Double]])) { case ((builder, segments), command) =>
      val next = builder.handleCommand(command)
      val moved = (next.getX(), next.getY()) != (builder.getX(), builder.getY())
      val kept = if command.isInstanceOf[TurtleCommand.Clear.type] then Vector.empty else segments
      (next, if moved && builder.turtleState.penDown then kept :+ Vector(builder.getX(), builder.getY(), next.getX(), next.getY()) else kept)
    }._2

  private def rounded(segments: Vector[Vector[Double]]) = segments.map(_.map(value => math.round(value * 1e6) / 1e6 + 0.0))

  private val programs = List(
    "forward and turns" -> "from turtle import *\nforward(30)\nleft(90)\nforward(20)\nright(45)\nforward(10)\n",
    "backward" -> "from turtle import *\nforward(10)\nbackward(25)\nleft(180)\nback(5)\n",
    "absolute moves" -> "from turtle import *\ngoto(10, 20)\nsetx(-5)\nsety(7)\nsetheading(90)\nforward(3)\n",
    "home" -> "from turtle import *\ngoto(40, 40)\nleft(30)\nhome()\nforward(10)\n",
    "pen up and down" -> "from turtle import *\nforward(10)\npenup()\nforward(10)\npendown()\nforward(10)\npen_up()\nleft(90)\nforward(5)\npen_down()\nforward(5)\n",
    "loops and functions" -> "from turtle import *\ndef side(length):\n    forward(length)\n    left(120)\n\nfor i in range(3):\n    side(10 + i)\n",
    "functions returning values" -> "from turtle import *\ndef double(x: float) -> float:\n    return x * 2\n\ndef big(n: float) -> bool:\n    return n > 10\n\nfor i in range(3):\n    if big(double(i * 4)):\n        forward(double(i))\n    else:\n        left(90)\n",
    "clear keeps the position" -> "from turtle import *\nforward(15)\nclear()\nforward(5)\n",
    "writing keeps the position" -> "from turtle import *\nforward(10)\nfor i in range(2):\n    write(i)\nwrite(\"Ende\")\nforward(5)\n")
  private val arcs = List("from turtle import *\ncircle(20)\nforward(5)\n", "from turtle import *\ncircle(30, 90)\nforward(10)\n", "from turtle import *\ncircle(-15, 180)\nforward(10)\n",
    "from turtle import *\ncircle(20, 360, 4)\nforward(5)\n", "from turtle import *\ncircle(-10)\nforward(5)\n")

  private val strokeProgram =
    """class Main {
      |  public static void main(String[] args) {
      |    Turtle.color("#123456");
      |    Turtle.penSize(4);
      |    Turtle.forward(10);
      |    Turtle.dot(6);
      |    Turtle.hideTurtle();
      |    Turtle.speed(7);
      |  }
      |}
      |""".stripMargin + KnownDependencies.turtle.delivered(Java).head.text

  /** Every program's Java, by its Python source, compiled in one run. */
  private lazy val compiled = JavaTestRuntime.Batch(
    (programs.map(_._2) ++ arcs ++ List("from turtle import *\ncircle(30, 90)\n", "from turtle import *\ncircle(20)\n")).map(python => python -> (() =>
      ProgrammingStateConverter.convertToLanguage(ProgramFixtures.python(python), Java).toOption
        .getOrElse(fail(s"No Java for:\n$python")).asInstanceOf[ProgrammingStateTextBased].toString)) :+
      ("stroke" -> (() => strokeProgram)))

  programs.foreach { (label, python) =>
    test(s"$label: the Java turtle draws the segments of the shared simulation") {
      assertEquals(rounded(javaSegments(python)), rounded(simulatedSegments(python)), python)
    }
  }

  test("circles and arcs follow Python's turtle.circle in both: the same chords, ending exactly on the circle") {
    arcs.foreach { python =>
      assertEquals(rounded(javaSegments(python)), rounded(simulatedArcSegments(python)), python)
    }
    val quarter = javaSegments("from turtle import *\ncircle(30, 90)\n")
    assertEquals(quarter.size, 1 + ((11 + 30 / 6.0) * 0.25).toInt, "CPython's step count")
    assertEqualsDouble(quarter.last(2), 30.0, 1e-9)
    assertEqualsDouble(quarter.last(3), 30.0, 1e-9)
    val circle = javaSegments("from turtle import *\ncircle(20)\n")
    assertEqualsDouble(circle.last(2), 0.0, 1e-9)
    assertEqualsDouble(circle.last(3), 0.0, 1e-9)
  }

  test("the library declares exactly the Java names the printer calls") {
    val source = KnownDependencies.turtle.delivered(Java).head.text
    TurtleOperations.turtleClass.methods.foreach { method =>
      val name = TurtleOperations.operationOf(method.signature).java
      assert(source.contains(s"public static void $name(") || source.contains(s"public static double $name("), name)
    }
    assert(!source.contains("public static void left(") && !source.contains("public static void goto("),
      "Java uses turnLeft and setPosition; goto is reserved")
  }

  test("Java turtle preserves stroke settings, dots, visibility and reset defaults") {
    compiled.run("stroke") { loader =>
      val turtle = loader.loadClass("Turtle")

      def field(name: String): Any = {
        val value = turtle.getDeclaredField(name)
        value.setAccessible(true)
        value.get(null)
      }

      assertEquals(field("penColor"), new Color(0x123456))
      assertEquals(field("penWidth"), 4.0f)
      assertEquals(field("turtleVisible"), false)
      assertEquals(field("animationSpeed"), 7)
      assertEquals(field("marks").asInstanceOf[java.util.List[?]].size, 2)
      assertEquals(JavaTestRuntime.turtleSegments(loader), Vector(Vector(0.0, 0.0, 10.0, 0.0)))
      val reset = turtle.getDeclaredMethod("reset")
      reset.setAccessible(true)
      reset.invoke(null)
      assertEquals(field("penColor"), Color.BLACK)
      assertEquals(field("penWidth"), 1.0f)
      assertEquals(field("turtleVisible"), true)
      assertEquals(field("animationSpeed"), 3)
      assertEquals(field("marks").asInstanceOf[java.util.List[?]].size, 0)
    }
  }
}

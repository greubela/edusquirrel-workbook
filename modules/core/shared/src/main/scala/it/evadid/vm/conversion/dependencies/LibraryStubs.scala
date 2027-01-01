package it.evadid.vm.conversion.dependencies

/** The APIs the languages provide themselves, as stubs ([[LibraryStub]], [[KnownDependencies.api]]): Java's `System`,
  * `PrintStream` and `Math` from `java.lang`, Python's `turtle`, `math` and `random` modules and its built-in `print`.
  * They follow the real signatures, members a program does not call included, so class diagrams show the API a student
  * finds in the language's documentation. Every call a shared operation is written as exists here
  * ([[it.evadid.vm.conversion.intrinsics.SharedOperations]], `LibraryStubSpec`).
  */
private[vm] object LibraryStubs {
  val javaSystem: String =
    """public final class System {
      |    public static final PrintStream out;
      |    public static final PrintStream err;
      |}
      |
      |public class PrintStream {
      |    public void print(Object x) { }
      |    public void println() { }
      |    public void println(Object x) { }
      |}""".stripMargin

  val javaMath: String =
    """public final class Math {
      |    public static final double PI;
      |    public static double abs(double a) { }
      |    public static double max(double a, double b) { }
      |    public static double min(double a, double b) { }
      |    public static double pow(double a, double b) { }
      |    public static double sqrt(double a) { }
      |    public static double floor(double a) { }
      |    public static int floorDiv(int x, int y) { }
      |    public static int floorMod(int x, int y) { }
      |    public static double ceil(double a) { }
      |    public static long round(double a) { }
      |    public static double random() { }
      |}""".stripMargin

  val pythonBuiltins: String =
    """def print(*values, sep=" ", end="\n", file=None):
      |    pass""".stripMargin

  val pythonTurtle: String =
    """def forward(distance):
      |    pass
      |def backward(distance):
      |    pass
      |def left(angle):
      |    pass
      |def right(angle):
      |    pass
      |def penup():
      |    pass
      |def pendown():
      |    pass
      |def circle(radius, extent=None, steps=None):
      |    pass
      |def goto(x, y=None):
      |    pass
      |def setheading(to_angle):
      |    pass
      |def speed(speed=None):
      |    pass
      |def color(*args):
      |    pass
      |def pensize(width=None):
      |    pass
      |def home():
      |    pass
      |def setx(x):
      |    pass
      |def sety(y):
      |    pass
      |def xcor():
      |    pass
      |def ycor():
      |    pass
      |def dot(size=None, *color):
      |    pass
      |def showturtle():
      |    pass
      |def hideturtle():
      |    pass
      |def reset():
      |    pass
      |def clear():
      |    pass
      |def write(arg, move=False, align="left", font=None):
      |    pass
      |def position():
      |    pass
      |def heading():
      |    pass""".stripMargin

  val pythonMath: String =
    """pi: float
      |def sqrt(x):
      |    pass
      |def pow(x, y):
      |    pass
      |def fmod(x, y):
      |    pass
      |def floor(x):
      |    pass
      |def ceil(x):
      |    pass""".stripMargin

  val pythonRandom: String =
    """def random():
      |    pass
      |def randint(a, b):
      |    pass
      |def choice(seq):
      |    pass""".stripMargin

  /** The helper a program that reads URLs defines (its definition adds it to the program). */
  val pythonFetchText: String =
    """def fetch_text(url: str) -> str:
      |    pass""".stripMargin
}

/** A library's API in one language as source without behavior (a stub): Java classes, or a Python module of the name
  * `module`. A class the library adds to a program itself is `exported`: its stub is the code a program's export adds. The functions of a module that is
  * `calledAlone` are there without an import, called by their names alone (`print`).
  */
final case class LibraryStub(text: String, module: Option[String] = None, exported: Boolean = false, calledAlone: Boolean = false)

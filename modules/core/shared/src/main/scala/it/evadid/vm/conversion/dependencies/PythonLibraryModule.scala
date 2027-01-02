package it.evadid.vm.conversion.dependencies

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.code.defining.LibraryFile
import it.evadid.vm.conversion.intrinsics.SharedOperations

/** What a library's Python file offers a program that imports it: a module of functions and values, which programs
  * write with its name (`math.sqrt`), or one of classes, which they write by their own names (`Robot`).
  *
  * @param names   the functions and values, with the further names Python reads for the module's operations (`turtle.fd`)
  * @param classes the classes, in the file's order
  * @param others  what Python's own module has besides ([[PythonLibraryModule.others]])
  */
private[conversion] final case class PythonLibraryModule(file: LibraryFile, names: Set[String], classes: Vector[String], others: Set[String]) {
  /** The statement a program imports it by in the form Eva writes. */
  def importLine: String = if classes.isEmpty then s"import ${file.name}" else s"from ${file.name} import ${classes.mkString(", ")}"

  /** How a program writes the module's `name`. */
  def written(name: String): Seq[String] = if classes.contains(name) then Seq(name) else Seq(file.name, name)

  /** What a program can use of the module in the workbook. */
  def offered: Set[String] = names ++ classes

  /** What `from module import *` gives a program in Python. */
  def all: Set[String] = offered ++ others
}

private[conversion] object PythonLibraryModule {
  /** The modules of the known libraries a program has to import, in registry order. */
  lazy val all: Vector[PythonLibraryModule] = {
    val read = SharedOperations.paths(Python).collect { case Seq(module, name) => module -> name }.groupMap(_._1)(_._2)
    KnownDependencies.all.toVector.flatMap(_.filesIn(Python)).filterNot(_.origin == LibraryFile.Origin.Always).map { file =>
      val declared = LibraryDeclarations(file.text)
      PythonLibraryModule(file, declared.names ++ read.getOrElse(file.name, Set.empty), declared.classes, others.getOrElse(file.name, Set.empty))
    }
  }

  /** The names of Python's own modules beyond the libraries' files (Python 3.13's `__all__`), which
    * `from math import *` gives a program too: a program that uses one runs outside the workbook.
    */
  private lazy val others: Map[String, Set[String]] = Map(
    "math" ->
      """acos acosh asin asinh atan atan2 atanh cbrt ceil comb copysign cos cosh degrees dist e erf erfc exp exp2 expm1
        |fabs factorial floor fma fmod frexp fsum gamma gcd hypot inf isclose isfinite isinf isnan isqrt lcm ldexp
        |lgamma log log10 log1p log2 modf nan nextafter perm pi pow prod radians remainder sin sinh sqrt sumprod tan
        |tanh tau trunc ulp""",
    "random" ->
      """betavariate binomialvariate choice choices expovariate gammavariate gauss getrandbits getstate lognormvariate
        |normalvariate paretovariate randbytes randint random Random randrange sample seed setstate shuffle
        |SystemRandom triangular uniform vonmisesvariate weibullvariate""",
    "turtle" ->
      """addshape back backward begin_fill begin_poly bgcolor bgpic bk bye circle clear clearscreen clearstamp
        |clearstamps clone color colormode degrees delay distance done dot down end_fill end_poly exitonclick fd
        |fillcolor filling forward get_poly get_shapepoly getcanvas getpen getscreen getshapes getturtle goto heading
        |hideturtle home ht isdown isvisible left listen lt mainloop mode numinput onclick ondrag onkey onkeypress
        |onkeyrelease onrelease onscreenclick ontimer pd Pen pen pencolor pendown pensize penup pos position pu radians
        |RawPen RawTurtle register_shape reset resetscreen resizemode right rt Screen screensize ScrolledCanvas seth
        |setheading setpos setposition setundobuffer setup setworldcoordinates setx sety shape Shape shapesize
        |shapetransform shearfactor showturtle speed st stamp teleport Terminator textinput tilt tiltangle title
        |towards tracer Turtle turtles TurtleScreen turtlesize undo undobufferentries up update Vec2D width
        |window_height window_width write write_docstringdict xcor ycor""").map((module, names) => module -> names.stripMargin.split("\\s+").toSet)

  private lazy val byName: Map[String, PythonLibraryModule] = all.map(module => module.file.name -> module).toMap

  def of(module: String): Option[PythonLibraryModule] = byName.get(module)

  /** The modules a program can have `name` from: the one of that name, or those offering it. */
  def offering(name: String): Vector[PythonLibraryModule] = of(name).fold(all.filter(_.offered(name)))(Vector(_))
}

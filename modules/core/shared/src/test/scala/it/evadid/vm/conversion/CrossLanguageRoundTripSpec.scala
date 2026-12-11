package it.evadid.vm.conversion

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite

/** Language A → BeExpression → language B → BeExpression → language A, after normalising A once.
  *
  * Normalisation (A → BeExpression → A) removes formatting differences, so comparisons check that
  * functionality survives rather than whitespace. Between typed languages (Python, Java) the text
  * must come back unchanged. Snap has no variable types and stores every project variable with a
  * value, so a route through Snap may change hints and initial values once; a second pass must then
  * change nothing. Every intermediate state must draw the same turtle commands, which guards
  * against content hidden in unsupported placeholders.
  */
class CrossLanguageRoundTripSpec extends FunSuite {
  private def converted(state: ProgrammingState, language: ProgrammingLanguage): ProgrammingState = {
    val result = ProgrammingStateConverter.convertToLanguage(state, language)
    assert(!result.losesFunctionality, s"$language lost functionality: ${result.messages}\n$state")
    result.toOption.getOrElse(fail(s"no $language state for\n$state\n${result.messages}"))
  }
  private def rendered(state: ProgrammingState, language: ProgrammingLanguage): String = language match {
    case Python => state.toPythonState.toString
    case Java => state.toJavaState.toString
    case SnapLanguage => state.toSnapXml
    case other => fail(s"unexpected language $other")
  }
  private def commands(state: ProgrammingState) =
    state.toBeExpression.turtleCommandExecutionInfo.completedCommands.map(command => command.getClass.getSimpleName.stripSuffix("$") -> command.args)
  private def through(state: ProgrammingState, target: ProgrammingLanguage, origin: ProgrammingLanguage): ProgrammingState =
    converted(converted(state.toBeExpression, target).toBeExpression, origin)

  /** Collects every failing route, so one run shows the complete picture. */
  private def assertRoundTrips(source: ProgrammingState, languages: Seq[ProgrammingLanguage],
      expectedCommands: Option[Seq[(String, Seq[Double])]]): Unit = {
    val problems = Vector.newBuilder[String]
    def check(ok: => Boolean, message: => String): Unit =
      try { if !ok then problems += message } catch { case e: Throwable => problems += s"$message\n  EXCEPTION ${e.getMessage}" }
    def diff(a: String, b: String) = {
      val (x, y) = (a.linesIterator.toVector, b.linesIterator.toVector)
      x.zipAll(y, "<none>", "<none>").zipWithIndex.filter { case ((l, r), _) => l != r }.take(6)
        .map { case ((l, r), i) => s"    line $i: expected [$l]\n            obtained [$r]" }.mkString("\n")
    }
    def drawsExpected(state: ProgrammingState) = expectedCommands.forall(commands(state) == _.toList)
    val origin = source.associatedLanguage
    check(drawsExpected(source), s"SOURCE commands ${commands(source)}")
    val normalized = converted(source.toBeExpression, origin)
    val expected = rendered(normalized, origin)
    val again = rendered(converted(normalized.toBeExpression, origin), origin)
    check(again == expected, s"$origin normalisation is unstable\n${diff(expected, again)}")
    // The route through the origin itself is the normalisation stability checked above.
    languages.filterNot(_ == origin).foreach { target =>
      val route = s"$origin -> $target -> $origin"
      try {
        val viaTarget = converted(normalized.toBeExpression, target)
        check(drawsExpected(viaTarget), s"$route draws ${commands(viaTarget)} in $target")
        val back = converted(viaTarget.toBeExpression, origin)
        check(drawsExpected(back), s"$route draws ${commands(back)} after returning")
        val backText = rendered(back, origin)
        if Set(origin, target).subsetOf(Set(Python, Java)) then {
          // What the target's writing patterns change (Python's overloads, visibilities) stays changed, with a warning.
          val changed = writing.LanguageWriter.forLanguage(target).get.prepared(it.evadid.core.datastructures.language.AppLanguage.English)(normalized.toBeExpression).orThrow
          val expectedBack = rendered(converted(changed, origin), origin)
          check(backText == expectedBack, s"$route changed the text\n${diff(expectedBack, backText)}")
        }
        else {
          val second = rendered(through(back, target, origin), origin)
          check(second == backText, s"$route is not stable after one pass\n${diff(backText, second)}")
        }
      } catch { case e: Throwable => problems += s"$route EXCEPTION ${e.getMessage}" }
    }
    val found = problems.result()
    if found.nonEmpty then fail(s"${found.size} round-trip problems starting from $origin:\n${found.mkString("\n")}")
  }
  /** Starts the round trips from `source` and from its two conversions to the other languages. */
  private def assertRoundTripsFromEachLanguage(source: ProgrammingState, expectedCommands: Option[Seq[(String, Seq[Double])]]): Unit = {
    val others = if source.associatedLanguage == Java then Seq(source.toPythonState, source.toSnapStructured)
      else Seq(source.toJavaState, source.toSnapStructured)
    (source +: others).foreach(assertRoundTrips(_, all, expectedCommands))
  }
  private def forward(distance: Double) = "Forward" -> Seq(distance)
  private def name(text: String) = it.evadid.vm.naming.BeEntityName.fromCodeString(text)
  private val int = it.evadid.vm.types.BeDataType.Int
  private val float = it.evadid.vm.types.BeDataType.Numeric
  private val bool = it.evadid.vm.types.BeDataType.Boolean
  private val ofMain = VariablePosition.LocalOf(name("main"))
  private def snapMeta(state: ProgrammingState) = converted(state.toBeExpression, SnapLanguage).asInstanceOf[ProgrammingStateSnapStructured].metaInformation
  /** Snap XML without its meta information, as a project made in Snap's own editor. */
  private def withoutMeta(xml: String) = xml.replaceAll("<metaInformation>.*?</metaInformation>", "")
  private def right(angle: Double) = "Right" -> Seq(angle)
  private def left(angle: Double) = "Left" -> Seq(angle)
  private val all = Seq(SnapLanguage, Python, Java)

  test("locals of main stay locals in every language; variables a function shares stay module variables") {
    val python = ProgrammingState.fromRaw(
      """from turtle import *
        |
        |speed: float = 2
        |
        |def square(size: float):
        |    step: float = size * speed
        |    for i in range(4):
        |        forward(step)
        |        right(90)
        |
        |def main():
        |    total: int = 3
        |    width: float = total * 2
        |    square(width)
        |
        |main()
        |""".stripMargin, Python, KnownDependencies.libraries)
    for language <- all do {
      val back = through(python, language, Python).toPythonState.toString
      // Snap saves every variable with a value, so `width` may gain an initial 0 there.
      val main = if language == SnapLanguage then "\n    total: int = 3\n" else "def main():\n    total: int = 3\n    width: float = float(total * 2)\n"
      assert(back.contains(main) && !back.contains("\ntotal") && !back.contains("\nwidth"), s"via $language:\n$back")
      assert(back.contains("speed: float = 2.0\n") && !back.contains("global") && !back.contains("Any"), s"via $language:\n$back")
    }
    val java = converted(python.toBeExpression, Java).toJavaState.toString
    assert(java.contains("static double speed = 2.0;") && java.contains("        int total = 3;") && !java.contains("static int total"), java)
    assertRoundTripsFromEachLanguage(python, Some(Seq.fill(4)(Seq(forward(12), right(90))).flatten))
  }

  test("a local of main and a local of a helper with the same name stay two separate locals") {
    val python = ProgrammingState.fromRaw(
      """from turtle import *
        |
        |def square(size: float):
        |    step: float = size * 2
        |    forward(step)
        |
        |def main():
        |    step: int = 3
        |    square(step)
        |    forward(step)
        |
        |main()
        |""".stripMargin, Python, KnownDependencies.libraries)
    val java = ProgrammingState.fromRaw(
      """class Main {
        |    static void square(double size) {
        |        double step = size * 2;
        |        Turtle.forward(step);
        |    }
        |    public static void main(String[] args) {
        |        int step = 3;
        |        square(step);
        |        Turtle.forward(step);
        |    }
        |}
        |""".stripMargin, Java, KnownDependencies.libraries)
    // Raw Java's Main holds global code: its main is the entry function, as Python's.
    for (source, main) <- Seq(python -> "def main():\n    step: ", java -> "def main():\n    step: "); language <- all do {
      val back = through(source, language, Python).toPythonState.toString
      assert(back.contains(main) && !back.contains("global") && !back.contains("\nstep"), s"via $language:\n$back")
    }
    // Sharing one variable would make square overwrite main's step and draw 6 twice.
    assertRoundTripsFromEachLanguage(python, Some(Seq(forward(6), forward(3))))
    assertRoundTripsFromEachLanguage(java, Some(Seq(forward(6), forward(3))))
  }

  test("every variable keeps its type through Snap in the header of its scope, and int + int stays numeric") {
    val python = ProgrammingState.fromRaw(
      """from turtle import *
        |
        |shared: int = 1
        |
        |def twice(n: int) -> int:
        |    doubled: int = n * 2
        |    flag: bool = n > 3
        |    items: list[int] = [n, n]
        |    later: int = 0
        |    if flag:
        |        inner: int = n + shared
        |        later = inner
        |    return doubled + later + len(items)
        |
        |def draw(size: float, count: int):
        |    k: int = count * 2
        |    for j in range(count):
        |        forward(size * k + j)
        |
        |def main():
        |    total: int = twice(3)
        |    ok: bool = total > 2
        |    if ok:
        |        nested: int = total + 1
        |        draw(nested, 1)
        |    for i in range(2):
        |        looped: int = i * 2
        |        draw(looped, total)
        |
        |main()
        |""".stripMargin, Python, KnownDependencies.libraries)
    val xml = converted(python.toBeExpression, SnapLanguage).toSnapXml
    // The meta information places and types every project variable and types every block's slots and own variables.
    val meta = snapMeta(python)
    assertEquals(meta.variables("shared"), VariableConfig(name("shared"), int, VariablePosition.Program))
    Seq("total" -> int, "ok" -> bool, "nested" -> int, "i" -> int, "looped" -> int).foreach((variable, dataType) =>
      assertEquals(meta.variables(variable), VariableConfig(name(variable), dataType, ofMain)))
    assertEquals(meta.functions("twice"), FunctionConfig(Map("n" -> int), Some(int), Map("doubled" -> int, "flag" -> bool,
      "items" -> it.evadid.vm.types.BeDataType.ListType(int), "later" -> int, "inner" -> int)))
    assertEquals(meta.functions("draw"), FunctionConfig(Map("size" -> float, "count" -> int), None, Map("k" -> int, "j" -> int)))
    assert(xml.contains("<metaInformation>") && !xml.contains("<header>def "), xml)
    assert(!xml.contains("reportJoinWords"), xml)
    val back = through(python, SnapLanguage, Python).toPythonState.toString
    Seq("    doubled: int = n * 2", "    later: int = 0", "    inner: int = 0", "    k: int = count * 2",
      "    total: int = twice(3)", "    ok: bool = total > 2", "    nested: int = 0", "        looped: int = i * 2",
      "return (doubled + later) + len(items)")
      .foreach(line => assert(back.contains(line), s"$line through Snap:\n$back"))
    // A variable set by its first use (an assignment or a loop, also in a loop's body) gets no starting value of its
    // own; one first set inside a branch (nested) starts with its type's default, as Snap gives every variable a value.
    assert(!back.contains("j: int = 0") && !back.contains("i: int = 0") && !back.contains("looped: int = 0") &&
      !back.contains("ok: bool = False"), back)
    assert(!back.contains("Any") && !back.contains("float =") && !back.contains("str("), back)
    // Each pass through Snap reads its guarded loop back as the loop, so the text is stable after one pass.
    assertEquals(through(through(python, SnapLanguage, Python), SnapLanguage, Python).toPythonState.toString, back)
    assertRoundTripsFromEachLanguage(python, Some(commands(python)))
  }

  test("a variable first assigned after other statements is assigned once, also after a route through Snap") {
    val java = ProgrammingStateTextBased.fromRaw(
      """class Main {
        |    static void f(int n) {
        |        Turtle.forward(n);
        |        int y = 2;
        |        Turtle.forward(y);
        |    }
        |
        |    public static void main(String[] unusableArgs) {
        |        Turtle.forward(10);
        |        int x = 3;
        |        Turtle.forward(x);
        |        f(1);
        |    }
        |}
        |""".stripMargin, Java, KnownDependencies.libraries)
    val normalized = converted(java.toBeExpression, Java)
    val expected = normalized.toJavaState.toString
    for language <- all do {
      val back = through(normalized, language, Java).toJavaState.toString
      // Snap saves each variable with its first value; reading it back must not assign it a second time.
      assertEquals(back, expected, s"via $language")
      assertEquals(back.linesIterator.count(_.trim.endsWith("x = 3;")), 1, s"via $language:\n$back")
      assertEquals(back.linesIterator.count(_.trim.endsWith("y = 2;")), 1, s"via $language:\n$back")
    }
    assertRoundTripsFromEachLanguage(java, Some(Seq(forward(10), forward(3), forward(1), forward(2))))
  }

  test("global code may overload main with a helper; Python may not define it twice") {
    val overloaded = ProgrammingState.fromRaw(
      """class Main {
        |    static void main() {
        |        Turtle.forward(1);
        |    }
        |
        |    public static void main(String[] args) {
        |        main();
        |    }
        |}
        |""".stripMargin, Java, KnownDependencies.libraries)
    // In global code, main() is a helper function main and main(String[] args) the start, run as startup code.
    val module = overloaded.asInstanceOf[ProgrammingStateTextBased]
    val asModule = module
    assertEquals(commands(asModule), Seq(forward(1)))
    val python = converted(asModule.toBeExpression, Python).toPythonState.toString
    assert(python.contains("def main():\n    turtle.forward(1)") && python.trim.endsWith("main()"), python)
    val twice = ProgrammingState.fromRaw("def main():\n    forward(1)\n\ndef main():\n    forward(2)\n\nmain()\n", Python, KnownDependencies.libraries)
    assert(ProgrammingStateConverter.convertToLanguage(twice.toBeExpression, Java).losesFunctionality, ProgrammingStateConverter.convertToLanguage(twice.toBeExpression, Java).messages)
  }

  test("Snap's project variables keep their place through the meta information; without it they are the program's") {
    val python = ProgrammingState.fromRaw(
      """from turtle import *
        |
        |size: int = 2
        |
        |def step(times: int):
        |    forward(size * times)
        |
        |def main():
        |    count: int = 3
        |    step(count)
        |
        |main()
        |""".stripMargin, Python, KnownDependencies.libraries)
    val expected = converted(python.toBeExpression, Python).toPythonState.toString
    // size is used by the block step, so it stays the program's variable; count is a local of main.
    assertEquals(through(python, SnapLanguage, Python).toPythonState.toString, expected)
    // Snap keeps every program variable as a project variable; the meta information places each, so a global that
    // only startup uses stays global and main's local stays local.
    val onlyMain = ProgrammingState.fromRaw("from turtle import *\n\nx: int = 3\n\ndef main():\n    y: int = x + 1\n    forward(y)\n\nmain()\n", Python, KnownDependencies.libraries)
    val normalized = converted(onlyMain.toBeExpression, Python).toPythonState.toString
    val xml = converted(onlyMain.toBeExpression, SnapLanguage).toSnapXml
    assertEquals(snapMeta(onlyMain).variables, Map("x" -> VariableConfig(name("x"), int, VariablePosition.Program),
      "y" -> VariableConfig(name("y"), int, ofMain)))
    assertEquals(through(onlyMain, SnapLanguage, Python).toPythonState.toString, normalized)
    assertEquals(through(onlyMain, SnapLanguage, Java).toJavaState.toString, converted(onlyMain.toBeExpression, Java).toJavaState.toString)
    // Without meta information, as in a project made in Snap, every project variable is the program's, a saved number
    // a float.
    val unmarked = ProgrammingState.fromRaw(withoutMeta(xml), SnapLanguage, KnownDependencies.libraries)
    val fallback = converted(unmarked.toBeExpression, Python).toPythonState.toString
    assert(fallback.linesIterator.exists(_.startsWith("x: float = 3")) && fallback.linesIterator.exists(_.startsWith("y: float")) &&
      !fallback.contains("    x: "), fallback)
    assertEquals(converted(unmarked.toBeExpression, Python).toBeExpression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args), List(4.0))
    assertRoundTripsFromEachLanguage(python, Some(Seq(forward(6))))
  }

  test("a Java list survives Java -> Python -> Java and Java -> Snap -> Java") {
    val java = ProgrammingState.fromRaw(
      """class Main {
        |  public static void main(String[] args) {
        |    List<Integer> myList = new ArrayList(5);
        |    myList.add(1);
        |    myList.add(2);
        |    myList.add(7);
        |    myList.set(2, 3);
        |    System.out.println("myList: " + myList + ", size: " + myList.size());
        |  }
        |}""".stripMargin, Java, KnownDependencies.libraries)
    assertRoundTrips(java, Seq(Python, SnapLanguage), None)
    // `new ArrayList(5)` is an empty list with room for five items, as in Java; the items are added.
    val printed = converted(java.toBeExpression, Java).toString
    assert(printed.contains("myList = new ArrayList<>();"), printed)
    assert(printed.contains("myList.set(2, 3);"), printed)
    val expected = "myList: [1, 2, 3], size: 3\n"
    assertEquals(java.toBeExpression.programExecution.stdout, expected)
    for target <- Seq(Python, SnapLanguage) do
      assertEquals(through(java, target, Java).toBeExpression.programExecution.stdout, expected, target.toString)
  }

  test("lists with items run alike after Java -> Python -> Java and Java -> Snap -> Java") {
    val java = ProgrammingState.fromRaw(
      """class Main {
        |  public static void main(String[] args) {
        |    List<Integer> myList = new ArrayList<>(Collections.nCopies(5, 0));
        |    myList.set(2, 3);
        |    int[] other = {4, 5};
        |    other[other.length - 1] = myList.get(2);
        |    myList.add(other[1]);
        |    System.out.println("myList: " + myList + ", size: " + myList.size());
        |  }
        |}""".stripMargin, Java, KnownDependencies.libraries)
    assertRoundTrips(java, Seq(Python, SnapLanguage), None)
    val expected = "myList: [0, 0, 3, 0, 0, 3], size: 6\n"
    assertEquals(java.toBeExpression.programExecution.stdout, expected)
    for target <- Seq(Python, SnapLanguage) do
      assertEquals(through(java, target, Java).toBeExpression.programExecution.stdout, expected, target.toString)
  }

  /** Shared module variables, their reassignment, and nested arithmetic used by main and a helper. */
  private val calculationPython =
    """side = 40
      |gap = side / 2 + 10
      |def step(factor):
      |    forward((side + gap) * factor - gap / 2)
      |step(2)
      |turn_right((side % 7) * 10 + 5)
      |side = side * 2 - (gap - 5) * 3
      |step((side - gap) / (gap + 10))
      |""".stripMargin
  // side = 40, gap = 30; step(2) = 125; turn 55; side = 5; step(-0.625) = -36.875
  private val calculationCommands = Seq(forward(125), right(55), forward(-36.875))

  test("shared variables and nested calculations survive every language pair, starting in Java") {
    val java = """class Main {
      |    static double side = 40;
      |    static double gap;
      |    static void step(double factor) {
      |        Turtle.forward((side + gap) * factor - gap / 2);
      |    }
      |    public static void main(String[] args) {
      |        gap = side / 2 + 10;
      |        step(2);
      |        Turtle.turnRight((side % 7) * 10 + 5);
      |        side = side * 2 - (gap - 5) * 3;
      |        step((side - gap) / (gap + 10));
      |    }
      |}
      |""".stripMargin
    assertRoundTrips(ProgrammingStateTextBased.fromRaw(java, Java, KnownDependencies.libraries), all, Some(calculationCommands))
  }

  test("shared variables and nested calculations survive every language pair, starting in Snap") {
    assertRoundTrips(ProgrammingState.fromRaw(calculationPython, Python, KnownDependencies.libraries).toSnapStructured, all, Some(calculationCommands))
  }

  test("formatting does not matter: tabs, two-space indentation, CRLF and spacing normalise identically") {
    val variants = Seq(
      calculationPython,
      calculationPython.replace("    ", "\t"),
      calculationPython.replace("    ", "  ").replace(" = ", "=").replace("\n", "\r\n"),
      calculationPython.replace("(side + gap) * factor", "( side+gap )*factor"))
    val normalized = variants.map(variant => ProgrammingState.fromRaw(variant, Python, KnownDependencies.libraries).toBeExpression.toPythonState.toString)
    assertEquals(normalized.distinct.size, 1, normalized.mkString("\n---\n"))
    // All variants normalise to the same text, so one of them stands for the rest.
    assertRoundTrips(ProgrammingState.fromRaw(variants.head, Python, KnownDependencies.libraries), all, Some(calculationCommands))
    val java = ProgrammingState.fromRaw(calculationPython, Python, KnownDependencies.libraries).toJavaState.toString
    val compactJava = java.linesIterator.map(line => line + (if line.contains("//") then "\n" else " ")).mkString.replaceAll(" +", " ").trim
    assertEquals(ProgrammingStateTextBased.fromRaw(compactJava, Java, KnownDependencies.libraries).toBeExpression.toJavaState.toString, java)
  }

  test("scenario A: the basic turtle script with a helper survives every language pair") {
    val python = """x = 100
      |def doSomething():
      |    forward(20)
      |    forward(20)
      |    forward(20)
      |def main():
      |    doSomething()
      |    forward(x)
      |main()
      |""".stripMargin
    val expected = Seq(forward(20), forward(20), forward(20), forward(100))
    assertRoundTripsFromEachLanguage(ProgrammingState.fromRaw(python, Python, KnownDependencies.libraries), Some(expected))
  }

  test("the __main__ guard runs its body, so a guarded main() is the entry point") {
    val python = """def main():
      |    forward(20)
      |
      |if __name__ == "__main__":
      |    main()
      |""".stripMargin
    val state = ProgrammingState.fromRaw(python, Python, KnownDependencies.libraries)
    assertEquals(commands(state), List(forward(20)))
    assertEquals(state.toJavaState.toString, ProgrammingState.fromRaw("forward(20)", Python, KnownDependencies.libraries).toJavaState.toString)
    assertRoundTrips(state, all, Some(Seq(forward(20))))
  }

  test("a Python main() that is not the program's start stays a helper; Java keeps it as an overload of its start") {
    val python = ProgrammingState.fromRaw("""def main():
      |    forward(20)
      |
      |main()
      |left(90)
      |main()
      |""".stripMargin, Python, KnownDependencies.libraries)
    assertRoundTrips(python, all, Some(Seq(forward(20), left(90), forward(20))))
    val java = converted(python.toBeExpression, Java).toString
    assert(java.contains("    static void main() {\n        Turtle.forward(20);") && java.contains("public static void main(String[] unusableArgs) {\n        main();"), java)
    // A main the program never calls yet, as while typing, is kept the same way.
    val uncalled = ProgrammingState.fromRaw("import turtle\n\ndef main():\n    turtle.forward(60)\n    if 1 > 0:\n        pass\n", Python, KnownDependencies.libraries)
    assert(converted(uncalled.toBeExpression, Java).toString.contains("if (1 > 0)"))
    assertEquals(converted(converted(uncalled.toBeExpression, Java).toBeExpression, Python).toPythonState.toString,
      converted(uncalled.toBeExpression, Python).toPythonState.toString)
  }

  test("pen up and down survive every language pair") {
    val python = """forward(10)
      |penup()
      |forward(5)
      |pendown()
      |forward(10)
      |""".stripMargin
    val expected = Seq(forward(10), "PenUp" -> Seq.empty[Double], forward(5), "PenDown" -> Seq.empty[Double], forward(10))
    assertRoundTripsFromEachLanguage(ProgrammingState.fromRaw(python, Python, KnownDependencies.libraries), Some(expected))
  }

  test("Snap's repeat until with and without a negation survives the route through Python") {
    Seq("x < 30", "not x < 30").foreach { condition =>
      val python = s"x = 0\nwhile not ($condition):\n    forward(10)\n    x = x + 10\n"
      val state = ProgrammingState.fromRaw(python, Python, KnownDependencies.libraries).toSnapStructured
      val expected = if condition.startsWith("not") then Seq(forward(10), forward(10), forward(10)) else Nil
      assertRoundTrips(state, all, Some(expected))
      assert(!state.toPythonState.toString.contains("not (not"), state.toPythonState.toString)
    }
  }

  test("scenario B: while, fixed repetition, if, if-else and if-elif-else survive every language pair") {
    val python = """length = 10
      |count = 0
      |while count < 3:
      |    forward(length)
      |    count = count + 1
      |for i in range(2):
      |    turn_right(90)
      |if length > 5:
      |    forward(1)
      |if count == 2:
      |    forward(2)
      |else:
      |    turn_left(30)
      |if length < 5:
      |    forward(3)
      |elif length < 20:
      |    forward(4)
      |else:
      |    forward(5)
      |""".stripMargin
    val expected = Seq(forward(10), forward(10), forward(10), right(90), right(90), forward(1), left(30), forward(4))
    assertRoundTripsFromEachLanguage(ProgrammingState.fromRaw(python, Python, KnownDependencies.libraries), Some(expected))
  }

  test("a Java for loop that does not count by one becomes an initialisation and a while loop in every language") {
    val java = """class Main {
      |    public static void main(String[] args) {
      |        for (int size = 10; size > 0; size -= 3) {
      |            Turtle.forward(size);
      |        }
      |    }
      |}
      |""".stripMargin
    val expected = Seq(forward(10), forward(7), forward(4), forward(1))
    assertRoundTripsFromEachLanguage(ProgrammingStateTextBased.fromRaw(java, Java, KnownDependencies.libraries), Some(expected))
  }

  test("Python ranges with a step count with that step in every language") {
    val python = """for size in range(10, 0, -3):
      |    forward(size)
      |for angle in range(0, 50, 20):
      |    turn_right(angle)
      |""".stripMargin
    val expected = Seq(forward(10), forward(7), forward(4), forward(1), right(0), right(20), right(40))
    assertRoundTripsFromEachLanguage(ProgrammingState.fromRaw(python, Python, KnownDependencies.libraries), Some(expected))
  }

  test("whole-number and floating-point types keep their kind in every round trip: Java int is Python int, double is float") {
    val java = """class Main {
      |    static void koch(double laenge, int tiefe) {
      |        Turtle.forward(laenge);
      |    }
      |}
      |""".stripMargin
    val state = ProgrammingStateTextBased.fromRaw(java, Java, KnownDependencies.libraries)
    assertRoundTrips(state, Seq(Python, Java), None)
    assertRoundTrips(state.toPythonState, Seq(Python, Java), None)
    val python = state.toPythonState.toString
    assert(!python.contains("def main"), "a class Main leaves no room for a main function: " + python)
    assert(python.contains("def koch(laenge: float, tiefe: int):"), python)
    val back = state.toPythonState.toJavaState.toString
    assert(back.contains("static void koch(double laenge, int tiefe)"), back)
    val annotated = ProgrammingState.fromRaw("def koch(laenge: float, tiefe: int):\n    forward(laenge)\n", Python, KnownDependencies.libraries)
    assert(annotated.toJavaState.toString.contains("koch(double laenge, int tiefe)"), annotated.toJavaState.toString)
  }

  test("whole-number parameters stay whole through recursion and true division, also through Snap") {
    val java = """class Main {
      |    static void koch(double laenge, int tiefe) {
      |        if (tiefe == 0) {
      |            Turtle.forward(laenge);
      |        } else {
      |            koch(laenge / 3, tiefe - 1);
      |            Turtle.turnLeft(60);
      |            koch(laenge / 3, tiefe - 1);
      |        }
      |    }
      |
      |    static double ratio(int a, int b) {
      |        return (double) a / b;
      |    }
      |
      |    public static void main(String[] args) {
      |        koch(90, 1);
      |        Turtle.forward(ratio(7, 2) * 10);
      |    }
      |}
      |""".stripMargin
    val state = ProgrammingStateTextBased.fromRaw(java, Java, KnownDependencies.libraries)
    val expected = Seq(forward(30), left(60), forward(30), forward(35))
    // Snap has no types: routes through it keep the behaviour, including whole-number and true division.
    assertRoundTripsFromEachLanguage(state, Some(expected))
    val python = state.toPythonState.toString
    assert(python.contains("tiefe: int") && python.contains("a: int, b: int"), python)
    val back = state.toPythonState.toJavaState.toString
    assert(back.contains("int tiefe") && back.contains("(double) a / b"), back)
  }

  test("whole-number division keeps its meaning in every language; Snap truncates with sign, floor and abs") {
    val java = """class Main {
      |    static int half(int value) {
      |        return value / 2;
      |    }
      |
      |    public static void main(String[] args) {
      |        Turtle.forward(half(7) * 10);
      |        Turtle.forward((double) 7 / 2 * 10);
      |        Turtle.forward(half(-7) * -10);
      |    }
      |}
      |""".stripMargin
    val state = ProgrammingStateTextBased.fromRaw(java, Java, KnownDependencies.libraries)
    // 7 / 2 is 3 as whole-number division and 3.5 as true division; -7 / 2 truncates towards zero to -3, not -4.
    val expected = Seq(forward(30), forward(35), forward(30))
    assertRoundTripsFromEachLanguage(state, Some(expected))
    assert(state.toPythonState.toString.contains("def half(value: int) -> int:"), state.toPythonState.toString)
    val snap = state.toSnapXml
    assert(snap.contains("<option>sign</option>") && snap.contains("<option>floor</option>") && snap.contains("<option>abs</option>"), snap)
  }

  test("types at function boundaries and of program variables survive the route through Snap unchanged") {
    val java = """class Main {
      |    static int count = 3;
      |    static double size = 2.5;
      |
      |    static int twice(int n) {
      |        return n * 2;
      |    }
      |
      |    static boolean big(double x) {
      |        return x > 10;
      |    }
      |
      |    static void koch(double laenge, int tiefe) {
      |        Turtle.forward(laenge * tiefe);
      |    }
      |
      |    public static void main(String[] args) {
      |        koch(twice(count) * size, 1);
      |        if (big(size)) {
      |            Turtle.turnLeft(90);
      |        }
      |    }
      |}
      |""".stripMargin
    val state = ProgrammingStateTextBased.fromRaw(java, Java, KnownDependencies.libraries)
    val normalizedJava = converted(state.toBeExpression, Java).toJavaState.toString
    val viaSnap = converted(converted(state.toBeExpression, SnapLanguage).toBeExpression, Java).toJavaState.toString
    Seq("int count = 3;", "double size = 2.5;", "static int twice(int n)", "static boolean big(double x)",
      "static void koch(double laenge, int tiefe)").foreach { signature =>
      assert(normalizedJava.contains(signature), s"$signature in\n$normalizedJava")
      assert(viaSnap.contains(signature), s"$signature lost through Snap:\n$viaSnap")
    }
    val python = converted(state.toBeExpression, Python).toPythonState.toString
    val pythonViaSnap = converted(converted(converted(state.toBeExpression, Python).toBeExpression, SnapLanguage).toBeExpression, Python)
      .toPythonState.toString
    Seq("count: int", "size: float", "def twice(n: int) -> int:", "def big(x: float) -> bool:", "def koch(laenge: float, tiefe: int):")
      .foreach(signature => assert(pythonViaSnap.contains(signature), s"$signature lost through Snap:\n$pythonViaSnap\nfrom\n$python"))
    assertRoundTripsFromEachLanguage(state, Some(Seq(forward(15))))
    val snap = state.toSnapXml
    // Snap keeps Main's global code as program variables and blocks with their types.
    val meta = snapMeta(state)
    assertEquals(meta.functions("twice"), FunctionConfig(Map("n" -> int), Some(int)))
    assertEquals(meta.variables("count").associatedType, int)
    assertEquals(meta.variables("count").position, VariablePosition.Program)
    assertEquals(meta.variables("size").associatedType, float)
  }

  test("a Snap project without type headers reads numbers as float, as from Snap's own editor") {
    val typed = ProgrammingStateTextBased.fromRaw("class Main {\n    static int twice(int n) {\n        return n * 2;\n    }\n\n    public static void main(String[] args) {\n        Turtle.forward(twice(3));\n    }\n}\n", Java, KnownDependencies.libraries).toSnapXml
    val plain = withoutMeta(typed)
    val python = ProgrammingState.fromRaw(plain, SnapLanguage, KnownDependencies.libraries).toPythonState.toString
    assert(python.contains("def twice(n: float) -> float:"), python)
    val damaged = typed.replaceAll("<metaInformation>.*?</metaInformation>", "<metaInformation>{this is not meta information</metaInformation>")
    assert(ProgrammingState.fromRaw(damaged, SnapLanguage, KnownDependencies.libraries).toPythonState.toString.contains("def twice(n: float)"), "a damaged header is ignored")
  }

  test("bool of a number has no Java conversion, so it comes back as the comparison Java uses") {
    val python = ProgrammingState.fromRaw("size = 3\nif bool(size):\n    forward(size)\n", Python, KnownDependencies.libraries)
    val java = converted(python.toBeExpression, Java)
    assert(java.toString.contains("if ((size != 0)) {") || java.toString.contains("if (size != 0) {"), java.toString)
    val back = converted(java.toBeExpression, Python)
    assert(back.toString.contains("if size != 0:"), back.toString)
    assertEquals(commands(back), commands(python))
    assertEquals(commands(back), List(forward(3)))
  }

  /** Quotes inside strings, math functions and operator precedence; `main` is defined but not called. */
  private val mathPython =
    """from math import sqrt
      |from random import random
      |
      |def main():
      |    print("hai'")
      |    print('"hai"')
      |    x = random()*10 + 5
      |    print(3+pow(x,2)*2-2 > 23+56/8 * sqrt(64))
      |    y = True or False and True
      |
      |main()
      |""".stripMargin

  test("strings with quotes, math functions and precedence survive every language pair, starting in Python") {
    assertRoundTrips(ProgrammingState.fromRaw(mathPython, Python, KnownDependencies.libraries), all, None)
    def renderedIn(language: ProgrammingLanguage) =
      rendered(converted(ProgrammingState.fromRaw(mathPython, Python, KnownDependencies.libraries).toBeExpression, language), language)
    val python = renderedIn(Python)
    assert(python.contains("print(\"hai'\")") && python.contains("print(\"\\\"hai\\\"\")"), python)
    assert(python.contains("random() * 10") && python.contains("x ** 2") && python.contains("sqrt(64)"), python)
    val java = renderedIn(Java)
    assert(java.contains("System.out.println(\"\\\"hai\\\"\");"), s"Java strings are double-quoted:\n$java")
    assert(java.contains("Math.random() * 10") && java.contains("Math.pow(x, 2.0)") && java.contains("Math.sqrt(64)"), java)
    assert(java.contains("56.0 / 8"), s"Python's exact division stays exact in Java:\n$java")
    assert(java.contains("true || (false && true)"), java)
    val snap = renderedIn(SnapLanguage)
    assert(snap.contains("<block s=\"reportMonadic\"><l><option>sqrt</option></l><l>64</l></block>"), snap)
    assert(snap.contains("<block s=\"reportRandom\"><l>0</l><l>0.9999999999999999</l></block>"), snap)
    assert(snap.contains("<l>&quot;hai&quot;</l>") && (snap.contains("<l>hai&apos;</l>") || snap.contains("<l>hai'</l>")), snap)
    assert(!snap.contains("<l>True</l>"), s"truth values are not text in Snap:\n$snap")
  }

  test("an expression statement survives Python -> Snap -> Python as a reporter standing in the script") {
    for source <- Seq("def doStuff():\n    0 + 0\n", "def twice(n: int) -> int:\n    return n * 2\n\ndef main():\n    twice(3)\n\nmain()\n") do {
      val python = ProgrammingState.fromRaw(source, Python, KnownDependencies.libraries)
      val normalized = rendered(converted(python.toBeExpression, Python), Python)
      assertEquals(rendered(through(python, SnapLanguage, Python), Python), normalized)
    }
  }

  test("an expression statement Snap has no block for is refused, never dropped on the way through Snap") {
    val python = ProgrammingState.fromRaw("def do_stuff(x: int):\n    float(x)\n", Python, KnownDependencies.libraries)
    val normalized = rendered(converted(python.toBeExpression, Python), Python)
    val snap = ProgrammingStateConverter.convertToLanguage(converted(python.toBeExpression, Python).toBeExpression, SnapLanguage)
    snap.toOption.filterNot(_ => snap.losesFunctionality).foreach(state => assertEquals(rendered(converted(state.toBeExpression, Python), Python), normalized))
  }

  /** `source` written to Snap, saved as Snap XML and read again gives `source`'s text back in its language. */
  private def assertSurvivesSnap(source: String, language: ProgrammingLanguage): Unit = {
    val normalized = converted(ProgrammingState.fromRaw(source, language, KnownDependencies.libraries).toBeExpression, language)
    val saved = ProgrammingState.fromRaw(converted(normalized.toBeExpression, SnapLanguage).toSnapXml, SnapLanguage, KnownDependencies.libraries)
    assertEquals(rendered(converted(saved.toBeExpression, language), language), rendered(normalized, language))
  }

  test("negations, absolute values and floor divisions survive the route through Snap unchanged") {
    assertSurvivesSnap("def draw(x: int):\n    y: int = -x\n    forward(abs(y) // 2)\n    forward(-(x + 1))\n\ndraw(3)\n", Python)
  }

  test("the positions of list insertions and removals survive the route through Snap unchanged") {
    assertSurvivesSnap("def draw(x: int, items: list[int]):\n    items.insert(1, x)\n    items.insert(x, 4)\n    forward(items.pop(0))\n" +
      "    forward(items.pop(x))\n\ndraw(1, [1, 2, 3])\n", Python)
  }

  test("a value standing alone as a statement survives the route through Snap unchanged") {
    assertSurvivesSnap("def draw(x: int, items: list[int], s: str):\n    5\n    x\n    True\n    items\n    s\n    \"ab\"\n    forward(x)\n\n" +
      "draw(1, [1], \"a\")\n", Python)
  }

  test("comments survive the route through Snap on the block after them") {
    assertSurvivesSnap("# the step\nstep: int = 5\n\n# a side\ndef side(n: int):\n    # forward\n    forward(n)\n    if n > 1:\n" +
      "        # and back\n        back(n)\n\n# start\ndef main():\n    # twice\n    side(step)\n    side(step)\n\nmain()\n", Python)
    assertSurvivesSnap("class Main {\n    // a side\n    static void side(int n) {\n        // forward\n        Turtle.forward(n);\n    }\n\n" +
      "    // start\n    public static void main(String[] args) {\n        // once\n        side(3);\n    }\n}\n", Java)
  }

  test("locals declared without a value stay declared without a value through Snap") {
    assertSurvivesSnap("def draw(x: int):\n    y: int\n    if x > 1:\n        y = 1\n    else:\n        y = 2\n    forward(y)\n\n" +
      "def main():\n    z: int\n    z = 3\n    draw(z)\n\nmain()\n", Python)
    assertSurvivesSnap("class Main {\n    static void draw(int x) {\n        int y;\n        if (x > 1) {\n            y = 1;\n        } else {\n" +
      "            y = 2;\n        }\n        Turtle.forward(y);\n    }\n\n    public static void main(String[] args) {\n        int z;\n" +
      "        z = 3;\n        draw(z);\n    }\n}\n", Java)
  }

  test("texts that look like numbers stay texts through Snap") {
    assertSurvivesSnap("s: str = \"4\"\n\ndef show(t: str):\n    print(t)\n\ndef main():\n    print(\"4\")\n    show(\"7\")\n    show(\"\")\n" +
      "    u: str = \" 3.5 \"\n    print(u + s)\n    items: list[str] = [\"1\", \"x\"]\n    print(items[0])\n    print(\"4\" == s)\n\nmain()\n", Python)
  }

  test("a loop counter first used in a nested loop stays that loop's own through Snap, neither renamed nor declared before") {
    assertSurvivesSnap("class Main {\n    public static void main(String[] args) {\n        for (int i = 0; i < 2; i++) {\n" +
      "            for (int j = 0; j < 3; j++) {\n                Turtle.forward(i + j);\n            }\n        }\n" +
      "        for (int j = 0; j < 2; j++) {\n            Turtle.forward(j);\n        }\n    }\n}\n", Java)
  }

  test("a whole number converted to a decimal and shown as text stays a decimal through Snap, and prints so") {
    val source = "class Main {\n    public static void main(String[] args) {\n        int n = 3;\n        System.out.println((double) n);\n" +
      "        System.out.println(\"v=\" + (double) n);\n    }\n}\n"
    assertSurvivesSnap(source, Java)
    val java = ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries)
    val saved = ProgrammingState.fromRaw(converted(java.toBeExpression, SnapLanguage).toSnapXml, SnapLanguage, KnownDependencies.libraries)
    assertEquals(saved.toBeExpression.programExecution.stdout, "3.0\nv=3.0\n")
  }

  test("text joined from several values survives Snap without added conversions to text") {
    assertSurvivesSnap("class Main {\n    public static void main(String[] args) {\n        int n = 3;\n        double d = 2.5;\n" +
      "        String s = \"x\";\n        System.out.println(s + n + d);\n        String t = n + s + n;\n        System.out.println(t);\n    }\n}\n", Java)
  }

  /** `source` read, saved as Snap, read again and written in its language. */
  private def viaSnap(source: String, language: ProgrammingLanguage): String = {
    val saved = ProgrammingState.fromRaw(converted(ProgrammingState.fromRaw(source, language, KnownDependencies.libraries).toBeExpression, SnapLanguage).toSnapXml,
      SnapLanguage, KnownDependencies.libraries)
    rendered(converted(saved.toBeExpression, language), language)
  }
  private def javaMain(body: String*) =
    "class Main {\n    public static void main(String[] args) {\n" + body.map("        " + _ + "\n").mkString + "    }\n}\n"
  private def reported(source: String, language: Java.type, pattern: String): Seq[Int] =
    ProgrammingStateConverter.read(ProgrammingStateTextBased.fromRaw(source, language)).orThrow.appliedPatterns
      .filter(_.patternId.value == pattern).flatMap(_.span.map(_.startLine))

  private val usualLoops = Seq("for (int a = 0; a < n; a = a + 1) {", "for (int b = 0; b < 3; b = b + 1) {", "for (int c = 1; c <= 10; c = c + 1) {",
    "for (int d = n - 1; d >= 0; d = d - 1) {", "for (int e = 0; e < n - 1; e = e + 1) {", "for (int f = 1; f <= n; f = f + 1) {")

  test("Java's usual counting loop bounds survive Snap unchanged, without a report".tag(it.evadid.workbook.support.DesignDecision)) {
    val source = javaMain(("int n = 4;" +: usualLoops.flatMap(loop => Seq(loop, s"    System.out.println(${loop.charAt(9)});", "}")))*)
    val back = viaSnap(source, Java)
    usualLoops.foreach(loop => assert(back.contains(loop), back))
    assertEquals(reported(source, Java, "java-counting-loop-bound"), Nil)
  }

  test("a Java loop bound in its other form is reported and written back in the usual form, counting the same values") {
    val source = javaMain("int n = 4;", "for (int i = 0; i <= 2; i = i + 1) {", "    System.out.println(i);", "}",
      "for (int j = 1; j < n + 1; j = j + 1) {", "    System.out.println(j);", "}")
    assertEquals(reported(source, Java, "java-counting-loop-bound"), Seq(4, 7))
    val back = viaSnap(source, Java)
    Seq("for (int i = 0; i < 3; i = i + 1) {", "for (int j = 1; j <= n; j = j + 1) {").foreach(loop => assert(back.contains(loop), back))
    assertEquals(ProgrammingState.fromRaw(back, Java, KnownDependencies.libraries).toBeExpression.programExecution.stdout, "0\n1\n2\n1\n2\n3\n4\n")
  }

  test("Java writes a whole number in a double variable or result without a cast, as Java widens it there".tag(it.evadid.workbook.support.DesignDecision)) {
    val source = "class Main {\n    static double half(int n) {\n        return n;\n    }\n\n    public static void main(String[] args) {\n" +
      "        int n = 3;\n        double x = n;\n        x = n;\n        System.out.println(x);\n        System.out.println(half(n));\n    }\n}\n"
    val back = viaSnap(source, Java)
    Seq("double x = n;", "x = n;", "return n;").foreach(line => assert(back.contains(line), back))
    assert(!back.contains("(double)"), back)
    assertEquals(reported(source, Java, "java-widening-cast-left-out"), Nil)
  }

  test("a cast to double that Java does by itself is reported and written back without it, printing the same") {
    val source = javaMain("int n = 3;", "double x = (double) n;", "System.out.println(x);")
    assertEquals(reported(source, Java, "java-widening-cast-left-out"), Seq(4))
    val back = viaSnap(source, Java)
    assert(back.contains("double x = n;"), back)
    assertEquals(ProgrammingState.fromRaw(back, Java, KnownDependencies.libraries).toBeExpression.programExecution.stdout, "3.0\n")
  }

  test("a whole-number literal where a decimal is expected is reported as replaced by a decimal literal, at its statement") {
    val source = javaMain("double x = 3;", "x = 4.5;", "System.out.println(x);")
    assertEquals(reported(source, Java, "whole-literal-to-decimal-literal"), Seq(3))
    assertEquals(reported(javaMain("double x = 3.0;", "int n = 3;", "System.out.println(x + n);"), Java, "whole-literal-to-decimal-literal"), Nil)
    assert(viaSnap(source, Java).contains("double x = 3.0;"), viaSnap(source, Java))
  }

  test("Snap changes only numbers by an amount; text appended to a variable is set to a join") {
    val source = "def main():\n    s: str = \"a\"\n    s = s + \"!\"\n    n: int = 1\n    n = n + 2\n    print(s)\n    print(n)\n\nmain()\n"
    val xml = converted(ProgrammingState.fromRaw(source, Python, KnownDependencies.libraries).toBeExpression, SnapLanguage).toSnapXml
    assertEquals("""<block s="doChangeVar"><l>(\w+)</l>""".r.findAllMatchIn(xml).map(_.group(1)).toList, List("n"), clue = xml)
    assertSurvivesSnap(source, Python)
  }

  test("a call of a function nothing defines converts as written, with a notice") {
    val python = ProgrammingState.fromRaw("from turtle import *\n\ndef main():\n    forward(heading())\n\nmain()\n", Python, KnownDependencies.libraries)
    val java = ProgrammingStateConverter.convertToLanguage(python, Java)
    assert(java.toOption.exists(_.toJavaState.toString.contains("heading()")), java.toOption)
    assert(java.notices.exists(_.text.contains("heading")), java.notices)
  }

  test("a Snap script variable that may be read before it is set starts at 0, as in Snap") {
    val xml = """<project><scenes select="1"><scene><stage><sprites select="1"><sprite><scripts><script><block s="receiveGo"></block>""" +
      """<block s="doDeclareVariables"><list><l>a</l></list></block><block s="forward"><block var="a"/></block>""" +
      """<block s="doSetVar"><l>a</l><l>5</l></block><block s="forward"><block var="a"/></block></script></scripts></sprite></sprites></stage></scene></scenes></project>"""
    val snap = ProgrammingState.fromRaw(xml, SnapLanguage, KnownDependencies.libraries)
    Seq(Python, Java).foreach(language => assertEquals(commands(converted(snap.toBeExpression, language)), List(forward(0), forward(5)), language))
  }

  /** Java programs of the kinds the shared pipeline must run and convert identically in every language: each draws
    * the commands computed by hand, in Java and after every route through the other languages.
    */
  private def mainClass(members: String, main: String) =
    s"class Main {\n$members\n    public static void main(String[] args) {\n$main\n    }\n}\n"
  private val javaCorpus: Seq[(String, String, Seq[(String, Seq[Double])])] = Seq(
    ("a parameterised helper called in a counting loop",
      mainClass("    static void square(double side) {\n        for (int i = 0; i < 4; i++) {\n            Turtle.forward(side);\n            Turtle.turnRight(90);\n        }\n    }",
        "        square(25);"),
      Seq.fill(4)(Seq(forward(25), right(90))).flatten),
    ("recursion with a returned value",
      mainClass("    static double size(double n) {\n        if (n <= 1) {\n            return 10;\n        }\n        return size(n - 1) + 5;\n    }",
        "        Turtle.forward(size(3));"),
      Seq(forward(20))),
    ("a while loop with compound assignments",
      mainClass("", "        double length = 5;\n        while (length < 40) {\n            Turtle.forward(length);\n            length *= 2;\n            length -= 1;\n        }"),
      Seq(forward(5), forward(9), forward(17), forward(33))),
    ("short-circuit conditions and nested branches",
      mainClass("    static void step(double n) {\n        if (n > 2 && n < 10) {\n            if (n % 2 == 0) {\n                Turtle.forward(n);\n            } else {\n                Turtle.turnLeft(n);\n            }\n        } else if (n >= 10 || n == 0) {\n            Turtle.turnRight(n);\n        }\n    }",
        "        step(0);\n        step(1);\n        step(4);\n        step(5);\n        step(12);"),
      Seq(right(0), forward(4), left(5), right(12))),
    ("several helpers sharing a static field",
      mainClass("    static double total = 0;\n    static void grow(double by) {\n        total = total + by;\n    }\n    static void draw() {\n        Turtle.forward(total);\n    }",
        "        grow(3);\n        draw();\n        grow(4);\n        draw();"),
      Seq(forward(3), forward(7)))
  )

  /** Every BeExpression survives chains through two other languages: Java → B → C → Java gives back Java's program. */
  private val chains = for { first <- all; second <- all if Set(Java, first, second).size == 3 } yield (Java, first, second)

  javaCorpus.foreach { (label, java, expected) =>
    test(s"Java $label draws the same after every route back and every chain through two other languages") {
      val parsed = ProgrammingStateTextBased.fromRaw(java, Java, KnownDependencies.libraries)
      assertRoundTrips(parsed, all, Some(expected))
      val source = converted(parsed.toBeExpression, Java)
      chains.foreach { (origin, first, second) =>
        val back = converted(converted(converted(source.toBeExpression, first).toBeExpression, second).toBeExpression, origin)
        assertEquals(commands(back), expected.toList, s"$origin -> $first -> $second -> $origin")
        val again = converted(converted(converted(back.toBeExpression, first).toBeExpression, second).toBeExpression, origin)
        assertEquals(rendered(again, origin), rendered(back, origin), s"$origin -> $first -> $second -> $origin is not stable")
      }
    }
  }
}

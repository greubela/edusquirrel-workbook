package it.evadid.vm.conversion

import it.evadid.vm.diagnostics.DiagnosticPlaces.*
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.diagnostics.DiagnosticKind
import it.evadid.core.datastructures.language.AppLanguage.{EvaLanguage, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.uml.{UmlEntityKey, UmlEntityKind, UmlMemberKey}
import it.evadid.vm.conversion.layer.{PatternId, PipelineLayer, StructureDefinition, StructurePath, StructureType}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import munit.FunSuite
import it.evadid.core.datastructures.language.MapTexts.getInLanguage

class ConversionAnalysisSpec extends FunSuite {
  private def state(text: String, language: ProgrammingLanguage): ProgrammingStateTextBased =
    ProgrammingState.fromRaw(text, language) match {
      case value: ProgrammingStateTextBased => value
      case other => fail(s"not a text state: $other")
    }

  private def path(definitions: StructureDefinition*): StructurePath = StructurePath(definitions.toVector)

  private def cls(name: String) = StructureDefinition(StructureType.Class, name)

  private def function(name: String, parameters: String*) = StructureDefinition(StructureType.Function, name, Some(parameters.toVector))

  private def pythonFunction(name: String) = StructureDefinition(StructureType.Function, name)

  private val java = state(
    """class Main {
      |  static void draw(int size) {
      |    size += 2;
      |    Turtle.forward(size);
      |  }
      |  static void draw() {
      |    draw(1);
      |  }
      |  static class Inner {
      |    void step(String[] names, int count) {}
      |  }
      |}""".stripMargin, Java)

  /** Without the nested class, whose parameter type has no shared form; this one converts. */
  private val convertible = state(
    """class Main {
      |  static void draw(int size) {
      |    size += 2;
      |    Turtle.forward(size);
      |  }
      |}""".stripMargin, Java)

  private val python = state(
    """from turtle import *
      |class Walker:
      |    def step(self, size):
      |        size += 1
      |        forward(size)
      |
      |def turn(angle):
      |    angle += 1
      |    left(angle)
      |
      |count = 0
      |count += 1
      |turn(count)
      |""".stripMargin, Python)

  test("definitions have paths from their declarations: overloads by parameter types, nested classes within their outer class") {
    val (kind, defined) = ProgrammingStateConverter.definitionPaths(java).orThrow.values.head
    assertEquals(kind.language, Java)
    assertEquals(defined.map(_.path).toSet, Set(path(cls("Main")), path(cls("Main"), function("draw", "int")), path(cls("Main"), function("draw")),
      path(cls("Main"), cls("Inner")), path(cls("Main"), cls("Inner"), function("step", "String[]", "int"))))
    assertEquals(path(cls("Main"), function("draw", "int")).toString, "[class Main, function draw(int)]")
    assertEquals(path(cls("Main"), function("draw", "int")).label, "Main.draw(int)")
  }

  test("Python's module functions and variables lie within its module code; classes are their own owners") {
    val (_, defined) = ProgrammingStateConverter.definitionPaths(python).orThrow.values.head
    val module = StructurePath.moduleCode
    assertEquals(defined.map(_.path).toSet, Set(path(cls("Walker")), path(cls("Walker"), pythonFunction("step")),
      module / pythonFunction("turn"), module / StructureDefinition(StructureType.Variable, "count")))
    assertEquals((module / pythonFunction("turn")).label, "turn")
  }

  test("reading changes are located by the innermost definition holding them, with their span and layer") {
    val changes = ProgrammingStateConverter.conversionAnalysis(java, Nil).reading
    val compound = changes.filter(_.kind == DiagnosticKind.AppliedPattern(PatternId("java-compound-assignment"), relevant = true))
    assertEquals(compound.map(_.path), Vector(Some(path(cls("Main"), function("draw", "int")))))
    assertEquals(compound.map(_.layer), Vector(PipelineLayer.Normalized))
    assertEquals(compound.flatMap(_.location).map(location => java.moduleTexts.head.substring(location.span.start, location.span.end)), Vector("size += 2;"))
    val pythonPaths = ProgrammingStateConverter.conversionAnalysis(python, Nil).reading
      .filter(_.kind == DiagnosticKind.AppliedPattern(PatternId("python-augmented-assignment"), relevant = true)).flatMap(_.path)
    assertEquals(pythonPaths.toSet, Set(path(cls("Walker"), pythonFunction("step")), StructurePath.moduleCode / pythonFunction("turn"),
      StructurePath.moduleCode))
  }

  test("a class name the writers write with capital initials is a located reading change naming both spellings") {
    def renamed(text: String, language: ProgrammingLanguage) = ProgrammingStateConverter.conversionAnalysis(state(text, language), Nil).reading
      .filter(_.kind == DiagnosticKind.AppliedPattern(PatternId("class-name-capitalized"), relevant = true))

    val python = renamed("class maths:\n    @staticmethod\n    def power(a: float, b: float) -> float:\n        return a * b\n\nprint(maths.power(3, 3))\n", Python)
    assertEquals(python.flatMap(_.location).map(_.span.startLine), Vector(1))
    assertEquals(python.flatMap(_.path), Vector(path(cls("maths"))))
    assertEquals(python.map(_.message.getInLanguage(AppLanguage.German)),
      Vector("Klassennamen werden mit großen Anfangsbuchstaben geschrieben: Aus maths wird Maths, auch wo die Klasse verwendet wird."))
    assertEquals(renamed("class my_box:\n    pass\n\nb = my_box()\n", Python).map(_.message.getInLanguage(AppLanguage.English)),
      Vector("Class names are written with capital initials: my_box becomes MyBox, also where the class is used."))
    assertEquals(renamed("class point {\n  int x;\n}\n", Java).flatMap(_.location).map(_.span.startLine), Vector(1))
    assertEquals(renamed("class Math:\n    pass\n", Python), Vector.empty)
    assertEquals(renamed("class Main {\n  public static void main(String[] args) {}\n}\n", Java), Vector.empty)
  }

  test("patterns whose change is not relevant are no changes: a Java program reading needs only to move its main methods has none") {
    val mains = state("class Main {\n  static int count = 0;\n\n  static void step() {\n    count = count + 1;\n  }\n\n" +
      "  public static void main(String[] args) {\n    step();\n    Turtle.forward(count);\n  }\n}", Java)
    val applied = ProgrammingStateConverter.read(mains).orThrow.appliedPatterns
    assertEquals(applied.map(pattern => pattern.patternId.value -> pattern.relevant).distinct,
      Vector("java-move-main-methods-to-global-code" -> false), "the reading's step diagnostics keep the applications")
    val analysis = ProgrammingStateConverter.conversionAnalysis(mains, Seq(Java, Python))
    assertEquals(analysis.reading, Vector.empty)
    assertEquals(analysis.targets(Java), Consequence.Unchanged)
    analysis.targets(Python) match {
      case Consequence.Changes(changes) => assert(!changes.exists(_.kind.isInstanceOf[DiagnosticKind.AppliedPattern]), changes)
      case other => assertEquals(other, Consequence.Unchanged)
    }
    val relevant = ProgrammingStateConverter.conversionAnalysis(state(mains.moduleTexts.head.replace("count = count + 1;", "count++;"), Java), Nil).reading
    assertEquals(relevant.map(_.kind), Vector(DiagnosticKind.AppliedPattern(PatternId("java-increment"), relevant = true)))
    assertEquals(relevant.flatMap(_.path), Vector(path(cls("Main"), function("step"))))
  }

  test("each target is blocked, lossless or converted with its located changes; the own language converts losslessly") {
    val analysis = ProgrammingStateConverter.conversionAnalysis(convertible, Seq(Java, Python, EvaLanguage))
    assertEquals(analysis.targets(Java), Consequence.Unchanged)
    val changes = analysis.targets(Python) match {
      case Consequence.Changes(found) => found
      case other => fail(s"Python converts with changes: $other")
    }
    assert(changes.exists(_.path.contains(path(cls("Main"), function("draw", "int")))), changes)
    assertEquals(analysis.reading, ProgrammingStateConverter.conversionAnalysis(convertible, Nil).reading)
    assert(analysis.targets(EvaLanguage).isInstanceOf[Consequence.Changes], analysis.targets(EvaLanguage))
    val sameArity = state("class Main {\n  static void draw(int size) { }\n  static void draw(double size) { }\n}", Java)
    assert(ProgrammingStateConverter.conversionAnalysis(sameArity, Seq(Python)).targets(Python).isInstanceOf[Consequence.Blocked],
      "overloads with as many parameters have no shared form")
    val unreadable = state("class Main {\n public static void main(String[] args) {\n Turtle.forward(;\n }\n}", Java)
    ProgrammingStateConverter.conversionAnalysis(unreadable, Seq(Python)).targets(Python) match {
      case Consequence.Blocked(errors) =>
        // The program's own error blocks it, where it is.
        assertEquals(errors.map(error => (error.kind, error.startLine)), Vector((DiagnosticKind.Unreadable, 3)), errors)
      case other => fail(s"unreadable code blocks the conversion: $other")
    }
    val plain = state("import turtle\nturtle.forward(10)\n", Python)
    assertEquals(ProgrammingStateConverter.conversionAnalysis(plain, Seq(Python, EvaLanguage)).targets,
      Map[ProgrammingLanguage, Consequence](Python -> Consequence.Unchanged, EvaLanguage -> Consequence.Unchanged))
  }

  test("a switch's consequence, for the notices row, is the consequence its tab showed before") {
    val java = state("class Main {\n  static void draw(int n) {\n    n++;\n    Turtle.forward(n);\n  }\n}", Java)
    val result = ProgrammingStateConverter.convertToLanguage(java, Python)
    assertEquals(ProgrammingStateConverter.consequence(java, result),
      ProgrammingStateConverter.conversionAnalysis(java, Seq(Python)).targets(Python))
    assert(ProgrammingStateConverter.consequence(java, result).isInstanceOf[Consequence.Changes])
  }

  test("a state without text has no located reading, but its targets are analysed") {
    val expression = convertible.toBeExpression
    val analysis = ProgrammingStateConverter.conversionAnalysis(expression, Seq(EvaLanguage, SnapLanguage))
    assertEquals(analysis.reading, Vector.empty)
    assertEquals(analysis.targets(EvaLanguage), Consequence.Unchanged)
    assert(analysis.targets.contains(SnapLanguage))
  }

  test("every shared built-in a line calls has a meaning, the calls of a library such as Arduino's included") {
    val sketch = state("void setup() {\n  pinMode(LED_BUILTIN, OUTPUT);\n}\n\nvoid loop() {\n  digitalWrite(LED_BUILTIN, HIGH);\n}\n",
      AppLanguage.ArduinoC)
    val uses = ProgrammingStateConverter.conversionAnalysis(sketch, Nil).intrinsics.flatMap(_.uses)
    assert(uses.exists(_.intrinsic == it.evadid.vm.code.defining.BeIntrinsic.Arduino), uses)
  }

  test("the analysis survives its text form") {
    import upickle.default.{read, write}
    val analysis = ProgrammingStateConverter.conversionAnalysis(convertible, Seq(Java, Python, EvaLanguage))
    assertEquals(read[ConversionAnalysis](write(analysis)), analysis)
    val blocked = ProgrammingStateConverter.conversionAnalysis(state("class Main {\n void f() {\n Turtle.forward(;\n }\n}", Java), Seq(Python))
    assertEquals(read[ConversionAnalysis](write(blocked)), blocked)
    assert(write(analysis).contains("\"changes\""), write(analysis))
  }

  test("class diagram entries are found by the paths of changes") {
    val javaDiagram = ProgrammingStateConverter.umlDiagram(java)
    val draw = UmlEntityKey("Main", Some(UmlMemberKey(UmlEntityKind.Function, "draw", 0)))
    assertEquals(javaDiagram.entityOf(path(cls("Main"), function("draw", "int"))), Some(draw))
    assertEquals(javaDiagram.entityOf(path(cls("Main"), function("draw"))), Some(draw.copy(member = Some(UmlMemberKey(UmlEntityKind.Function, "draw", 1)))))
    assertEquals(javaDiagram.entityOf(path(cls("Main"), cls("Inner"), function("step", "String[]", "int"))),
      Some(UmlEntityKey("Inner", Some(UmlMemberKey(UmlEntityKind.Function, "step", 0)))))
    assertEquals(javaDiagram.entityOf(path(cls("Main"))), Some(UmlEntityKey("Main", None)))
    assertEquals(javaDiagram.entityOf(StructurePath.program), None)
    val pythonDiagram = ProgrammingStateConverter.umlDiagram(python)
    val moduleBox = pythonDiagram.classes.head.name
    assertEquals(pythonDiagram.entityOf(StructurePath.moduleCode / pythonFunction("turn")),
      Some(UmlEntityKey(moduleBox, Some(UmlMemberKey(UmlEntityKind.Function, "turn", 0)))))
    assertEquals(pythonDiagram.entityOf(StructurePath.moduleCode), Some(UmlEntityKey(moduleBox, None)))
    assertEquals(pythonDiagram.entityOf(path(cls("Walker"), pythonFunction("step"))),
      Some(UmlEntityKey("Walker", Some(UmlMemberKey(UmlEntityKind.Function, "step", 0)))))
  }
}

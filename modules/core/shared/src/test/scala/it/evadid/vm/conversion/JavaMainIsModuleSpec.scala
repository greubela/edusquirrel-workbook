package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.{BeCallTarget, BeFunctionCall}
import it.evadid.vm.conversion.printing.{EntryFunction, StaticClassModule}
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite

/** A Java state's `mainIsModule` (see `docs/programming-state-meta-information.md`): raw Java reads its entry class as a
  * class, whose static `main` startup calls; a state converted from module code keeps `Main` as that module.
  */
class JavaMainIsModuleSpec extends FunSuite {
  private val classText =
    """class Main {
      |    static int count = 3;
      |
      |    static int twice(int n) {
      |        return 2 * n;
      |    }
      |
      |    public static void main(String[] unusableArgs) {
      |        int y = twice(count);
      |        count = count + 1;
      |        Turtle.forward(y + count);
      |    }
      |}""".stripMargin
  private val python = ProgrammingState.fromRaw("from turtle import *\n\ncount: int = 3\n\ndef twice(n: int) -> int:\n    return 2 * n\n\n" +
    "def main():\n    global count\n    y: int = twice(count)\n    count = count + 1\n    forward(y + count)\n\nmain()\n", Python)

  private def converted(state: ProgrammingState, language: ProgrammingLanguage): ProgrammingState = {
    // From the expression: Java's notice that int overflow is not kept does not count here.
    val result = state.toBeExpression.convertToLanguage(language)
    assert(!result.hasLostFunctionality, s"$language: ${result.conversionInfo}")
    result.finalState.getOrElse(fail(s"no $language state: ${result.conversionInfo}"))
  }
  private def drawing(state: ProgrammingState) = state.toBeExpression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args)
  private def program(state: ProgrammingState) = state.toBeExpression.expression.asInstanceOf[BeStartProgram]

  test("raw Java's entry class is a class; loose code and the empty program are module code") {
    assert(!ProgrammingStateJavaStructured.fromRaw(classText).metaInformation.mainIsModule)
    assert(ProgrammingStateJavaStructured.fromRaw("Turtle.forward(5);").metaInformation.mainIsModule, "loose code becomes Main's main")
    assert(ProgrammingStateJavaStructured.fromRaw("").metaInformation.mainIsModule)
    assert(ProgrammingStateJavaStructured.fromRaw(ProgrammingStateJavaStructured.fromRaw("").toString).metaInformation.mainIsModule,
      "an empty Main is the empty program")
    assert(ProgrammingStateJavaStructured.empty.metaInformation.mainIsModule)
  }

  test("the same text has both readings: as a class with a started main, or as module code with an entry function") {
    val source = SourceParsing.parse(classText, SourceLanguage.Java)
    val asClass = source.parsed().fold(error => throw error, _.expression.expression).asInstanceOf[BeStartProgram]
    val asModule = source.parsed(mainIsModule = true).fold(error => throw error, _.expression.expression).asInstanceOf[BeStartProgram]
    assertEquals(EntryFunction.entryClass(asClass).map(_.name.universalInterpretation()), Some("main"))
    assertEquals(EntryFunction.of(asClass), None)
    assertEquals(EntryFunction.entryClass(asModule), None)
    assert(EntryFunction.of(asModule).nonEmpty)
    val owner = EntryFunction.entryClass(asClass).get
    assertEquals(owner.staticAttributes.map(_.name.universalInterpretation()), List("count"))
    assert(owner.methods.forall(_.functionTypeInfo.funcType == BeDefineFunction.StaticMethod))
    // Both draw the same.
    assertEquals(ProgrammingStateBeExpression.of(asClass).turtleCommandExecutionInfo.completedCommands,
      ProgrammingStateBeExpression.of(asModule).turtleCommandExecutionInfo.completedCommands)
  }

  test("converter 3 records what the expression's structure implies; Java prints a class's own statics unqualified") {
    val raw = ProgrammingStateJavaStructured.fromRaw(classText)
    val fromClass = ProgrammingStateJavaStructured.of(raw.toBeExpression)
    assertEquals(fromClass.metaInformation, raw.metaInformation)
    assertEquals(fromClass.toString, classText)
    val fromModule = ProgrammingStateJavaStructured.of(python.toBeExpression)
    assert(fromModule.metaInformation.mainIsModule)
    assertEquals(fromModule.metaInformation.availableDependencies, python.availableDependencies)
    assertEquals(drawing(fromModule), drawing(python))
    // A local or parameter of the same name hides the static field, which Java then qualifies.
    val hidden = ProgrammingState.fromRaw("class Main {\n    static int n = 7;\n    static void draw(int n) {\n        Turtle.forward(Main.n + n);\n    }\n\n" +
      "    public static void main(String[] unusableArgs) {\n        draw(1);\n    }\n}", Java)
    assert(converted(hidden, Java).toString.contains("Turtle.forward(Main.n + n);"), converted(hidden, Java).toString)
    assertEquals(drawing(converted(hidden, Java)), List(8.0))
  }

  test("each language keeps the reading: a class Main stays a class, Python module code stays module code") {
    val raw = ProgrammingStateJavaStructured.fromRaw(classText)
    for language <- Seq(Python, SnapLanguage, Java) do {
      val back = converted(converted(raw, language), Java).asInstanceOf[ProgrammingStateJavaStructured]
      assertEquals(back.metaInformation.mainIsModule, false, s"via $language")
      assertEquals(back.toString, classText, s"via $language")
      assertEquals(drawing(back), drawing(raw), s"via $language")
    }
    val pythonClass = converted(raw, Python).toString
    assert(pythonClass.contains("class Main:\n    count: ClassVar[int] = 3") && pythonClass.trim.endsWith("Main.main()"), pythonClass)
    for language <- Seq(SnapLanguage, Java) do {
      val back = converted(converted(python, language), Python).toString
      assert(!back.contains("class Main") && back.contains("def main():"), s"via $language:\n$back")
      assertEquals(drawing(converted(python, language)), drawing(python), s"in $language")
    }
    assert(converted(python, Java).asInstanceOf[ProgrammingStateJavaStructured].metaInformation.mainIsModule)
  }

  test("Snap keeps a class of static members as Owner.member variables and blocks and restores the class") {
    val raw = ProgrammingStateJavaStructured.fromRaw(classText)
    val xml = raw.toSnapXml
    assert(xml.contains("""<block-definition s="main.twice %n"""") && xml.contains("""<block-definition s="main.main""""), xml)
    val meta = ProgrammingStateSnapScalaModel.of(raw.toBeExpression).metaInformation
    assertEquals(meta.variables("main.count").position, VariablePosition.StaticOf(it.evadid.vm.naming.BeEntityName.fromCodeString("main")))
    assertEquals(meta.functions("main.twice"), FunctionConfig(Map("n" -> it.evadid.vm.types.BeDataType.Int), Some(it.evadid.vm.types.BeDataType.Int)))
    assert(xml.contains("""<custom-block s="main.main">"""), "the green flag starts the class's main")
    val read = ProgrammingState.fromRaw(xml, SnapLanguage)
    val owner = program(read).startSequence.get.body.collectFirst { case owner: BeDefineClass => owner }.get
    assertEquals(owner.name.universalInterpretation(), "main")
    assertEquals(owner.methods.map(_.functionTypeInfo.displayName.universalInterpretation()).toSet, Set("twice", "main"))
    assert(program(read).startSequence.get.body.last match {
      case BeFunctionCall(BeCallTarget.StaticMethod(main), _) => main.functionTypeInfo.displayName.universalInterpretation() == "main"
      case _ => false
    }, program(read).toString)
    assertEquals(drawing(read), drawing(raw))
  }

  test("a class without members or one the program constructs stays a class, which Snap cannot show") {
    val empty = ProgrammingState.fromRaw("class Shape:\n    pass\n\nforward(10)", Python)
    assertEquals(empty.convertToLanguage(SnapLanguage).finalState, None)
    val constructed = ProgrammingState.fromRaw("class Tool:\n    @staticmethod\n    def size() -> int:\n        return 3\n\nt = Tool()\nforward(Tool.size())", Python)
    assertEquals(constructed.convertToLanguage(SnapLanguage).finalState, None)
  }

  test("unit tests call an entry class's static methods by their plain names, its main being the program") {
    val asModule = StaticClassModule.asModule(program(ProgrammingState.fromRaw(classText, Java)))
    assertEquals(EntryFunction.entryClass(asModule), None)
    assert(EntryFunction.of(asModule).nonEmpty)
    assert(asModule.startSequence.get.body.exists {
      case definition: BeDefineFunction => definition.functionTypeInfo.displayName.universalInterpretation() == "twice"
      case _ => false
    }, asModule.toString)
    assertEquals(ProgrammingStateBeExpression.of(asModule).turtleCommandExecutionInfo.completedCommands.flatMap(_.args), List(10.0))
  }

  test("a static field read through a list method keeps its meaning in a class") {
    val java = ProgrammingState.fromRaw("import java.util.ArrayList;\nimport java.util.List;\n\nclass Main {\n    static List<Integer> items = new ArrayList<>(List.of(1, 2));\n\n" +
      "    public static void main(String[] unusableArgs) {\n        items.add(3);\n        Turtle.forward(items.size());\n    }\n}", Java)
    assertEquals(drawing(java), List(3.0))
    assert(converted(java, Python).toString.contains("Main.items.append(3)"), converted(java, Python).toString)
  }
}

package it.evadid.vm.editing

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.BeProgram
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.code.usage.BeAssignVariable
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.structure.BeUmlDiagram
import it.evadid.vm.types.BeChildRole.ExpressionInSequence
import it.evadid.vm.types.BeDataType
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression
import munit.FunSuite

class BeProgramStructureSpec extends FunSuite {
  private def parse(source: String) = SourceParsing.parse(source, SourceLanguage.Python).parsed().program
  private val program = parse("x = 0\ndef f(a: int) -> int:\n    y = a\n    return y\nclass A:\n    v: int = 0\n    def m(self, b: int):\n        print(b)\nprint(x)\n")

  test("the diagram lists main, functions, globals and classes, and its function entries open their bodies") {
    val diagram = BeUmlDiagram(program)
    assertEquals(diagram.classes.map(_.name), Seq(BeUmlDiagram.programBox, "A"))
    assertEquals(diagram.classes.head.functions.map(_.label), Seq("+main()", "+f(a: int): int"))
    assertEquals(diagram.classes.head.attributes.map(_.label), Seq("+x: decimal"))
    assertEquals(diagram.classes(1).functions.map(_.label), Seq("+m(b: int)"))
    val entries = BeUmlDiagram.entries(program)
    assertEquals(entries.head._2, BeFocus.Main)
    entries.foreach((key, focus) => assertEquals(BeUmlDiagram.key(program, focus), Some(key)))
    val method = entries.collectFirst { case (key, focus) if key.className == "A" => focus }.get
    assertEquals(BeProgramStructure.knownVariables(program, method).map(_.name.spelling()), Seq("b", "x"))
    assertEquals(BeProgramStructure.knownVariables(program, entries(1)._2).map(_.name.spelling()), Seq("a", "y", "x"))
  }

  test("added classes, functions, methods and attributes survive Python and Java round trips") {
    val withClass = BeProgramStructure.addClass(program, "Robot").toOption.get
    assert(BeProgramStructure.addClass(withClass, "Robot").isLeft)
    assert(BeProgramStructure.addClass(withClass, "2bad").isLeft)
    val robot = BeUmlDiagram.classPath(withClass, "Robot").get
    val withAttribute = BeProgramStructure.addAttribute(withClass, robot, "speed", BeDataType.Int).toOption.get
    val parameter = BeDefineVariable(BeEntityName.fromCodeString("steps"), BeDataType.Int)
    val (withMethod, methodFocus) = BeProgramStructure.addFunction(withAttribute, Some(robot), "move", List(parameter), None).toOption.get
    val (edited, functionFocus) = BeProgramStructure.addFunction(withMethod, None, "twice", List(parameter), Some(BeDataType.Int)).toOption.get
    assert(BeProgramStructure.exists(edited, methodFocus) && BeProgramStructure.exists(edited, functionFocus))
    // Definitions go before the statements that may call them.
    val firstStatement = (0 until 10).find(index => BeProgramEditing.find(edited, BeFreeScripts.main / ExpressionInSequence(index))
      .exists(_.isInstanceOf[BeAssignVariable])).get
    assert(BeProgramStructure.definitions(edited).filter(_.name == "twice").forall(_.path.roles.last match {
      case ExpressionInSequence(index) => index < firstStatement
      case _ => false
    }))
    val labels = BeUmlDiagram(edited).classes.map(box => box.name -> (box.attributes.map(_.label) ++ box.functions.map(_.label))).toMap
    assertEquals(labels("Robot"), Seq("+speed: int", "+move(steps: int)"))
    assert(labels(BeUmlDiagram.programBox).contains("+twice(steps: int): int"))
    Seq(Python, Java).foreach { language =>
      val state = ProgrammingStateBeExpression.of(edited.fullProgram, Set.empty)
      val converted = state.convertToLanguage(language).finalState.get
      val back = BeProgram(converted.convertToLanguage(it.evadid.core.datastructures.language.AppLanguage.EvaLanguage)
        .finalState.get.asInstanceOf[ProgrammingStateBeExpression].expression)
      val again = BeUmlDiagram(back).classes.map(box => box.name -> (box.attributes.map(_.label) ++ box.functions.map(_.label))).toMap
      assertEquals(again("Robot"), labels("Robot"), language)
      assert(again(BeUmlDiagram.programBox).contains("+twice(steps: int): int"), (language, again))
    }
  }

  test("functions and methods are deleted from where they are defined") {
    val f = BeProgramStructure.definitions(program).find(_.name == "f").get
    val withoutFunction = BeProgramStructure.deleteFunction(program, f.path).toOption.get
    assertEquals(BeProgramStructure.definitions(withoutFunction).map(_.name), Seq("m"))
    val m = BeProgramStructure.definitions(withoutFunction).find(_.name == "m").get
    val withoutMethod = BeProgramStructure.deleteFunction(withoutFunction, m.path).toOption.get
    assertEquals(BeProgramStructure.definitions(withoutMethod), Nil)
    assertEquals(BeUmlDiagram(withoutMethod).classes.map(_.name), Seq(BeUmlDiagram.programBox, "A"))
  }

  test("a new variable starts with its type's default value") {
    val created = BeProgramStructure.newVariable(program, BeFocus.Main, "flag", BeDataType.Boolean).toOption.get
    assertEquals(created.target.variableType, BeDataType.Boolean)
    assertEquals(created.value, BeProgramStructure.defaultValue(BeDataType.Boolean))
    assert(BeProgramStructure.newVariable(program, BeFocus.Main, "x", BeDataType.Int).isLeft)
  }

  test("renaming a class renames its uses; deleting it removes its definition") {
    val used = parse("class A:\n    def m(self, b: int):\n        print(b)\na = A()\na.m(2)\n")
    val path = BeUmlDiagram.classPath(used, "A").get
    assert(BeProgramStructure.renameClass(used, path, "1x").isLeft)
    val renamed = BeProgramStructure.renameClass(used, path, "Robot").toOption.get
    assertEquals(BeUmlDiagram(renamed).classes.map(_.name), Seq(BeUmlDiagram.programBox, "Robot"))
    val python = ProgrammingStateBeExpression.of(renamed.fullProgram, Set.empty).convertToLanguage(Python).finalState.get.toString
    assert(python.contains("class Robot") && python.contains("Robot()") && !python.contains("A()"), python)
    val deleted = BeProgramStructure.deleteClass(renamed, BeUmlDiagram.classPath(renamed, "Robot").get).toOption.get
    assertEquals(BeUmlDiagram(deleted).classes.map(_.name), Seq(BeUmlDiagram.programBox))
  }

  test("renaming a class keeps variables and parameters that happen to share its name") {
    val shared = parse("class Box:\n    def m(self, Box: int):\n        print(Box)\nb = Box()\nb.m(1)\n")
    val renamed = BeProgramStructure.renameClass(shared, BeUmlDiagram.classPath(shared, "Box").get, "Crate").toOption.get
    assertEquals(BeUmlDiagram(renamed).classes.map(box => box.name -> box.functions.map(_.label)),
      Seq(BeUmlDiagram.programBox -> Seq("+main()"), "Crate" -> Seq("+m(Box: int)")))
    val python = ProgrammingStateBeExpression.of(renamed.fullProgram, Set.empty).convertToLanguage(Python).finalState.get.toString
    assert(python.contains("class Crate") && python.contains("Crate()") && python.contains("print(box)"), python)
  }

}

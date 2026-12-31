package it.evadid.vm.editing.tree

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.BeProgram
import it.evadid.vm.code.usage.BeAssignVariable
import it.evadid.vm.types.BeDataType
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.editing.text.StructureEdits.Refusal
import munit.FunSuite

class BeProgramStructureSpec extends FunSuite {
  private def parse(source: String) = BeProgram(ProgrammingState.fromRaw(source, Python).toBeExpression.expression)

  private val program = parse("x = 0\ndef f(a: int) -> int:\n    y = a\n    return y\nclass A:\n    v: int = 0\n    def m(self, b: int):\n        print(b)\nprint(x)\n")

  test("functions and methods are bodies to focus, and each body knows its variables") {
    val definitions = BeProgramStructure.definitions(program)
    assertEquals(definitions.map(_.name), Seq("f", "m"))
    definitions.foreach(definition => assertEquals(BeProgramStructure.focusOf(program, definition.path), Some(BeFocus.Function(definition.path))))
    val function = BeFocus.Function(definitions.head.path)
    val method = BeFocus.Function(definitions(1).path)
    assertEquals(BeProgramStructure.knownVariables(program, BeFocus.Main).map(_.name.spelling()), Seq("x"))
    assertEquals(BeProgramStructure.knownVariables(program, function).map(_.name.spelling()), Seq("a", "y", "x"))
    assertEquals(BeProgramStructure.knownVariables(program, method).map(_.name.spelling()), Seq("b", "x"))
    assert(BeProgramStructure.exists(program, method))
    assert(!BeProgramStructure.exists(parse("print(1)\n"), method))
  }

  test("a new variable starts with its type's default value") {
    val created = BeProgramStructure.newVariable(program, BeFocus.Main, "flag", BeDataType.Boolean).toOption.get
    assertEquals(created.target.variableType, BeDataType.Boolean)
    assertEquals(created.value, BeProgramStructure.defaultValue(BeDataType.Boolean))
    assertEquals(BeProgramStructure.newVariable(program, BeFocus.Main, "x", BeDataType.Int), Left(Refusal.Exists))
    assertEquals(BeProgramStructure.newVariable(program, BeFocus.Main, "2bad", BeDataType.Int), Left(Refusal.InvalidName))
    // The text editors' rule: letters beyond ASCII, no `$`; reserved words are kept apart when written.
    assert(BeProgramStructure.newVariable(program, BeFocus.Main, "größe", BeDataType.Int).isRight)
    assert(BeProgramStructure.newVariable(program, BeFocus.Main, "a$b", BeDataType.Int).isLeft)
    assert(BeProgramStructure.newVariable(program, BeFocus.Main, "class", BeDataType.Int).isRight)
  }

  test("an assignment set to another variable keeps its value where the variable can take it") {
    def assignments(at: BeNodePath): Seq[BeNodePath] = BeProgramEditing.find(program, at).toSeq.flatMap { node =>
      (if node.isInstanceOf[BeAssignVariable] then Seq(at) else Nil) ++
        BeProgramEditing.children(node).flatMap((role, _) => assignments(at / role))
    }

    val path = assignments(BeFreeScripts.main).head
    val flag = BeProgramStructure.newVariable(program, BeFocus.Main, "flag", BeDataType.Boolean).toOption.get.target
    val retargeted = BeProgramStructure.retarget(program, path, flag).toOption.get
    assertEquals(BeProgramEditing.find(retargeted, path), Some(BeAssignVariable(flag, BeProgramStructure.defaultValue(BeDataType.Boolean))))
  }
}

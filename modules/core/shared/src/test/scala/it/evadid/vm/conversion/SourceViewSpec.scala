package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateBeExpression, ProgrammingStateInternalRepresentation}
import it.evadid.vm.code.others.BeStartProgram
import munit.FunSuite

/** What editors read through [[ProgrammingStateConverter]]: texts as written, class diagrams, the entry function. */
class SourceViewSpec extends FunSuite {
  test("a text's view holds its declarations, unreadable parts and balance") {
    val java = ProgrammingStateConverter.source("class A {\n  int size;\n  void grow() { size = size + 1; }\n}", Java)
    assertEquals(java.declarations.classes.map(_.name), Vector("A"))
    assertEquals(java.declarations.classes.head.functions.map(_.name), Vector("grow"))
    assert(java.unreadable.isEmpty && java.balanced)
    val unfinished = ProgrammingStateConverter.source("def run():\n    go(\n", Python)
    assert(!unfinished.balanced)
    assertEquals(unfinished.declarations.functions.map(_.name), Vector("run"))
    intercept[ProgrammingConversionException](ProgrammingStateConverter.source("<project/>", SnapLanguage))
  }

  test("class diagrams of Java and Python states hold the states' classes") {
    val state = ProgrammingStateInternalRepresentation.fromRaw("class Box {\n    int size = 3;\n}\n\nclass Main {\n    public static void main(String[] args) {\n" +
      "        System.out.println(new Box().size);\n    }\n}", Java)
    assertEquals(ProgrammingStateConverter.umlDiagram(state).classes.map(_.name).sorted, Seq("Box", "Main"))
    assert(ProgrammingStateConverter.umlDiagram(state.toPythonState).classes.exists(_.name == "Box"))
  }

  test("the entry function is lowered for the block editor and raised again") {
    val program = ProgrammingState.fromRaw("def main():\n    x = 1\n    print(x)\n\nmain()\n", Python).toBeExpression.expression
      .asInstanceOf[BeStartProgram]
    val lowered = ProgrammingStateConverter.withoutEntryFunction(program)
    assertNotEquals(lowered, program)
    assertEquals(ProgrammingStateConverter.withEntryFunction(program, lowered), program)
  }
}

package it.evadid.vm.conversion

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.code.defining.BeDefineClass
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite
import it.evadid.core.datastructures.language.AppLanguage

/** Static class members in the shared tree: a class's own variables (`static` fields, Python class attributes no method
  * uses through `self`) and static methods, read and assigned as `Owner.name`, run by the interpreter and kept by Java and
  * Python.
  */
class StaticClassMembersSpec extends FunSuite {
  private def converted(state: ProgrammingState, language: ProgrammingLanguage): ProgrammingState = {
    val result = ProgrammingStateConverter.convertToLanguage(state.toBeExpression, language)
    result.toOption.getOrElse(fail(s"no $language state: ${result.messages}"))
  }

  private def drawn(state: ProgrammingState) = state.toBeExpression.turtleCommandExecutionInfo.completedCommands.map(_.args.head)

  private def classes(state: ProgrammingState) = state.toBeExpression.expression.subtree.collect { case owner: BeDefineClass => owner }

  private val java = ProgrammingState.fromRaw(
    """class Counter {
      |    static int start = 2;
      |    static int step = start + 1;
      |
      |    static int next() {
      |        start = start + step;
      |        return start;
      |    }
      |}
      |
      |class Main {
      |    public static void main(String[] args) {
      |        int start = 100;
      |        Turtle.forward(Counter.next());
      |        Turtle.forward(Counter.next());
      |        Turtle.forward(Counter.start + start);
      |    }
      |}
      |""".stripMargin, Java, KnownDependencies.libraries)

  test("a Java class's static fields are its own variables, initialized in order and changed by its static methods") {
    val counter = classes(java).find(_.name.universalInterpretation() == BeEntityName.fromCodeString("Counter").universalInterpretation())
      .getOrElse(fail("no class Counter"))
    assertEquals(counter.staticAttributes.map(_.name.universalInterpretation()), List("start", "step"))
    assertEquals(counter.attributes, Nil)
    // Counter.start is 2, then 5 and 8; main's own start is another variable.
    assertEquals(drawn(java), List(5.0, 8.0, 108.0))
  }

  test("static members survive Java -> Python -> Java; Python keeps them as class attributes and static methods") {
    val python = converted(java, Python).toString
    Seq("class Counter:", "    start: ClassVar[int] = 2", "    step: ClassVar[int] = start + 1", "from typing import ClassVar", "    @staticmethod", "Counter.start = Counter.start + Counter.step")
      .foreach(line => assert(python.contains(line), s"$line in\n$python"))
    // Python cannot show package-private members or a public class: they change with a warning and stay changed.
    val changed = writing.LanguageWriter.forLanguage(Python).get.prepared(AppLanguage.English)(java.toBeExpression).orThrow
    assertEquals(converted(converted(java, Python), Java).toString, converted(changed, Java).toString)
    assertEquals(drawn(converted(java, Python)), drawn(java))
    assertEquals(drawn(converted(converted(java, Python), Java)), drawn(java))
  }

  test("a Python class attribute used as Owner.name and never through self is static; one used through self stays an instance field") {
    val python = ProgrammingState.fromRaw(
      """from turtle import *
        |
        |class Settings:
        |    size: int = 10
        |    double: int = size * 2
        |
        |    @staticmethod
        |    def grow() -> int:
        |        Settings.size = Settings.size + 5
        |        return Settings.size
        |
        |class Box:
        |    width: float = 2
        |
        |    def __init__(self, width: float):
        |        self.width = width
        |
        |def main():
        |    forward(Settings.grow())
        |    forward(Settings.double)
        |
        |main()
        |""".stripMargin, Python, KnownDependencies.libraries)
    val byName = classes(python).map(owner => owner.name.universalInterpretation() -> owner).toMap
    assertEquals(byName("settings").staticAttributes.map(_.name.universalInterpretation()), List("size", "double"))
    assertEquals(byName("box").staticAttributes, Nil)
    assertEquals(byName("box").attributes.map(_.name.universalInterpretation()), List("width"))
    assertEquals(drawn(python), List(15.0, 20.0))
    val normalized = converted(python, Python).toString
    assertEquals(converted(converted(python, Java), Python).toString, normalized)
    assert(converted(python, Java).toString.contains("static int size = 10;"), converted(python, Java).toString)
  }
}

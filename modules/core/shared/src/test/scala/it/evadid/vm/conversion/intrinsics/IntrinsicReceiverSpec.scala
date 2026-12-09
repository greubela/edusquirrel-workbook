package it.evadid.vm.conversion.intrinsics

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

/** An intrinsic binds only where its receiver is the one it belongs to: the turtle library's `forward`, a list's `get`.
  * A program's own function of the same name, or the same method on another receiver, stays what it is.
  */
class IntrinsicReceiverSpec extends FunSuite {
  /** Each call the program makes, in order, by its written name, with the intrinsic it binds to. */
  private def calls(source: String, language: ProgrammingLanguage): Seq[(String, Option[BeIntrinsic])] =
    ProgrammingState.fromRaw(source, language, KnownDependencies.libraries).toBeExpression.expression.subtree.collect {
      case call: BeFunctionCall if !call.isOperator => call.funcDef.functionTypeInfo.displayName.universalInterpretation() -> call.funcDef.intrinsic
    }.toSeq

  test("Java: Turtle.forward is the turtle command, the program's own forward is not") {
    val bound = calls(
      """class Main {
        |    static void forward(double distance) { }
        |
        |    public static void main(String[] args) {
        |        Turtle.forward(10);
        |        Main.forward(20);
        |        forward(30);
        |    }
        |}""".stripMargin, Java).filter(_._1 == "forward")
    assertEquals(bound.map(_._2), Seq(Some(BeIntrinsic.Turtle), None, None), bound.toString)
  }

  test("Python: turtle.forward is the turtle command, a class's own forward is not") {
    val bound = calls(
      """import turtle
        |
        |class Walker:
        |    @staticmethod
        |    def forward(distance: float):
        |        pass
        |
        |turtle.forward(10)
        |Walker.forward(20)
        |""".stripMargin, Python).filter(_._1 == "forward")
    assertEquals(bound.map(_._2), Seq(Some(BeIntrinsic.Turtle), None), bound.toString)
  }

  test("Java: get on a list is the list operation, on the turtle class or on text it is not") {
    val bound = calls(
      """import java.util.ArrayList;
        |import java.util.List;
        |
        |class Main {
        |    public static void main(String[] args) {
        |        List<Integer> values = new ArrayList<>(List.of(1, 2));
        |        int first = values.get(0);
        |        Turtle.get();
        |        String text = "ab";
        |        text.get(0);
        |    }
        |}""".stripMargin, Java)
    assertEquals(bound.count(_._2.contains(BeIntrinsic.ListGet)), 1, bound.toString)
  }

  test("Python: append on a list is the list operation, on the turtle module or on text it is not") {
    val bound = calls(
      """import turtle
        |
        |values = [1, 2]
        |values.append(3)
        |turtle.append(4)
        |text = "ab"
        |text.append(5)
        |""".stripMargin, Python)
    assertEquals(bound.count(_._2.contains(BeIntrinsic.ListAppend)), 1, bound.toString)
  }

  test("Java: a class's own get stays its method, get on a list field is the list operation") {
    val gets = ProgrammingState.fromRaw(
      """import java.util.ArrayList;
        |import java.util.List;
        |
        |class MyClass {
        |    static List<Integer> myList = new ArrayList<>();
        |    static MyClass myClass = new MyClass();
        |
        |    public MyClass() {
        |    }
        |
        |    public String get() {
        |        return "something";
        |    }
        |
        |    public static void doStuff() {
        |        myList.get(0);
        |        myClass.get();
        |    }
        |}""".stripMargin, Java, KnownDependencies.libraries).toBeExpression.expression.subtree.collect {
      case call: BeFunctionCall if call.funcDef.functionTypeInfo.displayName.universalInterpretation() == "get" =>
        call.funcDef.intrinsic -> call.target.getClass.getSimpleName
    }.toSeq
    // myList.get(0) is the list intrinsic; myClass.get() calls the class's own instance method.
    assertEquals(gets, Seq[(Option[BeIntrinsic], String)](Some(BeIntrinsic.ListGet) -> "InstanceMethod", None -> "InstanceMethod"), gets.toString)
  }
}

package it.evadid.vm.conversion.binding

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.vm.code.tree.BeExpressionReference
import it.evadid.vm.code.usage.*
import it.evadid.vm.types.*
import munit.FunSuite

class JavaObjectConversionSpec extends FunSuite {
  val source =
    """class Counter {
      |    double value;
      |    Counter(double initial) { value = initial; }
      |    double read() { return this.value; }
      |    double next() { return read(); }
      |    static double zero() { return 0; }
      |}
      |class Main {
      |    public static void main(String[] args) {
      |        Counter counter = new Counter(3);
      |        counter.value = 7;
      |        double result = counter.next();
      |        double zero = Counter.zero();
      |    }
      |}
      |""".stripMargin

  test("Java constructors, implicit fields and implicit methods become neutral object expressions") {
    val original = ProgrammingState.fromRaw(source, Java).toBeExpression
    val normalized = original.toPythonState
    assert(normalized.toPythonCode.contains("self.value = initial"), normalized.toPythonCode)
    assert(normalized.toPythonCode.contains("return self.read()"), normalized.toPythonCode)
    assert(normalized.toPythonCode.contains("Counter(3.0)"), normalized.toPythonCode)
    assert(normalized.toPythonCode.contains("Counter.zero()"), normalized.toPythonCode)
    assertEquals(normalized.toJavaState.toPythonState, normalized)
    val targets = original.expression.recToTree(false, BeChildInfo(BeChildRole.NoRole, BeScope.GlobalScope())).values.collect {
      case BeExpressionReference(_, call: BeFunctionCall) => call.target
    }.toSeq
    assert(targets.exists(_.isInstanceOf[BeCallTarget.Constructor]))
    assert(targets.exists(_.isInstanceOf[BeCallTarget.InstanceMethod]))
    assert(targets.exists(_.isInstanceOf[BeCallTarget.StaticMethod]))
  }

  test("a local parameter shadows a field while explicit this still selects the field") {
    val code = "class Counter { double value; Counter(double value) { this.value = value; } double read() { return value; } }"
    val python = ProgrammingState.fromRaw(code, Java).toPythonCode
    assert(python.contains("self.value = value"), python)
    assert(python.contains("return self.value"), python)
  }

  test("Java keyword translation does not rewrite literals") {
    val code = "class Label { String text() { return \"true false null this new\"; } }"
    assert(ProgrammingState.fromRaw(code, Java).toPythonCode.contains("\"true false null this new\""))
  }
  test("ordinary instance methods convert, and array parameters become lists") {
    val instance = ProgrammingState.fromRaw("class Drawing { public void draw() { Turtle.forward(12); } }", Java)
    assert(ProgrammingStateConverter.convertToLanguage(instance, Python).toOption.nonEmpty)
    assert(ProgrammingStateConverter.convertToLanguage(instance, SnapLanguage).toOption.isEmpty)
    val withArray = ProgrammingState.fromRaw("class Drawing { public void main(String[] args) { Turtle.forward(12); } }", Java)
    assert(ProgrammingStateConverter.convertToLanguage(withArray, Python).toOption.exists(_.toPythonCode.contains("args: list[str]")))
    assert(ProgrammingStateConverter.convertToLanguage(withArray, SnapLanguage).toOption.isEmpty)
  }

}

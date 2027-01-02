package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.conversion.neutral.{NeutralFunctionKind, NeutralOperator, NeutralParameter, NeutralProgram}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.code.errors.BeExpressionUnsupported
import it.evadid.vm.state.ProgrammingState
import munit.FunSuite
import it.evadid.core.datastructures.language.AppLanguage

class ReadIntrinsicCallsSpec extends FunSuite {
  private def read(language: AppLanguage.ProgrammingLanguage, statements: S*) =
    ReadIntrinsicCalls(language).applyTo(NeutralProgram(statements))._1.statements

  private val (a, b) = (E.Name("a"), E.Name("b"))

  test("each language's spellings become the shared meaning, also nested in other calls") {
    assertEquals(read(Java, S.Evaluate(E.Call(Seq("print"), Seq(E.Call(Seq("Math", "pow"), Seq(a, b)))))),
      Seq(S.Evaluate(E.Call(Seq("print"), Seq(E.Binary(NeutralOperator.Power, E.Call(Seq("float"), Seq(a)), b))))))
    assertEquals(read(Java, S.Evaluate(E.Call(Seq("Math", "floor"), Seq(E.Binary(NeutralOperator.Divide, a, b))))),
      Seq(S.Evaluate(E.Binary(NeutralOperator.FloorDivide, a, b))))
    assertEquals(read(Java, S.Evaluate(E.Call(Seq("Integer", "parseInt"), Seq(a)))), Seq(S.Evaluate(E.Call(Seq("int"), Seq(a)))))
    assertEquals(read(Python, S.Evaluate(E.Call(Seq("math", "sqrt"), Seq(a)))), Seq(S.Evaluate(E.Call(Seq("math", "sqrt"), Seq(a)))))
    // Spellings belong to their language.
    assertEquals(read(Python, S.Evaluate(E.Call(Seq("Math", "pow"), Seq(a, b)))), Seq(S.Evaluate(E.Call(Seq("Math", "pow"), Seq(a, b)))))
  }

  test("a call of a built-in whose arguments fit none of its forms stays, a library's by its full name, and is reported in every language") {
    Seq(Java -> "class Main { public static void main(String[] args) { int a = Math.round(1.5, 2); } }" -> "Math.round(1.5, 2)",
      Python -> "from random import randint\nprint(randint(6))" -> "random.randint(6)",
      AppLanguage.ArduinoC -> "void setup() { int a = abs(1, 2); }\nvoid loop() { }" -> "abs(1, 2)").foreach { case ((language, source), kept) =>
      val unsupported = ProgrammingState.fromRaw(source, language).toBeExpression.expression.subtree.collect { case node: BeExpressionUnsupported => node }.toList
      assertEquals(unsupported.map(node => (node.originalSource, node.reason)), List((kept, UnsupportedReason.SharedArguments)), language)
    }
  }

  test("the program's own module-level definition of a name the neutral layer has is renamed with its uses") {
    // The parameter `print` hides the built-in only in its function, which the binder's scopes decide: it keeps its name.
    val own = S.FunctionDef("str", Seq(NeutralParameter("print", None)), None, Seq(S.Evaluate(E.Call(Seq("print"), Seq(E.Name("print"))))),
      NeutralFunctionKind.Function)
    Seq(Java, AppLanguage.SnapLanguage).foreach(language => assertEquals(read(language, own, S.Evaluate(E.Call(Seq("str"), Seq(a)))),
      Seq(own.copy(name = "str_"), S.Evaluate(E.Call(Seq("str_"), Seq(a))))))
    // A name the program already has is not taken: `str` beside the program's own `str_` becomes `str__`.
    assertEquals(read(Java, S.Assign("str", None, a), S.Assign("str_", None, b), S.Evaluate(E.Name("str"))),
      Seq(S.Assign("str__", None, a), S.Assign("str_", None, b), S.Evaluate(E.Name("str__"))))
    // A variable named like a constant stays the program's (`pi`, as the constant is `math.pi`).
    assertEquals(read(Python, S.Assign("pi", None, a), S.Evaluate(E.Name("pi"))), Seq(S.Assign("pi", None, a), S.Evaluate(E.Name("pi"))))
  }

  test("a definition of a name the language has itself stays as written and is reported, and so is the call of a variable") {
    def unsupported(language: AppLanguage.ProgrammingLanguage, source: String) =
      ProgrammingState.fromRaw(source, language).toBeExpression.expression.subtree.collect { case node: BeExpressionUnsupported => node.reason }.toList

    import UnsupportedReason.{CalledValue, NameTaken}
    Seq("def len(a):\n    return a", "len = 3", "def f(len):\n    return 1", "for len in range(3):\n    print(1)", "class len:\n    pass")
      .foreach(source => assertEquals(unsupported(Python, source), List(NameTaken("len")), source))
    Seq("date" -> "def fill(self):\n        self.date = 1", "print" -> "def print(self):\n        return 2").foreach((name, member) =>
      assertEquals(unsupported(Python, s"class Box:\n    $member"), List(NameTaken(name))))
    // The classes of errors and a caught error's variable, too.
    assertEquals(unsupported(Python, "class ValueError:\n    pass"), List(NameTaken("ValueError")))
    assertEquals(unsupported(Python, "try:\n    print(1)\nexcept ValueError as len:\n    print(2)"), List(NameTaken("len")))
    assertEquals(unsupported(Java, "class NullPointerException { }\nclass Main { public static void main(String[] args) { try { int a = 1; } catch (RuntimeException Math) { int b = 2; } } }"),
      List(NameTaken("NullPointerException"), NameTaken("Math")))
    assertEquals(unsupported(Java, "class List { }\nclass Main { public static void main(String[] args) { int Math = 3; } }"), List(NameTaken("List"), NameTaken("Math")))
    assertEquals(unsupported(AppLanguage.ArduinoC, "int delay = 3;\nvoid setup() { }\nvoid loop() { }"), List(NameTaken("delay")))
    assertEquals(unsupported(Python, "def f(g):\n    return g(2)"), List(CalledValue))
    Seq("a, len = 1, 2", "a = len = 3").foreach(source => assert(unsupported(Python, source).nonEmpty, source))
  }

  test("a variable named like a library's module hides none of its functions, and keeps its name") {
    val source = ProgrammingState.fromRaw("class Main {\n    static double wurzel(double math) { return Math.sqrt(math); }\n" +
      "    public static void main(String[] args) {\n        double random = Math.random();\n        double b = Math.random();\n        int turtle = 5;\n" +
      "        Turtle.forward(turtle + wurzel(random + b));\n    }\n}", Java, KnownDependencies.all.toSet)
    assertEquals(source.toBeExpression.expression.subtree.collect { case node: BeExpressionUnsupported => node.reason }.toList, Nil)
    assertEquals(source.toBeExpression.unknownDependency, None)
    val java = source.toJavaCode
    Seq("double random = Math.random();", "double math)", "Turtle.forward(turtle +").foreach(part => assert(java.contains(part), java))
    assert(source.toPythonCode.contains("random_: float = random.random()"), source.toPythonCode)
  }
}

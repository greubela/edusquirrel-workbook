package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.conversion.neutral.{NeutralFunctionKind, NeutralOperator, NeutralParameter, NeutralProgram}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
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

  test("a call of a built-in whose arguments fit none of its forms stays as written and is reported in every language") {
    Seq(Java -> "class Main { public static void main(String[] args) { int a = Math.round(1.5, 2); } }" -> "Math.round(1.5, 2)",
      Python -> "from random import randint\nprint(randint(6))" -> "randint(6)",
      AppLanguage.ArduinoC -> "void setup() { int a = abs(1, 2); }\nvoid loop() { }" -> "abs(1, 2)").foreach { case ((language, source), kept) =>
      val unsupported = ProgrammingState.fromRaw(source, language).toBeExpression.expression.subtree.collect { case node: BeExpressionUnsupported => node }.toList
      assertEquals(unsupported.map(node => (node.originalSource, node.reason)), List((kept, UnsupportedReason.SharedArguments)), language)
    }
  }

  test("the program's own module-level definition of a built-in's name is renamed with its uses, so the built-in's spellings stay the built-in's") {
    val own = S.FunctionDef("pow", Seq(NeutralParameter("print", None)), None, Seq(S.Evaluate(E.Call(Seq("print"), Seq(E.Name("print"))))),
      NeutralFunctionKind.Function)
    // The parameter `print` hides the built-in only in its function, which the binder's scopes decide: it keeps its name.
    assertEquals(read(Python, own, S.Evaluate(E.Call(Seq("pow"), Seq(a, b))), S.Evaluate(E.Call(Seq("math", "pow"), Seq(a, b)))),
      Seq(own.copy(name = "pow_"), S.Evaluate(E.Call(Seq("pow_"), Seq(a, b))),
        S.Evaluate(E.Binary(NeutralOperator.Power, E.Call(Seq("float"), Seq(a)), b))))
    assertEquals(read(Python, S.Evaluate(E.Call(Seq("pow"), Seq(a, b)))), Seq(S.Evaluate(E.Binary(NeutralOperator.Power, a, b))))
    // A name the program already has is not taken: `len` beside the program's own `len_` becomes `len__`.
    assertEquals(read(Python, S.Assign("len", None, a), S.Assign("len_", None, b), S.Evaluate(E.Name("len"))),
      Seq(S.Assign("len__", None, a), S.Assign("len_", None, b), S.Evaluate(E.Name("len__"))))
    // Console output's and the conversions' names are the built-in's in every language.
    val print = S.FunctionDef("print", Nil, None, Nil, NeutralFunctionKind.Function)
    assertEquals(read(Java, print, S.Evaluate(E.Call(Seq("print"), Nil))),
      Seq(print.copy(name = "print_"), S.Evaluate(E.Call(Seq("print_"), Nil))))
    val str = S.FunctionDef("str", Nil, None, Nil, NeutralFunctionKind.Function)
    assertEquals(read(AppLanguage.SnapLanguage, str), Seq(str.copy(name = "str_")))
    // A variable named like a constant stays the program's (`pi`, as the constant is `math.pi`).
    assertEquals(read(Python, S.Assign("pi", None, a), S.Evaluate(E.Name("pi"))), Seq(S.Assign("pi", None, a), S.Evaluate(E.Name("pi"))))
  }

  test("a class's method keeps a built-in's name and leaves the spelling the built-in, the class's own name is renamed") {
    val method = S.FunctionDef("pow", Seq(NeutralParameter("a", None), NeutralParameter("b", None)), None, Nil, NeutralFunctionKind.StaticMethod)
    val owner = S.ClassDef("math", Nil, Seq(method), "")
    assertEquals(read(Python, owner, S.Evaluate(E.Call(Seq("pow"), Seq(a, b)))),
      Seq(owner.copy(name = "math_"), S.Evaluate(E.Binary(NeutralOperator.Power, a, b))))
    assertEquals(read(Python, owner, S.Evaluate(E.Call(Seq("math", "pow"), Seq(a, b)))),
      Seq(owner.copy(name = "math_"), S.Evaluate(E.Call(Seq("math_", "pow"), Seq(a, b)))))
  }
}

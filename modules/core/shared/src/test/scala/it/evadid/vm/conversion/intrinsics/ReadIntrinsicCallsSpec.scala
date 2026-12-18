package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.conversion.neutral.{NeutralFunctionKind, NeutralOperator, NeutralParameter, NeutralProgram}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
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
    assertEquals(read(Python, S.Evaluate(E.Call(Seq("math", "sqrt"), Seq(a)))), Seq(S.Evaluate(E.Call(Seq("sqrt"), Seq(a)))))
    // Spellings belong to their language.
    assertEquals(read(Python, S.Evaluate(E.Call(Seq("Math", "pow"), Seq(a, b)))), Seq(S.Evaluate(E.Call(Seq("Math", "pow"), Seq(a, b)))))
  }

  test("the program's own definition shadows a spelling that names it") {
    val own = S.FunctionDef("pow", Nil, None, Nil, NeutralFunctionKind.Function)
    assertEquals(read(Python, own, S.Evaluate(E.Call(Seq("pow"), Seq(a, b)))), Seq(own, S.Evaluate(E.Call(Seq("pow"), Seq(a, b)))))
    assertEquals(read(Python, S.Evaluate(E.Call(Seq("pow"), Seq(a, b)))), Seq(S.Evaluate(E.Binary(NeutralOperator.Power, a, b))))
  }

  test("a class's method of a spelling's name leaves the spelling the built-in, the class's own name shadows it") {
    val method = S.FunctionDef("pow", Seq(NeutralParameter("a", None), NeutralParameter("b", None)), None, Nil, NeutralFunctionKind.StaticMethod)
    val owner = S.ClassDef("math", Nil, Seq(method), "")
    assertEquals(read(Python, owner, S.Evaluate(E.Call(Seq("pow"), Seq(a, b)))), Seq(owner, S.Evaluate(E.Binary(NeutralOperator.Power, a, b))))
    assertEquals(read(Python, owner, S.Evaluate(E.Call(Seq("math", "pow"), Seq(a, b)))), Seq(owner, S.Evaluate(E.Call(Seq("math", "pow"), Seq(a, b)))))
  }
}

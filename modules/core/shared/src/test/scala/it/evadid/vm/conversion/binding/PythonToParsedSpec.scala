package it.evadid.vm.conversion.binding

import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.vm.state.ProgramFixtures.{drawing, python}

import it.evadid.vm.conversion.neutral.{NeutralFunctionKind, NeutralParameter, NeutralStatement, NeutralTree, NeutralType}
import it.evadid.vm.conversion.neutral.NeutralOperator
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.conversion.Pipelines
import it.evadid.vm.conversion.pythoncode.PythonFrontend
import munit.FunSuite
import it.evadid.core.datastructures.language.AppLanguage

class PythonToParsedSpec extends FunSuite {
  /** The statements read from `source`, without the origins of definitions, unsupported parts and simple statements
    * (loops written as such keep theirs).
    */
  private def parse(source: String): Seq[NeutralStatement] =
    Pipelines.python.toNeutral(PythonFrontend.single(source)).orThrow.statements.map(unlocated)

  private def unlocated(statement: NeutralStatement): NeutralStatement = NeutralTree.withBodies(statement match {
    case function: S.FunctionDef => function.copy(origin = None)
    case unsupported: S.Unsupported => unsupported.copy(origin = None)
    case value: S.Declare => value.copy(origin = None)
    case value: S.Assign => value.copy(origin = None)
    case value: S.AssignMember => value.copy(origin = None)
    case value: S.AssignIndex => value.copy(origin = None)
    case value: S.If => value.copy(origin = None)
    case value: S.Repeat => value.copy(origin = None)
    case value: S.For => value.copy(origin = None)
    case value: S.Return => value.copy(origin = None)
    case value: S.Evaluate => value.copy(origin = None)
    case value: S.Comment => value.copy(origin = None)
    case other => other
  })(_.map(unlocated))

  test("simple statements, comments and declarations map to neutral statements") {
    assertEquals(parse("pass\n# note\nx: float\ny: bool = True\nz = None\nx += 2\nself_less.value = 3\n"), Seq(
      S.Pass,
      S.Comment("note"),
      S.Declare("x", Some(NeutralType.Numeric)),
      S.Assign("y", Some(NeutralType.Boolean), E.Literal("True")),
      S.Assign("z", None, E.NoneValue),
      S.Assign("x", None, E.Binary(NeutralOperator.Plus, E.Name("x"), E.Literal("2"))),
      S.AssignMember(E.Name("self_less"), "value", E.Literal("3"))))
  }

  // Read twice at each depth, these would take 2^30 steps.
  test("calls nested deeply in each other are read once each") {
    def nested(innermost: E, outer: E => E) = Seq(S.Evaluate(Iterator.iterate(innermost)(outer).drop(30).next()))

    assertEquals(parse("f(" * 30 + "1" + ")" * 30 + "\n"), nested(E.Literal("1"), inner => E.Call(Seq("f"), Seq(inner))))
  }

  test("bridge and library imports are dropped while other imports remain visible as unsupported") {
    assertEquals(parse("import turtle\nfrom typing import Any\nfrom datetime import date\nimport math\nfrom random import random\n"), Seq.empty)
    assertEquals(parse("import os\n"), Seq(S.Unsupported("import os", UnsupportedReason.Imports, unparsable = false)))
  }

  private def drawn(code: String): List[Double] =
    drawing(python(code)).map(_.args.head)

  test("range loops repeat, count with steps like Python or are reported") {
    assertEquals(parse("for _ in range(3):\n    pass\n"), Seq(S.Repeat(E.Literal("3"), Seq(S.Pass))))
    assertEquals(drawn("from turtle import *\nfor i in range(4):\n    forward(i)\n"), List(0.0, 1.0, 2.0, 3.0))
    assertEquals(drawn("from turtle import *\nn = 3\nfor i in range(1, n + 1):\n    forward(i)\n"), List(1.0, 2.0, 3.0))
    assertEquals(drawn("from turtle import *\nfor i in range(0, 7, 3):\n    forward(i)\n"), List(0.0, 3.0, 6.0))
    assertEquals(drawn("from turtle import *\nfor i in range(5, 0, -2):\n    forward(i)\n"), List(5.0, 3.0, 1.0))
    assertEquals(drawn("from turtle import *\nfor i in range(5, 1):\n    forward(i)\n"), Nil)
    parse("for item in items:\n    pass\n") match {
      case Seq(S.ForEach("item", E.Name("items"), Seq(S.Pass), Some(_))) => ()
      case other => fail(s"a loop over a collection, not $other")
    }
    parse("for i in range(0, 4, 0):\n    pass\n") match {
      case Seq(S.Unsupported(_, reason, false, _, _)) => assertEquals(reason, UnsupportedReason.RangeStep)
      case other => fail(s"Unexpected $other")
    }
    parse("from turtle import *\nfor i in range(3):\n    i = 1\n    forward(i)\n") match {
      case Seq(S.Unsupported(_, reason, false, _, _)) => assertEquals(reason, UnsupportedReason.LoopCounterAssigned("i"))
      case other => fail(s"Unexpected $other")
    }
    // Rebinding an unread counter does not change how often range(...) iterates: nested loops may reuse `_`.
    assertEquals(drawn("from turtle import *\nfor _ in range(2):\n    for _ in range(3):\n        forward(5)\n"), List.fill(6)(5.0))
  }

  test("control flow and returns keep their bodies") {
    val read = parse("while x < 3:\n    x = x + 1\nif x:\n    return\nelse:\n    return x\n")
    assertEquals(read.collect { case loop: S.While => loop.origin.map(_.span.startLine) }, Seq(Some(1)), "the loop keeps where it was written")
    assertEquals(read.map { case loop: S.While => loop.copy(origin = None); case other => other }, Seq(
      S.While(E.Binary(NeutralOperator.Less, E.Name("x"), E.Literal("3")), Seq(S.Assign("x", None, E.Binary(NeutralOperator.Plus, E.Name("x"), E.Literal("1"))))),
      S.If(E.Name("x"), Seq(S.Return(None)), Seq(S.Return(Some(E.Name("x")))))))
  }

  test("functions keep typed parameters while decorated or async functions are unsupported") {
    assertEquals(parse("def area(w: float, h: int) -> float:\n    return w * h\n"), Seq(S.FunctionDef("area",
      Seq(NeutralParameter("w", Some(NeutralType.Numeric)), NeutralParameter("h", Some(NeutralType.Integer))), Some(NeutralType.Numeric),
      Seq(S.Return(Some(E.Binary(NeutralOperator.Times, E.Name("w"), E.Name("h"))))), NeutralFunctionKind.Function)))
    parse("@cache\ndef area():\n    return 1\n") match {
      case Seq(S.Unsupported(_, reason, false, _, _)) => assertEquals(reason, UnsupportedReason.FunctionDecorators)
      case other => fail(s"Unexpected $other")
    }
  }

  test("type hints map named, union and unknown types") {
    val hints = parse("a: str\nb: None\nc: int | str\nd: date\ne: Turtle\nf: Any\ng: Number\nh: void\n").collect {
      case S.Declare(_, Some(hint), _, _) => hint
    }
    assertEquals(hints, Seq(NeutralType.Text, NeutralType.Unit, NeutralType.Union(Seq(NeutralType.Integer, NeutralType.Text)),
      NeutralType.Date, NeutralType.Named("Turtle"), NeutralType.AnyValue, NeutralType.Numeric, NeutralType.Unit))
  }

  test("expressions map calls, method calls, members and unsupported forms") {
    val evaluated = parse("import turtle\nturtle.forward(10)\nwalker.legs.move(1)\nmake()(2)\nnot ready\npoint.x\nitems[0]\n[1, 2]\nlambda v: v\n").collect {
      case S.Evaluate(expression, _) => expression
    }
    assertEquals(evaluated.take(2), Seq(E.Call(Seq("turtle", "forward"), Seq(E.Literal("10"))),
      E.Call(Seq("walker", "legs", "move"), Seq(E.Literal("1")))))
    assert(evaluated.contains(E.Unary(NeutralOperator.Not, E.Name("ready"))), evaluated)
    assert(evaluated.contains(E.Member(E.Name("point"), "x")) || evaluated.contains(E.Name("point.x")) ||
      evaluated.exists { case E.Member(_, "x") => true; case _ => false }, evaluated)
    assert(evaluated.exists { case E.Unsupported(_, _, _) => true; case _ => false }, evaluated)
  }

  test("subscript assignments replace list items and finally is unsupported") {
    parse("items[0] = 1\n") match {
      case Seq(S.AssignIndex(E.Name("items"), E.Literal("0"), E.Literal("1"), true, _)) => ()
      case other => fail(s"Unexpected $other")
    }
    parse("try:\n    x = 1\nfinally:\n    pass\n") match {
      case Seq(S.Unsupported(_, reason, _, _, _)) => assertEquals(reason, UnsupportedReason.Construct("finally"))
      case other => fail(s"Unexpected $other")
    }
  }

  test("unreadable source keeps the statement and explains common mistakes") {
    val reasons = Seq("if x\n    pass\n", "while x\n    pass\n").map(source => parse(source).collectFirst {
      case S.Unsupported(_, reason, _, _, _) => reason
    })
    assertEquals(reasons.head, Some(UnsupportedReason.ColonMissing("if")))
    assertEquals(reasons(1), Some(UnsupportedReason.ColonMissing("while")))
    assertEquals(parse("global count, size\n"), Seq(S.Global(Seq("count", "size"))))
    assertEquals(parse("   "), Seq.empty)
  }

  test("classes become fields and methods, and unsupported class shapes are reported") {
    val Seq(S.ClassDef("Box", fields, methods, _, _, _, None, _)) = parse(
      """class Box:
        |    count = 0
        |    def __init__(self, size: float):
        |        self.size = size
        |        if size > 1:
        |            self.big = True
        |    def grow(self):
        |        self.size = self.size + 1
        |    @staticmethod
        |    def unit():
        |        return 1
        |""".stripMargin): @unchecked
    assertEquals(fields.map(_.name), Seq("count", "size", "big", "size"))
    assertEquals(fields.head.initial, Some(E.Literal("0")))
    assertEquals(fields(1).assigned, Some(E.Name("size") -> Seq(NeutralParameter("size", Some(NeutralType.Numeric)))))
    assertEquals(methods.map(m => m.name -> m.kind), Seq("__init__" -> NeutralFunctionKind.Constructor,
      "grow" -> NeutralFunctionKind.Method, "unit" -> NeutralFunctionKind.StaticMethod))
    assertEquals(methods(1).parameters, Seq.empty)
    parse("class Child(Base, Other):\n    pass\n") match {
      case Seq(S.Unsupported(_, UnsupportedReason.OneSuperclass, false, _, _)) => ()
      case other => fail(s"Unexpected $other")
    }
    parse("class Box:\n    print(1)\n") match {
      case Seq(S.Unsupported(_, UnsupportedReason.PythonClassBody, false, _, _)) => ()
      case other => fail(s"Unexpected $other")
    }
    assert(parse("class Box:\n    def __init__(size):\n        pass\n").exists(_.isInstanceOf[S.Unsupported]))
  }

  test("subscripts read items; chained calls and walrus expressions stay explicit") {
    val evaluated = parse("from turtle import *\nforward(items[0])\nmake().draw(1)\nprint((n := 3))\nwalker.legs[0].move()\n").collect { case S.Evaluate(e, _) => e }
    evaluated.head match {
      case E.Call(Seq("turtle", "forward"), Seq(E.Index(E.Name("items"), E.Literal("0"), _, true))) => ()
      case other => fail(s"Unexpected $other")
    }
    assert(evaluated.exists {
      case E.MethodCall(E.Call(Seq("make"), Nil), "draw", Seq(E.Literal("1"))) => true
      case E.MethodCall(_, "draw", _) => true
      case _ => false
    }, evaluated)
    assert(evaluated.exists(_.toString.contains("n := 3")), evaluated)
  }

  test("type hints accept common spellings from other languages") {
    val hints = parse("a: boolean\nb: string\nc: any\nd: double\ne: unit\nf: datetime\n").collect { case S.Declare(_, Some(hint), _, _) => hint }
    assertEquals(hints, Seq(NeutralType.Boolean, NeutralType.Text, NeutralType.AnyValue, NeutralType.Numeric, NeutralType.Unit, NeutralType.Date))
  }

  test("instance fields assigned inside loops of a constructor are collected") {
    val Seq(S.ClassDef(_, fields, _, _, _, _, _, _)) = parse(
      "class Walker:\n    def __init__(self):\n        while False:\n            self.a = 1\n        for i in range(2):\n            self.b = i\n        self.pos.x = 3\n").take(1): @unchecked
    assertEquals(fields.map(_.name), Seq("a", "b"))
    assertEquals(parse("self.pos.x = 3\n"), Seq(S.AssignMember(E.Member(E.Self, "pos"), "x", E.Literal("3"))))
  }
}

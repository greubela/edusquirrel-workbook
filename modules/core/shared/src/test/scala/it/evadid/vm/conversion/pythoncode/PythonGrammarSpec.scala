package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.conversion.layer.SyntaxShape
import munit.FunSuite

class PythonGrammarSpec extends FunSuite {
  private def module(source: String): PythonModule[?] = PythonProgramParser.parseModule(PythonFrontend.module, source)

  /** The tree without positions, e.g. `PythonBinary(PythonName(a) Plus PythonName(b))`. */

  /** The statements of a source without comments. */
  private def statements(source: String): Vector[PythonStatement[?]] = module(source).statements.filterNot(_.isInstanceOf[PythonComment[?]])

  /** The single statement of a readable source; an expression statement is its expression. */
  private def statement(source: String): PythonAstElement[?] = {
    val parsed = statements(source)
    assert(!module(source).subtree.exists(_.isInstanceOf[PythonUnparsable[?]]), clue = source)
    assertEquals(parsed.size, 1, clue = source)
    parsed.head match {
      case PythonExpressionStatement(_, expression) => expression
      case other => other
    }
  }

  private def value(source: String): PythonExpression[?] = statement(source) match {
    case PythonAssignment(_, _, _, Some(assigned)) => assigned
    case other => fail(s"not an assignment: $other")
  }

  /** Every node lies within its parent and the source. */
  private def assertSpans(source: String): Unit = {
    val root = module(source)
    assertEquals((root.span.start, root.span.end), (0, source.length), clue = source)

    def visit(node: PythonAstElement[?]): Unit = node.children.collect { case child: PythonAstElement[?] => child }.foreach { child =>
      assert(child.span.start >= node.span.start && child.span.end <= node.span.end, clue = (source, node, child))
      assert(child.span.start < child.span.end, clue = (source, child))
      visit(child)
    }

    visit(root)
  }

  test("literals keep their spelling and a typed kind") {
    assertEquals(SyntaxShape.of(value("value = None")), "PythonLiteral(NoneValue None)")
    for (source, kind) <- Seq("True" -> PythonLiteralKind.Boolean, "False" -> PythonLiteralKind.Boolean, "None" -> PythonLiteralKind.NoneValue,
      "12" -> PythonLiteralKind.Integer, "0x1F" -> PythonLiteralKind.HexInteger, "0o17" -> PythonLiteralKind.OctalInteger,
      "0b101" -> PythonLiteralKind.BinaryInteger, "1.5e3" -> PythonLiteralKind.Float, "'Ada'" -> PythonLiteralKind.Text) do
      statement(source) match {
        case PythonLiteral(_, found, raw) => assertEquals((found, raw), (kind, source))
        case other => fail(s"$source: $other")
      }
    for name <- Seq("TrueValue", "FalseValue", "NoneValue") do assertEquals(SyntaxShape.of(statement(name)), s"PythonName($name)")
  }

  test("lists, tuples, sets and dicts are displays of their items") {
    assertEquals(SyntaxShape.of(value("values = [1, 2, int('3')]")),
      "PythonList([PythonLiteral(Integer 1) PythonLiteral(Integer 2) PythonCall(PythonName(int) [PythonLiteral(Text '3')])])")
    assertEquals(SyntaxShape.of(value("point = (1, 2)")), "PythonTuple([PythonLiteral(Integer 1) PythonLiteral(Integer 2)])")
    assertEquals(SyntaxShape.of(value("unique = {1, 2}")), "PythonSet([PythonLiteral(Integer 1) PythonLiteral(Integer 2)])")
    assertEquals(SyntaxShape.of(value("ages = {'ada': 36}")), "PythonDict([(PythonLiteral(Text 'ada') PythonLiteral(Integer 36))] [])")
    assertEquals(SyntaxShape.of(value("empty = {}")), "PythonDict([] [])")
    assertEquals(value("grid = [[1, 2], [3, 4]]").asInstanceOf[PythonList[?]].items.map(_.asInstanceOf[PythonList[?]].items.size), Vector(2, 2))
    assertEquals(SyntaxShape.of(statement("return a, b")), "PythonReturn(Some(PythonTuple([PythonName(a) PythonName(b)])))")
  }

  test("calls, attributes and subscripts chain in source order") {
    val call = statement("print('hello', len(items), 1 + 2)").asInstanceOf[PythonCall[?]]
    assertEquals(SyntaxShape.of(call.callee), "PythonName(print)")
    assertEquals(call.arguments.map(_.getClass.getSimpleName), Vector("PythonLiteral", "PythonCall", "PythonBinary"))
    assertEquals(SyntaxShape.of(statement("items[0][1]")),
      "PythonSubscript(PythonSubscript(PythonName(items) [PythonLiteral(Integer 0)]) [PythonLiteral(Integer 1)])")
    assertEquals(SyntaxShape.of(statement("obj.method(1).field")),
      "PythonAttribute(PythonCall(PythonAttribute(PythonName(obj) method) [PythonLiteral(Integer 1)]) field)")
    assertEquals(SyntaxShape.of(statement("func()(x)")), "PythonCall(PythonCall(PythonName(func) []) [PythonName(x)])")
    assertEquals(SyntaxShape.of(statement("matrix[i, j]")), "PythonSubscript(PythonName(matrix) [PythonName(i) PythonName(j)])")
    assertEquals(SyntaxShape.of(statement("turtle.forward(100)")),
      "PythonCall(PythonAttribute(PythonName(turtle) forward) [PythonLiteral(Integer 100)])")
    assertEquals(SyntaxShape.of(statement("print(1, file=sys.stderr)")),
      "PythonCall(PythonName(print) [PythonLiteral(Integer 1) PythonKeywordArgument(file PythonAttribute(PythonName(sys) stderr))])")
  }

  test("parentheses are read as written, for the Normalized patterns to report those left out; a comma makes a tuple") {
    assertEquals(SyntaxShape.of(statement("(f(1))")), "PythonParenthesized(PythonCall(PythonName(f) [PythonLiteral(Integer 1)]))")
    for source <- Seq("(f(1),)", "(f(1), g(2))", "((f(1)), g(2),)") do assert(statement(source).isInstanceOf[PythonTuple[?]], clue = source)
    assertEquals(SyntaxShape.of(statement("(f(1)+g(2))*3")),
      "PythonBinary(PythonParenthesized(PythonBinary(PythonCall(PythonName(f) [PythonLiteral(Integer 1)]) Plus PythonCall(PythonName(g) [PythonLiteral(Integer 2)]))) " +
        "Times PythonLiteral(Integer 3))")
  }

  test("operators are enumerations; chained comparisons keep their chain") {
    assertEquals(SyntaxShape.of(statement("not a or -b ** 2")),
      "PythonBinary(PythonUnary(Not PythonName(a)) Or PythonUnary(Negate PythonBinary(PythonName(b) Power PythonLiteral(Integer 2))))")
    assertEquals(SyntaxShape.of(statement("a < b <= c")), "PythonComparison(PythonName(a) [(Less PythonName(b)) (LessEqual PythonName(c))])")
    assertEquals(SyntaxShape.of(statement("x is not None")), "PythonBinary(PythonName(x) IsNot PythonLiteral(NoneValue None))")
    assertEquals(SyntaxShape.of(statement("x not in xs")), "PythonBinary(PythonName(x) NotIn PythonName(xs))")
    assertEquals(SyntaxShape.of(statement("a // b % c @ d")),
      "PythonBinary(PythonBinary(PythonBinary(PythonName(a) FloorDivide PythonName(b)) Remainder PythonName(c)) MatrixTimes PythonName(d))")
  }

  test("assignments: targets, type hints, declarations and augmented operators") {
    assertEquals(SyntaxShape.of(statement("total += 1")), "PythonAugmentedAssignment(PythonName(total) Plus PythonLiteral(Integer 1))")
    assertEquals(SyntaxShape.of(statement("bucket.count //= 2")),
      "PythonAugmentedAssignment(PythonAttribute(PythonName(bucket) count) FloorDivide PythonLiteral(Integer 2))")
    assertEquals(SyntaxShape.of(statement("x: float")), "PythonAssignment(PythonName(x) Some(Float) None)")
    assertEquals(SyntaxShape.of(statement("size: int|None = 3")), "PythonAssignment(PythonName(size) Some(Union(Integer NoneType)) Some(PythonLiteral(Integer 3)))")
    assertEquals(SyntaxShape.of(statement("self.items[0] = v")),
      "PythonAssignment(PythonSubscript(PythonAttribute(PythonName(self) items) [PythonLiteral(Integer 0)]) None Some(PythonName(v)))")
    assertEquals(statement("count: ClassVar[list[str]] = []").asInstanceOf[PythonAssignment[?]].typeHint.map(_.spelling), Some("ClassVar[list[str]]"))
    assertEquals(statement("ages: dict[str, int] = {}").asInstanceOf[PythonAssignment[?]].typeHint.map(_.spelling), Some("dict[str, int]"))
  }

  test("functions keep typed parameters, defaults, decorators and return types") {
    val function = statement("def draw(length: float, count, enabled: bool = True, size: int = 3) -> None:\n    return").asInstanceOf[PythonFunctionDef[?]]
    assertEquals(function.name, "draw")
    assertEquals(function.parameters.map(_.name), Vector("length", "count", "enabled", "size"))
    assertEquals(function.parameters.map(_.typeHint.map(_.spelling)), Vector(Some("float"), None, Some("bool"), Some("int")))
    assertEquals(function.parameters.flatMap(_.default).map(SyntaxShape.of), Vector("PythonLiteral(Boolean True)", "PythonLiteral(Integer 3)"))
    assertEquals(function.returnType, Some(PythonTypeHint.Builtin.NoneType))
    assertEquals(SyntaxShape.of(function.body.statements), "[PythonReturn(None)]")
    assertEquals(statement("def main() -> None:\n    pass").asInstanceOf[PythonFunctionDef[?]].parameters, Vector.empty)
    val source = "class Box:\n    @staticmethod\n    def unit():\n        return 1\n"
    val method = statement(source).asInstanceOf[PythonClassDef[?]].members.head.asInstanceOf[PythonFunctionDef[?]]
    assertEquals(method.decorators, Vector("staticmethod"))
    assertEquals(method.span.text(source), "@staticmethod\n    def unit():\n        return 1")
  }

  test("control structures: elif, loops with break and continue, try") {
    val code = "while running:\n    continue\n    break\n"
    assertEquals(SyntaxShape.of(statement(code)), "PythonWhile(PythonName(running) PythonBlock([PythonContinue() PythonBreak()]) None)")
    assertEquals(statements(code + "after = 1\n").map(_.getClass.getSimpleName), Vector("PythonWhile", "PythonAssignment"))
    val decision = statement("if a:\n    x()\nelif b:\n    y()\nelse:\n    z()\n").asInstanceOf[PythonIf[?]]
    val Some(PythonBlock(_, Vector(nested: PythonIf[?]))) = decision.elseBlock: @unchecked
    assertEquals(SyntaxShape.of(nested.condition), "PythonName(b)")
    assert(nested.elseBlock.nonEmpty)
    assertEquals(SyntaxShape.of(statement("for i in range(3): forward(i)")),
      "PythonFor(PythonName(i) PythonCall(PythonName(range) [PythonLiteral(Integer 3)]) " +
        "PythonBlock([PythonExpressionStatement(PythonCall(PythonName(forward) [PythonName(i)]))]) None false)")
    val attempt = statement("try:\n    go()\nexcept ValueError as error:\n    pass\nfinally:\n    stop()\n").asInstanceOf[PythonTry[?]]
    assertEquals(attempt.handlers.map(handler => (handler.exception.map(SyntaxShape.of), handler.name)), Vector((Some("PythonName(ValueError)"), Some("error"))))
    assert(attempt.finallyBlock.nonEmpty)
    assertEquals(SyntaxShape.of(statement("global count, size")), "PythonGlobal([count size])")
    assertEquals(SyntaxShape.of(statement("import math")), "PythonImport(math None [])")
    assertEquals(SyntaxShape.of(statement("from typing import Any, ClassVar")), "PythonImportFrom(typing [Any ClassVar] false 0 [])")
  }

  test("any text is read: unreadable lines stay in the tree with their positions, valid Python as its own nodes") {
    val source = "x = 1\nif x\n    y = 2\nwith open(f) as file:\n    go()\nz = a if b else c\nlambda v: v\n"
    val parsed = module(source).statements
    assertEquals(parsed.map(_.getClass.getSimpleName),
      Vector("PythonAssignment", "PythonUnparsable", "PythonUnparsable", "PythonWith", "PythonAssignment", "PythonExpressionStatement"))
    assertEquals(parsed(1).asInstanceOf[PythonUnparsable[?]].reason, UnsupportedReason.ColonMissing("if"))
    assertEquals(parsed(3).span.text(source), "with open(f) as file:\n    go()")
    val conditional = parsed(4).asInstanceOf[PythonAssignment[?]].value.get.asInstanceOf[PythonConditional[?]]
    assertEquals((conditional.span.text(source), conditional.span.startLine), ("a if b else c", 6))
    assert(parsed(5).asInstanceOf[PythonExpressionStatement[?]].expression.isInstanceOf[PythonLambda[?]])
    assertEquals(parsed(5).span.text(source), "lambda v: v")
    // A line indented at no open block's level is one unreadable line of the innermost block; the rest stays readable.
    val misindented = "class A:\n    def m(self):\n        a()\n      b()\n   c()\n        d()\n    def n(self):\n        e()\n"
    val owner = module(misindented).statements.head.asInstanceOf[PythonClassDef[?]]
    assertEquals(owner.members.map(_.getClass.getSimpleName), Vector("PythonFunctionDef", "PythonFunctionDef"))
    assertEquals(owner.subtree.collect { case node: PythonUnparsable[?] => node.span.text(misindented).trim }.toVector, Vector("b()", "c()"))
  }

  test("the tree holds Python without a shared form as written") {
    val source = "@lru_cache(None)\ndef f(a, /, *args, b: Optional[int] = None, **kwargs) -> list[int]:\n    return [x * 2 for x in args if x]\n" +
      "match command:\n    case Point(x=0) as p if p:\n        pass\n    case _:\n        pass\n" +
      "a = b = 1\nfirst, *rest = items\nassert ok, 'message'\nimport numpy as np, os\nfrom . import tools\n" +
      "part = xs[1:2]\nmerged = {**defaults, 'k': 1}\nname = f'{first}'\nz = 2j\ntype Pair = tuple[int, int]\n"
    val statements = module(source).statements
    assert(!statements.exists(_.isInstanceOf[PythonUnparsable[?]]), statements.collect { case node: PythonUnparsable[?] => node.span.text(source) }.toString)
    val f = statements.head.asInstanceOf[PythonFunctionDef[?]]
    assertEquals(f.decorators, Vector("lru_cache(None)"))
    assertEquals(f.parameters.map(_.kind), Vector(PythonParameterKind.Plain, PythonParameterKind.PositionalOnlyMarker,
      PythonParameterKind.VariablePositional, PythonParameterKind.Plain, PythonParameterKind.VariableKeyword))
    assertEquals(f.parameters(3).typeHint, Some(PythonTypeHint.Other("Optional[int]")))
    assertEquals(f.returnType, Some(PythonTypeHint.ListOf(PythonTypeHint.Builtin.Integer)))
    assert(f.body.subtree.exists(_.isInstanceOf[PythonComprehension[?]]))
    val PythonMatch(_, _, Vector(first, second)) = statements(1): @unchecked
    assertEquals((first.alias, first.guard.nonEmpty, second.pattern), (Some("p"), true, PythonName(second.pattern.origin, "_")))
    assert(statements(2).isInstanceOf[PythonChainedAssignment[?]])
    assert(statements(3).asInstanceOf[PythonAssignment[?]].target.isInstanceOf[PythonTuple[?]])
    assert(statements(4).isInstanceOf[PythonAssert[?]])
    assertEquals(statements(5), PythonImport(statements(5).origin, "numpy", Some("np"), Vector("os" -> None)))
    assertEquals(statements(6).asInstanceOf[PythonImportFrom[?]].level, 1)
    val nodes = statements.flatMap(_.subtree).toVector
    assert(nodes.exists(_.isInstanceOf[PythonSlice[?]]))
    assert(nodes.exists { case dict: PythonDict[?] => dict.unpacked.size == 1; case _ => false })
    assert(nodes.exists { case PythonFormattedText(_, Vector(Right(PythonName(_, "first")))) => true; case _ => false })
    assert(nodes.exists { case PythonLiteral(_, PythonLiteralKind.Imaginary, "2j") => true; case _ => false })
    assert(statements.last.isInstanceOf[PythonTypeAlias[?]])
  }

  test("spans refer to the text as written: tabs, carriage returns, common indentation and joined lines") {
    val source = "  if ready:\r\n  \tforward(\r\n  \t  10)\r\n  # done\r\n"
    val Vector(decision: PythonIf[?], note: PythonComment[?]) = module(source).statements: @unchecked
    assertEquals(decision.span.text(source), "if ready:\r\n  \tforward(\r\n  \t  10)")
    val Vector(PythonExpressionStatement(_, call: PythonCall[?])) = decision.thenBlock.statements: @unchecked
    assertEquals(call.span.text(source), "forward(\r\n  \t  10)")
    assertEquals((call.arguments.head.span.text(source), call.arguments.head.span.startLine), ("10", 3))
    assertEquals((note.text, note.span.text(source)), ("done", "# done"))
    for checked <- Seq(source, "class Box:\n    count = 0\n    def grow(self, by: int = 1):\n        self.count += by\n\nprint(Box().count)\n",
      "for i in range(3):\n    if i > 1:\n        print([i, (i, 2), {'a': i}])\n    elif i:\n        pass\n") do assertSpans(checked)
  }
}

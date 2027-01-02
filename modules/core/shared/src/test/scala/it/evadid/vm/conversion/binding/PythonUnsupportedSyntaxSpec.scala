package it.evadid.vm.conversion.binding

import it.evadid.vm.state.ProgramFixtures

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.core.datastructures.language.MapTexts.english

import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.state.ProgrammingStateBeExpression
import munit.FunSuite
import scala.util.Try

/** Valid Python without a shared form becomes [[BeExpressionUnsupported]] with a reason; broken Python stays
  * [[BeExpressionUnparsable]].
  */
class PythonUnsupportedSyntaxSpec extends FunSuite {
  private def tree(python: String): ProgrammingStateBeExpression = ProgramFixtures.python(python).toBeExpression

  /** Why `python`, followed by `forward(5)`, does not hold the expected unsupported placeholder, if it does not. */
  private def problem(python: String, reason: String): Option[String] = Try {
    val parsed = tree(s"from turtle import *\n$python\nforward(5)\n").expression.subtree.toSeq
    val broken = parsed.collect { case value: BeExpressionUnparsable => value.originalSource }
    val found = parsed.collect { case value: BeExpressionUnsupported => value }
    val survives = parsed.exists {
      case call: BeFunctionCall => call.signature.universalName == "forward"
      case _ => false
    }
    if broken.nonEmpty then Some(s"unparsable $broken")
    else if !found.exists(value => value.reason.english.contains(reason) || value.originalSource.contains(reason)) then
      Some(s"expected '$reason' in ${found.map(value => s"${value.originalSource} | ${value.reason.english}")}")
    else Option.when(!survives)("the statements after it are lost")
  }.fold(error => Some(s"rejected: ${error.getMessage}"), identity)

  private def assertUnsupported(cases: (String, String)*)(using munit.Location): Unit =
    assertEquals(cases.flatMap((python, reason) => problem(python, reason).map(python -> _)).toList, Nil)

  test("compound statements without a shared form are unsupported with their blocks") {
    assertUnsupported(
      "from turtle import *\nwith open('a') as file:\n    forward(1)\n    forward(2)" -> "with is not supported",
      "with (open('a') as a, open('b') as b):\n    pass" -> "with is not supported",
      "async with lock:\n    pass" -> "with is not supported",
      "from turtle import *\nmatch 3:\n    case 1:\n        forward(1)\n    case _:\n        pass" -> "match is not supported",
      "def total(*values):\n    return 0" -> "Parameters with *, ** or / are not supported",
      "def options(**named):\n    return 0" -> "Parameters with *, ** or / are not supported",
      "def keyed(a, /, b, *, c):\n    return 0" -> "Parameters with *, ** or / are not supported",
      "def maybe(x: Optional[int]) -> list[tuple[int, int]]:\n    return []" -> "These type hints are not supported",
      "@lru_cache(None)\ndef cached(n):\n    return n" -> "Decorators with arguments or dotted names",
      "@functools.cache\ndef cached(n):\n    return n" -> "Decorators with arguments or dotted names",
      "@dataclass\nclass Point:\n    x: int" -> "Decorators on a class are not supported",
      "class Names(make_base()):\n    pass" -> "A class can derive from one class only",
      "from turtle import *\nfor i, x in enumerate([1, 2]):\n    forward(x)" -> "A loop over a collection needs one variable",
      "from turtle import *\nfor x in 3:\n    forward(x)" -> "Only lists, sets, dictionaries and texts can be iterated")
  }

  test("simple statements without a shared form are unsupported") {
    assertUnsupported(
      "x = 1\ndel x" -> "Only del of one entry (del d[k]) is supported",
      "assert 1 > 0, 'positive'" -> "assert is not supported",
      "def outer():\n    n = 1\n    def inner():\n        nonlocal n\n        n = 2" -> "Functions inside functions",
      "def numbers():\n    yield 1" -> "yield is not supported",
      "def numbers():\n    yield from [1, 2]" -> "yield is not supported",
      "type Size = int" -> "Type aliases are not supported",
      "import os, sys" -> "This form of import is not supported",
      "from . import helpers" -> "This form of import is not supported",
      "from os import path as where" -> "This form of import is not supported",
      "import os.path" -> "Imports are not supported",
      "a = b = 0" -> "Chained assignments",
      "a, b = 1, 2" -> "Unpacking assignments",
      "first, *rest = [1, 2, 3]" -> "Unpacking assignments",
      "grid = [[0]]\ngrid[0][0:1] = [1]" -> "This assignment target is not supported",
      "xs = [1, 2]\nxs[0:1] = [3]" -> "This assignment target is not supported",
      "grid = [[0]]\ngrid[0:1][0] = [1]" -> "This assignment target is not supported",
      "size: Optional[int] = None" -> "This type annotation is not supported",
      "from turtle import *\ntry:\n    forward(1)\nfinally:\n    forward(2)" -> "finally is not supported",
      "from turtle import *\ntry:\n    forward(1)\nexcept:\n    forward(2)" -> "except needs an error class")
  }

  test("expressions without a shared form are unsupported") {
    assertUnsupported(
      "x = 1 if True else 2" -> "Conditional expressions",
      "xs = [i * 2 for i in range(3) if i > 0]" -> "Comprehensions",
      "xs = [[i] * 2 for i in range(3)]" -> "Comprehensions",
      "def size():\n    return 2\nxs = [[0] * size() for _ in range(3)]" -> "The number of columns and the value of a table cannot call functions",
      "xs = {i: i for i in range(3)}" -> "Comprehensions",
      "xs = {i for i in range(3)}" -> "Comprehensions",
      "total = sum(i for i in range(3))" -> "Comprehensions",
      "total = sum((i for i in range(3)))" -> "Comprehensions",
      "n = 3\nt = n[1:]" -> "Only values known to be lists or texts have parts",
      "n = 3\nt = n[-2:]" -> "Only values known to be lists or texts have parts",
      "words = ['ISBN']\nt = words[0][-2:]" -> "Negative bounds of parts",
      "n = 2\nt = 'ISBN'\nu = t[-n:]" -> "Negative bounds of parts",
      "n = 2\nt = 'ISBN'\nu = t[-n - 1:]" -> "Negative bounds of parts",
      "n = 2\nt = 'ISBN'\nu = t[:-n + 1]" -> "Negative bounds of parts",
      "n = 2\nxs = [1, 2]\nys = xs[-2 * n:]" -> "Negative bounds of parts",
      "xs = [1, 2, 3]\nys = xs[::2]" -> "Slices with a step are not supported",
      "print(*[1, 2])" -> "Unpacking arguments",
      "print(**{})" -> "Unpacking arguments",
      "xs = [*[1], 2]" -> "Unpacking with *",
      "options = {**{}}" -> "Unpacking with **",
      "async def run():\n    await sleep(1)" -> "Decorators are supported only as @staticmethod",
      "x = await sleep(1)" -> "await is not supported",
      "x = ..." -> "The ellipsis ... is not supported",
      "x = ()" -> "()",
      "def pair():\n    return 1, 2" -> "(..., ...)",
      "name = f'x{1:>3}'" -> "f-strings are supported with plain values",
      "name = r'\\d'" -> "String prefixes",
      "z = 2j" -> "Complex numbers are not supported")
  }

  test("broken Python stays unparsable") {
    Seq("with open('a') as:\n    pass", "del", "assert", "a, = = 1", "x = 1 if True else", "xs = [i for i in]", "f(x) = 3",
      "def f(*, **):\n    pass", "match:\n    pass", "import os as", "from import x", "x = [1, 2")
      .foreach { python =>
        val broken = Try(tree(s"$python\n").expression.subtree.exists(_.isInstanceOf[BeExpressionUnparsable])).getOrElse(true)
        assert(broken, s"$python should stay unparsable")
      }
  }

  test("line joining inside brackets and after a backslash, and bodies on the header's line, are read as usual") {
    def drawn(python: String): List[Double] = tree(python).startupTurtleRun.completedCommands.map(_.args.head)

    assertEquals(drawn("from turtle import *\nforward(\n    10 +  # ten\n    5\n)\n"), List(15.0))
    assertEquals(drawn("from turtle import *\nx = 1 + \\\n    2\nforward(x)\n"), List(3.0))
    assertEquals(drawn("from turtle import *\nxs = [\n    1,\n    2,\n]\nforward(xs[1])\n"), List(2.0))
    assertEquals(drawn("from turtle import *\nif True: forward(1)\nelse: forward(2)\nwhile False: pass\nfor i in range(2): forward(3); forward(4)\n"),
      List(1.0, 3.0, 4.0, 3.0, 4.0))
    assertEquals(drawn("from turtle import *\ndef f(a): return a * 2\nforward(f(4))\n"), List(8.0))
    // Strings keep their line breaks; an unclosed bracket leaves its line unparsable instead of swallowing the program.
    val text = tree("print(\"\"\"a\nb\"\"\")\n")
    assert(!text.expression.subtree.exists(_.isInstanceOf[BeExpressionUnparsable]))
    assert(text.toPythonCode.contains("\"a\\nb\""), text.toPythonCode)
    assert(tree("from turtle import *\nforward(1\nforward(2)\n").expression.subtree.exists(_.isInstanceOf[BeExpressionUnparsable]))
  }

  test("compound assignments are expanded: x op= y is the canonical x = x op y") {
    Seq("+", "-", "*", "/", "//", "%", "**", "&", "|", "^", "<<", ">>").foreach { operator =>
      val compound = tree(s"x = 12\nx $operator= 2\n")
      val expanded = tree(s"x = 12\nx = x $operator 2\n")
      assertEquals(compound.expression, expanded.expression, operator)
      assert(compound.toPythonCode.contains(operator), compound.toPythonCode)
      assert(!compound.toPythonCode.contains(s"$operator="), compound.toPythonCode)
    }
  }

  test("printing indents code, not the continuation lines of multi-line strings") {
    val q = "\"\"\""
    val source = s"for i in range(2):\n    if i > 0:\n        print(${q}first # not a comment\n  second\nthird$q)\n    print('''x\ny''')\n"
    val printed = tree(source).toPythonCode
    assert(printed.contains("first # not a comment\\n  second\\nthird"), printed)
    assert(printed.contains("x\\ny"), printed)
    assertEquals(tree(printed).toPythonCode, printed)
  }
}

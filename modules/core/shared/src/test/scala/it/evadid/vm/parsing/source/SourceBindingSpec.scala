package it.evadid.vm.parsing.source

import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import munit.FunSuite

class SourceBindingSpec extends FunSuite {
  test("Java overloads have no shared form: Python has one function per name, so the class stays as written") {
    val source = SourceParsing.parse("class Box { int f(int n) { return n; } String f(String text) { return text; } }", SourceLanguage.Java)
    val parsed = source.parsed().toOption.get
    assertEquals(parsed.functions.map(_.definition), Vector(None, None))
    assert(parsed.expression.expression.subtree.exists {
      case part: it.evadid.vm.code.errors.BeExpressionUnsupported => part.originalSource.startsWith("class Box") && part.reason.contains("Overloading f")
      case _ => false
    }, parsed.expression.expression)
  }

  test("redefined Python functions bind by source occurrence, not name and arity") {
    val source = SourceParsing.parse("def f(first):\n    return first\n\ndef f(second):\n    return second + 1\n\nprint(f(1))\n", SourceLanguage.Python)
    val functions = source.parsed().functions
    assertEquals(functions.map(_.definition.get.inputs.head.name.spelling()), Vector("first", "second"))
  }

  test("the entry function main is associated with its definition in the final tree, an empty one with none") {
    val source = SourceParsing.parse("def main():\n    forward(10)\nmain()\n", SourceLanguage.Python)
    assertEquals(source.parsed().functions.map(_.definition.map(_.functionTypeInfo.displayName.universalInterpretation())),
      Vector(Some(it.evadid.vm.naming.BeEntityName.fromCodeString("main").universalInterpretation())))
    val empty = SourceParsing.parse("def main():\n    pass\nmain()\n", SourceLanguage.Python)
    assertEquals(empty.parsed().functions.map(_.definition), Vector(None), "an empty main starts nothing and is dropped")
  }
}

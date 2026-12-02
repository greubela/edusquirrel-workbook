package it.evadid.vm.parsing.source

import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import munit.FunSuite

class SourceBindingSpec extends FunSuite {
  test("same-arity Java overloads retain their syntax but have no shared binding") {
    val source = SourceParsing.parse("class Box { int f(int n) { return n; } String f(String text) { return text; } }", SourceLanguage.Java)
    val functions = source.parsed().toOption.get.functions
    assertEquals(functions.map(_.syntax.parameters.head.name), Vector("n", "text"))
    assert(functions.forall(_.definition.isEmpty), "overloads have no shared dispatch")
  }

  test("nested Python functions retain source identities without claiming a shared binding") {
    val source = SourceParsing.parse("def f(outer):\n    def f(inner):\n        return inner + 1\n    return f(outer)\n", SourceLanguage.Python)
    val functions = source.parsed().functions
    assertEquals(functions.map(_.syntax.parameters.head.name), Vector("outer", "inner"))
    assertEquals(functions.map(_.definition.map(_.inputs.head.name.spelling())), Vector(Some("outer"), None))
  }

  test("the entry function main is associated with its definition in the final tree, an empty one with none") {
    val source = SourceParsing.parse("def main():\n    forward(10)\nmain()\n", SourceLanguage.Python)
    assertEquals(source.parsed().functions.map(_.definition.map(_.functionTypeInfo.displayName.universalInterpretation())),
      Vector(Some(it.evadid.vm.naming.BeEntityName.fromCodeString("main").universalInterpretation())))
    val empty = SourceParsing.parse("def main():\n    pass\nmain()\n", SourceLanguage.Python)
    assertEquals(empty.parsed().functions.map(_.definition), Vector(None), "an empty main starts nothing and is dropped")
  }
}

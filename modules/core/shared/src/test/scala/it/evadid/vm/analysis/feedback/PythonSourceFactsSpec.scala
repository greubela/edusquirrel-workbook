package it.evadid.vm.analysis.feedback

import munit.FunSuite

/** The facts feedback reads from a Python text's Parsed tree ([[PythonSourceFacts]]). */
final class PythonSourceFactsSpec extends FunSuite {
  test("imports bind aliases, top-level packages and imported names; uses in type hints and decorators count") {
    val facts = PythonSourceFacts.of("import os.path, numpy as np\nfrom typing import List\nfrom functools import cache\n\n" +
      "@cache\ndef f(values: List[int]) -> int:\n    return os.path.sep\n")
    assertEquals(facts.imports.map(statement => statement.line -> statement.names),
      Vector(1 -> Vector("os", "np"), 2 -> Vector("List"), 3 -> Vector("cache")))
    assertEquals(facts.unusedImports, Vector(PythonSourceFacts.Named("np", 1)))
  }

  test("module functions: their def line, own returns, stubs and uses outside their definition") {
    val facts = PythonSourceFacts.of("def helper():\n    return helper()\n\n@decorated\ndef used():\n    pass\n\nused()\n")
    assertEquals(facts.functions, Vector(
      PythonSourceFacts.ModuleFunction("helper", 1, returns = true, stub = false, used = false),
      PythonSourceFacts.ModuleFunction("used", 5, returns = false, stub = true, used = true)))
    assertEquals(facts.unusedFunctions.map(_.name), Vector("helper"))
    val without = PythonSourceFacts.of("def helper():\n    print(1)\n\nprint(2)\n", without = Set("helper"))
    assertEquals((without.functions, without.printCalls), (Vector.empty, 1), "a left out function's body does not count")
  }

  test("loops, comprehensions and collections") {
    val nested = PythonSourceFacts.of("pairs = []\nfor a in range(3):\n    for b in range(3):\n        pairs.append((a, b))\n")
    assertEquals((nested.loopDepth, nested.appendingNestedFor, nested.listComprehensions, nested.dictionariesOrSets), (2, true, false, false))
    val flat = PythonSourceFacts.of("squares = [x * x for x in range(3)]\nseen = {x for x in squares}\nwhile True:\n    break\n")
    assertEquals((flat.loopDepth, flat.listComprehensions, flat.dictionariesOrSets, flat.endlessLoops), (1, true, true, 1))
    assert(PythonSourceFacts.of("counts = dict()\n").dictionariesOrSets)
    assert(!PythonSourceFacts.of("print(f\"{1}\")\n").dictionariesOrSets, "an f-string's braces build nothing")
  }

  test("calls, underscore variables and statement lines; comments and strings are not code") {
    val facts = PythonSourceFacts.of("import time, random\n# print(0)\n_tmp = input()\nprint(random.choice([_tmp]))\n" +
      "time.sleep(1)\ntext = 'print(1)'\n")
    assertEquals((facts.printCalls, facts.inputCalls, facts.sleepCalls, facts.randomUses), (1, 1, 1, 1))
    assertEquals(facts.underscoreVariables, Vector(PythonSourceFacts.Named("_tmp", 3)))
    assertEquals(facts.statementLines, 5)
    assertEquals(PythonSourceFacts.of(null).statementLines, 0)
    val imported = PythonSourceFacts.of("from random import choice as pick\nimport time as t\nfrom time import sleep\n" +
      "pick([1])\nt.sleep(1)\nsleep(2)\nif pick([2]):\n    pass\n")
    assertEquals((imported.randomUses, imported.sleepCalls, imported.passStatements), (2, 2, 1), "through aliases and imported names")
  }
}

package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.errors.{BeExpressionUnsupported, ProgrammingConversionException}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

/** Sets and dictionaries are objects of the built-in `Set` and `Dict` classes, like lists: Java and Python read and
  * print them through BeExpression, and they run alike. Snap has no sets or dictionaries.
  */
class SetDictConversionSpec extends FunSuite {
  private def python(source: String) = ProgrammingState.fromRaw(source, Python)
  private def java(main: String, members: String = "") =
    ProgrammingState.fromRaw(s"import java.util.*;\n\nclass Main {\n$members\npublic static void main(String[] args) {\n$main\n}\n}\n", Java)

  private def intrinsics(state: ProgrammingState): Set[BeIntrinsic] =
    state.toBeExpression.expression.subtree.collect { case call: BeFunctionCall => call.funcDef.intrinsic }.flatten.toSet

  private def unsupported(state: ProgrammingState) =
    state.toBeExpression.expression.subtree.collect { case value: BeExpressionUnsupported => value }

  private val pythonSets = python(
    """seen = {3, 1}
      |seen.add(2)
      |seen.add(3)
      |seen.discard(1)
      |seen.remove(7)
      |print(len(seen))
      |print(2 in seen)
      |print(1 not in seen)
      |print(seen)
      |empty: set[str] = set()
      |empty.add("x")
      |print(empty)
      |print("x" in empty)
      |""".stripMargin)

  private val pythonDicts = python(
    """ages = {"ada": 36, "bob": 20}
      |ages["cy"] = 7
      |ages["bob"] = 21
      |ages.pop("ada", None)
      |print(ages["bob"])
      |print(ages.get("zed", 0))
      |print("cy" in ages)
      |print(len(ages))
      |print(ages)
      |print(list(ages.keys()))
      |print(list(ages.values()))
      |counts: dict[int, int] = {}
      |counts[1] = counts.get(1, 0) + 1
      |print(counts)
      |""".stripMargin)

  // The shared runtime prints truth values as 1 and 0.
  private val setOutput = "2\n1\n1\n{3, 2}\n{'x'}\n1\n"
  private val dictOutput = "21\n0\n1\n2\n{'bob': 21, 'cy': 7}\n['bob', 'cy']\n[21, 7]\n{1: 1}\n"

  test("Python sets read into the shared set operations and run like Python, in insertion order") {
    assertEquals(unsupported(pythonSets), Vector.empty)
    assert(Set(BeIntrinsic.SetOf, BeIntrinsic.SetAdd, BeIntrinsic.SetRemove, BeIntrinsic.SetContains, BeIntrinsic.SetSize)
      .subsetOf(intrinsics(pythonSets)), intrinsics(pythonSets).toString)
    assertEquals(pythonSets.toBeExpression.programExecution.stdout, setOutput)
  }

  test("Python dictionaries read into the shared dictionary operations and run like Python") {
    assertEquals(unsupported(pythonDicts), Vector.empty)
    assertEquals(pythonDicts.toBeExpression.programExecution.stdout, dictOutput)
  }

  test("Python prints sets and dictionaries canonically") {
    val sets = pythonSets.toBeExpression.toPythonCode
    // Module variables are declared first and assigned in the entry function.
    Seq("seen: set[int]\n", "seen = {3, 1}", "seen.add(2)", "seen.discard(1)", "seen.discard(7)", "print(len(seen))", "print(2 in seen)", "print(not (1 in seen))",
      "empty = set()").foreach(line => assert(sets.contains(line), sets))
    val dicts = pythonDicts.toBeExpression.toPythonCode
    Seq("ages: dict[str, int]\n", "ages = {\"ada\": 36, \"bob\": 20}", "ages[\"cy\"] = 7", "ages.pop(\"ada\", None)",
      "print(ages[\"bob\"])", "print(ages.get(\"zed\", 0))", "print(\"cy\" in ages)", "print(list(ages.keys()))",
      "counts = {}", "counts[1] = counts.get(1, 0) + 1").foreach(line => assert(dicts.contains(line), dicts))
  }

  test("Java prints sets as HashSets from List.of and dictionaries as HashMaps from Map.of, with java.util imports") {
    val sets = pythonSets.toBeExpression.toJavaCode
    Seq("import java.util.HashSet;", "import java.util.Set;", "seen = new HashSet<>(List.of(3, 1));", "seen.add(2);", "seen.remove(1);",
      "seen.contains(2)", "!seen.contains(1)", "seen.size()", "static Set<String> empty;", "empty = new HashSet<>();")
      .foreach(line => assert(sets.contains(line), sets))
    val dicts = pythonDicts.toBeExpression.toJavaCode
    Seq("import java.util.HashMap;", "import java.util.Map;", "import java.util.ArrayList;", "static Map<String, Integer> ages;",
      "ages = new HashMap<>(Map.of(\"ada\", 36, \"bob\", 20));", "ages.put(\"cy\", 7);", "ages.remove(\"ada\");", "ages.get(\"bob\")",
      "ages.getOrDefault(\"zed\", 0)", "ages.containsKey(\"cy\")", "new ArrayList<>(ages.keySet())", "new ArrayList<>(ages.values())",
      "counts.put(1, counts.getOrDefault(1, 0) + 1);").foreach(line => assert(dicts.contains(line), dicts))
  }

  test("set and dictionary programs survive Python -> Java -> Python and Java -> Python -> Java, and run alike") {
    Seq(pythonSets -> setOutput, pythonDicts -> dictOutput).foreach { (source, output) =>
      val viaJava = ProgrammingState.fromRaw(source.toJavaCode, Java)
      assertEquals(unsupported(viaJava), Vector.empty, source.toJavaCode)
      assertEquals(viaJava.toBeExpression.programExecution.stdout, output)
      val back = python(viaJava.toPythonCode)
      assertEquals(back.toBeExpression.toPythonCode, source.toBeExpression.toPythonCode)
      assertEquals(back.toBeExpression.toJavaCode, viaJava.toBeExpression.toJavaCode)
      assertEquals(back.toBeExpression.programExecution.stdout, output)
    }
  }

  private val javaCollections = java(
    """Set<Integer> primes = new HashSet<>(List.of(2, 3, 5));
      |Set<String> names = Set.of("a");
      |Map<String, Integer> scores = new HashMap<>();
      |scores.put("a", 1);
      |Map<Integer, Double> halves = new HashMap<>(Map.of(1, 0.5, 2, 1.0));
      |primes.add(7);
      |primes.remove(2);
      |if (primes.contains(7) && !names.contains("b") && scores.containsKey("a")) {
      |  System.out.println(primes.size() + scores.get("a") + halves.size());
      |}
      |List<Integer> keys = new ArrayList<>(halves.keySet());
      |System.out.println(keys);
      |System.out.println(halves);""".stripMargin)

  test("Java sets and maps read into the shared operations, run, and survive Java -> Python -> Java") {
    assertEquals(unsupported(javaCollections), Vector.empty)
    assertEquals(javaCollections.toBeExpression.programExecution.stdout, "6\n[1, 2]\n{1: 0.5, 2: 1}\n")
    val printed = javaCollections.toBeExpression.toPythonCode
    Seq("primes: set[int] = {2, 3, 5}", "names: set[str] = {\"a\"}", "scores: dict[str, int] = {}", "scores[\"a\"] = 1",
      "halves: dict[int, float] = {1: 0.5, 2: 1.0}", "if ((7 in primes) and (not (\"b\" in names))) and (\"a\" in scores):",
      "keys: list[int] = list(halves.keys())").foreach(line => assert(printed.contains(line), printed))
    val viaPython = python(printed)
    val back = ProgrammingState.fromRaw(viaPython.toJavaCode, Java)
    assertEquals(back.toBeExpression.toJavaCode, javaCollections.toBeExpression.toJavaCode)
    assertEquals(viaPython.toBeExpression.programExecution.stdout, "6\n[1, 2]\n{1: 0.5, 2: 1}\n")
  }

  test("membership and size work on lists too") {
    val state = python("items = [1, 2]\nprint(2 in items)\nprint(5 not in items)\n")
    assertEquals(state.toBeExpression.programExecution.stdout, "1\n1\n")
    assert(state.toBeExpression.toJavaCode.contains("items.contains(2)"), state.toBeExpression.toJavaCode)
    assertEquals(ProgrammingState.fromRaw(state.toJavaCode, Java).toBeExpression.toPythonCode, state.toBeExpression.toPythonCode)
  }

  test("more than ten Java map entries print with Map.ofEntries and read back") {
    val entries = (1 to 11).map(index => s"$index: ${index * index}").mkString(", ")
    val state = python(s"squares = {$entries}\nprint(squares[11])\n")
    val printed = state.toBeExpression.toJavaCode
    assert(printed.contains("new HashMap<>(Map.ofEntries(Map.entry(1, 1), Map.entry(2, 4)"), printed)
    assertEquals(ProgrammingState.fromRaw(printed, Java).toBeExpression.toPythonCode, state.toBeExpression.toPythonCode)
    assertEquals(state.toBeExpression.programExecution.stdout, "121\n")
  }

  test("a missing key stops the run; only numbers and text can be keys") {
    val missing = python("d = {\"a\": 1}\nprint(\"before\")\nprint(d[\"b\"])\n").toBeExpression.programExecution
    assert(!missing.completed)
    assertEquals(missing.stdout, "before\n")
    assert(!python("s = {1}\nx = [1]\ns.add(x)\n").toBeExpression.programExecution.completed)
  }

  test("membership and methods on values not known to be collections stay unsupported") {
    assert(unsupported(python("def has(values, x):\n    return x in values\n")).nonEmpty)
    assert(unsupported(python("s = {1}\ns.clear()\n")).nonEmpty)
    // Python's d.get(k) without a default gives None for a missing key, which has no shared form.
    assert(unsupported(python("d = {1: 2}\nx = d.get(1)\n")).nonEmpty)
  }

  test("Snap has no sets or dictionaries: converting to Snap fails with a reason") {
    Seq(pythonSets, pythonDicts).foreach { state =>
      val failure = intercept[ProgrammingConversionException](state.toBeExpression.toSnapXml)
      assert(failure.getMessage.contains("Snap has no sets or dictionaries"), failure.getMessage)
    }
  }
}

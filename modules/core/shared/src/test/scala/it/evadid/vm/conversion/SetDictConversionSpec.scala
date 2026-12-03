package it.evadid.vm.conversion

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.code.controlStructures.BeForEach
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.errors.{BeExpressionUnsupported, ProgrammingConversionException}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

/** Sets and dictionaries are objects of the built-in `Set` and `Dict` classes, like lists: Java and Python read and
  * print them through BeExpression, and they run alike. Loops over collections are one shared loop. Snap has no sets or
  * dictionaries; it iterates lists with `for each`.
  */
class SetDictConversionSpec extends FunSuite {
  private def python(source: String) = ProgrammingState.fromRaw(source, Python, KnownDependencies.libraries)
  private def java(main: String, members: String = "") =
    ProgrammingState.fromRaw(s"import java.util.*;\n\nclass Main {\n$members\npublic static void main(String[] args) {\n$main\n}\n}\n", Java, KnownDependencies.libraries)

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

  test("Java prints sets as LinkedHashSets from List.of and dictionaries as LinkedHashMaps from Map.of, with java.util imports") {
    val sets = pythonSets.toBeExpression.toJavaCode
    Seq("import java.util.LinkedHashSet;", "import java.util.Set;", "seen = new LinkedHashSet<>(List.of(3, 1));", "seen.add(2);", "seen.remove(1);",
      "seen.contains(2)", "!seen.contains(1)", "seen.size()", "static Set<String> empty;", "empty = new LinkedHashSet<>();")
      .foreach(line => assert(sets.contains(line), sets))
    val dicts = pythonDicts.toBeExpression.toJavaCode
    Seq("import java.util.LinkedHashMap;", "import java.util.Map;", "import java.util.ArrayList;", "static Map<String, Integer> ages;",
      "ages = new LinkedHashMap<>(Map.of(\"ada\", 36, \"bob\", 20));", "ages.put(\"cy\", 7);", "ages.remove(\"ada\");", "ages.get(\"bob\")",
      "ages.getOrDefault(\"zed\", 0)", "ages.containsKey(\"cy\")", "new ArrayList<>(ages.keySet())", "new ArrayList<>(ages.values())",
      "counts.put(1, counts.getOrDefault(1, 0) + 1);").foreach(line => assert(dicts.contains(line), dicts))
  }

  test("set and dictionary programs survive Python -> Java -> Python and Java -> Python -> Java, and run alike") {
    Seq(pythonSets -> setOutput, pythonDicts -> dictOutput).foreach { (source, output) =>
      val viaJava = ProgrammingState.fromRaw(source.toJavaCode, Java, KnownDependencies.libraries)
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
    val back = ProgrammingState.fromRaw(viaPython.toJavaCode, Java, KnownDependencies.libraries)
    assertEquals(back.toBeExpression.toJavaCode, javaCollections.toBeExpression.toJavaCode)
    assertEquals(viaPython.toBeExpression.programExecution.stdout, "6\n[1, 2]\n{1: 0.5, 2: 1}\n")
  }

  test("membership and size work on lists too") {
    val state = python("items = [1, 2]\nprint(2 in items)\nprint(5 not in items)\n")
    assertEquals(state.toBeExpression.programExecution.stdout, "1\n1\n")
    assert(state.toBeExpression.toJavaCode.contains("items.contains(2)"), state.toBeExpression.toJavaCode)
    assertEquals(ProgrammingState.fromRaw(state.toJavaCode, Java, KnownDependencies.libraries).toBeExpression.toPythonCode, state.toBeExpression.toPythonCode)
  }

  test("more than ten Java map entries print with Map.ofEntries and read back") {
    val entries = (1 to 11).map(index => s"$index: ${index * index}").mkString(", ")
    val state = python(s"squares = {$entries}\nprint(squares[11])\n")
    val printed = state.toBeExpression.toJavaCode
    assert(printed.contains("new LinkedHashMap<>(Map.ofEntries(Map.entry(1, 1), Map.entry(2, 4)"), printed)
    assertEquals(ProgrammingState.fromRaw(printed, Java, KnownDependencies.libraries).toBeExpression.toPythonCode, state.toBeExpression.toPythonCode)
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
    assert(unsupported(python("def each(values):\n    for v in values:\n        print(v)\n")).nonEmpty)
    assert(unsupported(python("x = 3\nfor v in x:\n    print(v)\n")).nonEmpty)
    assert(unsupported(python("xs = [1]\ndel xs[0]\n")).nonEmpty)
    assert(unsupported(python("n = 3\nc = list(n)\n")).nonEmpty)
    // Set algebra has no shared form.
    Seq("|", "&", "-").foreach(operator => assert(unsupported(python(s"a = {1}\nb = {2}\nc = a $operator b\n")).nonEmpty, operator))
    Seq("addAll", "retainAll", "removeAll").foreach(method =>
      assert(unsupported(java(s"Set<Integer> a = new HashSet<>();\nSet<Integer> b = Set.of(1);\na.$method(b);")).nonEmpty, method))
  }

  private val pythonLoops = python(
    """items = [3, 1, 2]
      |total = 0
      |for item in items:
      |    total = total + item
      |print(total)
      |seen = {"b", "a"}
      |for name in seen:
      |    print(name)
      |ages = {"ada": 36, "bob": 20}
      |for key in ages:
      |    print(key + " " + str(ages[key]))
      |for key in ages.keys():
      |    print(key)
      |print(item)
      |""".stripMargin)

  private val loopOutput = "6\nb\na\nada 36\nbob 20\nada\nbob\n2\n"

  test("loops over lists, sets and dictionaries (their keys) read into one shared loop and run like Python") {
    assertEquals(unsupported(pythonLoops), Vector.empty)
    assertEquals(pythonLoops.toBeExpression.expression.subtree.count(_.isInstanceOf[BeForEach]), 4)
    assertEquals(pythonLoops.toBeExpression.programExecution.stdout, loopOutput)
    val python = pythonLoops.toBeExpression.toPythonCode
    Seq("for item in items:", "for name in seen:", "for key in ages:\n").foreach(line => assert(python.contains(line), python))
    assert(!python.contains("keys()"), python)
    val java = pythonLoops.toBeExpression.toJavaCode
    // Module code's variables are fields of Main, which a loop's own variable cannot be: each item is copied into them.
    Seq("static int item;", "for (int item2 : items) {", "item = item2;", "for (String name2 : seen) {", "for (String key2 : ages.keySet()) {")
      .foreach(line => assert(java.contains(line), java))
  }

  test("loops survive Python -> Java -> Python and Java -> Python -> Java, and run alike") {
    val viaJava = ProgrammingState.fromRaw(pythonLoops.toJavaCode, Java, KnownDependencies.libraries)
    assertEquals(unsupported(viaJava), Vector.empty, pythonLoops.toJavaCode)
    assertEquals(viaJava.toBeExpression.programExecution.stdout, loopOutput)
    val back = python(viaJava.toPythonCode)
    assertEquals(back.toBeExpression.toPythonCode, pythonLoops.toBeExpression.toPythonCode)
    assertEquals(back.toBeExpression.toJavaCode, viaJava.toBeExpression.toJavaCode)
  }

  private val javaLoops = java(
    """List<Integer> xs = new ArrayList<>(List.of(1, 2, 3));
      |int sum = 0;
      |for (int x : xs) {
      |  sum = sum + x;
      |}
      |Map<String, Double> prices = new HashMap<>(Map.of("tea", 1.5));
      |for (String product : prices.keySet()) {
      |  System.out.println(product + " " + prices.get(product));
      |}
      |Set<Integer> unique = new HashSet<>(xs);
      |for (int u : unique) {
      |  sum = sum + u;
      |}
      |List<Integer> ordered = new ArrayList<>(unique);
      |Map<String, Double> copy = new HashMap<>(prices);
      |copy.put("milk", 0.5);
      |System.out.println(sum + " " + ordered.size() + " " + prices.size() + " " + copy.size());""".stripMargin)

  test("Java for-each loops and copies of computed collections read, run and survive Java -> Python -> Java") {
    assertEquals(unsupported(javaLoops), Vector.empty)
    assert(Set(BeIntrinsic.ListFrom, BeIntrinsic.SetFrom, BeIntrinsic.DictFrom).subsetOf(intrinsics(javaLoops)), intrinsics(javaLoops).toString)
    assertEquals(javaLoops.toBeExpression.programExecution.stdout, "tea 1.5\n12 3 1 2\n")
    val printed = javaLoops.toBeExpression.toPythonCode
    Seq("for x in xs:", "for product in prices:", "unique: set[int] = set(xs)", "for u in unique:", "ordered: list[int] = list(unique)",
      "copy: dict[str, float] = dict(prices)").foreach(line => assert(printed.contains(line), printed))
    val java = javaLoops.toBeExpression.toJavaCode
    Seq("for (int x : xs) {", "for (String product : prices.keySet()) {", "Set<Integer> unique = new LinkedHashSet<>(xs);",
      "List<Integer> ordered = new ArrayList<>(unique);", "Map<String, Double> copy = new LinkedHashMap<>(prices);")
      .foreach(line => assert(java.contains(line), java))
    val viaPython = python(printed)
    assertEquals(viaPython.toBeExpression.programExecution.stdout, "tea 1.5\n12 3 1 2\n")
    assertEquals(ProgrammingState.fromRaw(viaPython.toJavaCode, Java, KnownDependencies.libraries).toBeExpression.toJavaCode, java)
  }

  test("Python copies a computed collection with list, set and dict; a dictionary gives its keys") {
    val state = python(
      """xs = [2, 1, 2]
        |ys = list(xs)
        |ys.append(5)
        |s = set(xs)
        |again = list(s)
        |d = {"a": 1}
        |e = dict(d)
        |e["b"] = 2
        |keys = list(d)
        |key_set = set(d)
        |print(ys)
        |print(again)
        |print(e)
        |print(keys)
        |print(key_set)
        |""".stripMargin)
    assertEquals(unsupported(state), Vector.empty)
    assertEquals(state.toBeExpression.programExecution.stdout, "[2, 1, 2, 5]\n[2, 1]\n{'a': 1, 'b': 2}\n['a']\n{'a'}\n")
    val printed = state.toBeExpression.toPythonCode
    Seq("ys = list(xs)", "s = set(xs)", "again = list(s)", "e = dict(d)", "keys = list(d.keys())", "key_set = set(list(d.keys()))")
      .foreach(line => assert(printed.contains(line), printed))
    val java = state.toBeExpression.toJavaCode
    Seq("ys = new ArrayList<>(xs);", "s = new LinkedHashSet<>(xs);", "again = new ArrayList<>(s);", "e = new LinkedHashMap<>(d);",
      "keySet = new LinkedHashSet<>(new ArrayList<>(d.keySet()));").foreach(line => assert(java.contains(line), java))
    assertEquals(python(ProgrammingState.fromRaw(java, Java, KnownDependencies.libraries).toPythonCode).toBeExpression.toPythonCode, printed)
  }

  test("del d[k] removes a dictionary entry like d.pop(k)") {
    val state = python("d = {1: 2, 3: 4}\ndel d[1]\ndel d[7]\nprint(d)\n")
    assertEquals(unsupported(state), Vector.empty)
    assert(intrinsics(state).contains(BeIntrinsic.DictRemove))
    assertEquals(state.toBeExpression.programExecution.stdout, "{3: 4}\n")
    assert(state.toBeExpression.toPythonCode.contains("d.pop(1, None)"), state.toBeExpression.toPythonCode)
    assert(state.toBeExpression.toJavaCode.contains("d.remove(1);"), state.toBeExpression.toJavaCode)
  }

  test("a negative index counts from the end of a list; a dictionary's negative key stays the key") {
    val state = python(
      """xs = [1, 2, 3]
        |d = {-1: "minus one", 2: "two"}
        |xs[-1] = 7
        |print(xs[-2], xs[-1], d[-1])
        |d[-1] = "changed"
        |print(d)
        |""".stripMargin)
    assertEquals(unsupported(state), Vector.empty)
    assertEquals(state.toBeExpression.programExecution.stdout, "2 7 minus one\n{-1: 'changed', 2: 'two'}\n")
    val printed = state.toBeExpression.toPythonCode
    Seq("xs[len(xs) - 1] = 7", "xs[len(xs) - 2]", "d[-1]", "d[-1] = \"changed\"").foreach(line => assert(printed.contains(line), printed))
    val java = state.toBeExpression.toJavaCode
    Seq("xs.set(xs.size() - 1, 7);", "d.get(-1)", "d.put(-1, \"changed\");").foreach(line => assert(java.contains(line), java))
    // A receiver that would have to be computed twice keeps its index.
    val computed = python("def make() -> list[int]:\n    return [1]\n\nx = make()[-1]\n").toBeExpression.toPythonCode
    assert(computed.contains("make()[-1]"), computed)
  }

  test("changing a collection's size while a loop iterates it stops the run") {
    val run = python("xs = [1, 2]\nfor x in xs:\n    print(x)\n    xs.append(x)\n").toBeExpression.programExecution
    assert(!run.completed)
    assertEquals(run.stdout, "1\n")
    assert(python("d = {1: 2}\nfor k in d:\n    d[k] = 3\nprint(d)\n").toBeExpression.programExecution.completed)
  }

  test("Snap writes and reads a loop over a list as for each; sets and dictionaries stay without a Snap form") {
    val state = python("xs = [3, 4]\nfor x in xs:\n    forward(x)\n")
    val xml = state.toBeExpression.toSnapXml
    assert(xml.contains("<block s=\"doForEach\"><l>x</l>"), xml)
    val snap = ProgrammingState.fromRaw(xml, SnapLanguage, KnownDependencies.libraries)
    assertEquals(unsupported(snap), Vector.empty)
    assertEquals(snap.toBeExpression.turtleCommandExecutionInfo.completedCommands.map(_.args), Seq(Seq(3.0), Seq(4.0)))
    val back = python(snap.toPythonCode)
    assert(back.toBeExpression.toPythonCode.contains("for x in xs:"), back.toBeExpression.toPythonCode)
    assertEquals(python(ProgrammingState.fromRaw(back.toBeExpression.toSnapXml, SnapLanguage, KnownDependencies.libraries).toPythonCode).toBeExpression.toPythonCode,
      back.toBeExpression.toPythonCode)
    val failure = intercept[ProgrammingConversionException](python("s = {1}\nfor x in s:\n    forward(x)\n").toBeExpression.toSnapXml)
    assert(failure.getMessage.contains("Snap has no sets or dictionaries"), failure.getMessage)
  }

  test("Snap has no sets or dictionaries: converting to Snap fails with a reason") {
    Seq(pythonSets, pythonDicts).foreach { state =>
      val failure = intercept[ProgrammingConversionException](state.toBeExpression.toSnapXml)
      assert(failure.getMessage.contains("Snap has no sets or dictionaries"), failure.getMessage)
    }
  }
}

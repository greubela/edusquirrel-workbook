package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased
import munit.FunSuite

/** The members offered after a receiver and a dot ([[ProgrammingStateConverter.completions]]): those of the receiver's
  * declared type, nothing for a receiver whose type is not declared.
  */
class CodeCompletionSpec extends FunSuite {
  private val cursor = "@"

  /** The names offered at the cursor of `marked` as the only module of a state. */
  private def offered(language: ProgrammingLanguage, marked: String, libraries: Set[it.evadid.vm.code.defining.BeDependency] = Set.empty): Vector[String] = {
    val state = ProgrammingStateTextBased.single(language, marked.replace(cursor, ""), libraries)
    ProgrammingStateConverter.completions(state, state.modules.head.id, marked.indexOf(cursor)).map(_.name)
  }

  private val hasher =
    """import java.util.*;
      |
      |interface Server<T> {
      |    String getName();
      |    T getValue();
      |}
      |
      |class Hasher<T> {
      |    private List<Server<T>> servers = new ArrayList<>();
      |    private int count;
      |
      |    void add(Server<T> server) {
      |        BODY
      |    }
      |
      |    private static int spread(int key) { return key; }
      |}
      |""".stripMargin

  private def inHasher(body: String) = offered(Java, hasher.replace("BODY", body))

  test("a Java field of a generic list type offers the list's methods") {
    val names = inHasher(s"servers.$cursor")
    assert(Set("add", "get", "size").subsetOf(names.toSet), names)
  }

  test("a Java parameter of an interface type offers the interface's methods") {
    assertEquals(inHasher(s"server.$cursor").toSet, Set("getName", "getValue"))
  }

  test("a Java receiver chains through method results and element types") {
    assertEquals(inHasher(s"servers.get(0).$cursor").toSet, Set("getName", "getValue"))
  }

  test("the name being written after the dot leaves the members offered to the editor to filter") {
    assert(Set("add", "size").subsetOf(inHasher(s"servers.si$cursor").toSet))
  }

  test("a Java local declared before the cursor offers its type's members") {
    assertEquals(inHasher(s"Server<T> first = servers.get(0);\n        first.$cursor").toSet, Set("getName", "getValue"))
  }

  test("a Java local declared with brackets after its name offers its array's members, not its items'") {
    val names = inHasher(s"Server<T> all[] = null;\n        all.$cursor").toSet
    assert(!names.contains("getName") && names == inHasher(s"Server<T>[] all = null;\n        all.$cursor").toSet, names)
  }

  test("this offers the class's own members, private ones included within it") {
    val names = inHasher(s"this.$cursor").toSet
    assert(Set("servers", "count", "add").subsetOf(names), names)
  }

  test("private members are hidden outside their class") {
    val text = hasher.replace("BODY", "") + s"\nclass User {\n    void use(Hasher<String> hasher) {\n        hasher.$cursor\n    }\n}\n"
    assertEquals(offered(Java, text).toSet, Set("add"))
  }

  test("a class name offers its static members") {
    assertEquals(inHasher(s"Hasher.$cursor"), Vector("spread"))
  }

  test("library classes offer the members of their API stubs") {
    val text = s"class Main {\n    public static void main(String[] args) {\n        System.out.$cursor\n    }\n}\n"
    assertEquals(offered(Java, text, Set(KnownDependencies.system)).toSet, Set("print", "println"))
  }

  test("a Python parameter with a type hint offers its class's methods, self excluded from their signatures") {
    val text =
      s"""class Server:
         |    def __init__(self, name: str):
         |        self.name: str = name
         |
         |    def rename(self, name: str) -> None:
         |        self.name = name
         |
         |def show(server: Server):
         |    server.$cursor
         |""".stripMargin
    val state = ProgrammingStateTextBased.single(Python, text.replace(cursor, ""), Set.empty)
    val found = ProgrammingStateConverter.completions(state, state.modules.head.id, text.indexOf(cursor))
    assertEquals(found.find(_.name == "rename").map(_.detail), Some("(name: str): None"))
    assert(found.exists(_.name == "name"), found)
  }

  test("self offers the attributes a Python class declares") {
    val text = s"class Box:\n    def __init__(self, size: int):\n        self.size: int = size\n\n    def grow(self):\n        self.$cursor\n"
    assert(Set("size", "grow").subsetOf(offered(Python, text).toSet))
  }

  test("a Python list offers the list operations the shared tree has a form for") {
    val names = offered(Python, s"def total(values: list[int]):\n    values.$cursor\n")
    assert(Set("append", "pop").subsetOf(names.toSet), names)
  }

  test("a library module offers its functions") {
    assert(offered(Python, s"import math\n\nmath.$cursor\n", Set(KnownDependencies.squareRoot)).contains("sqrt"))
  }

  test("a receiver whose type is not declared offers nothing") {
    assertEquals(offered(Python, s"def show(server):\n    server.$cursor\n"), Vector.empty)
  }

  test("text that is no receiver and a dot offers nothing") {
    assertEquals(inHasher(s"count + $cursor"), Vector.empty)
  }
}

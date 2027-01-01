package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.ProgrammingStateTextBased
import munit.FunSuite

/** The names offered at the cursor ([[ProgrammingStateConverter.completions]]): after a receiver and a dot the members
  * of the receiver's declared type, nothing for a receiver whose type is not declared; elsewhere the names in scope and
  * the language's keywords, nothing in a comment or literal. One program per language marks each kind of place («name»,
  * at the cursor); each marker reports on its own.
  */
class CodeCompletionSpec extends FunSuite {
  private val marker = "«(\\w+)»".r

  /** What is offered at each marker of `marked`, read without its markers as the only module of a state. */
  private def offered(language: ProgrammingLanguage, marked: String, libraries: Set[BeDependency]): Map[String, Vector[CodeCompletion]] = {
    val state = ProgrammingStateTextBased.single(language, marker.replaceAllIn(marked, ""), libraries)
    val offsets = marker.findAllMatchIn(marked).foldLeft((Map.empty[String, Int], 0)) { case ((found, removed), at) =>
      (found.updated(at.group(1), at.start - removed), removed + at.matched.length)
    }._1
    offsets.map((name, offset) => name -> ProgrammingStateConverter.completions(state, state.modules.head.id, offset))
  }

  /** The markers whose names fail their check, with what was offered there. */
  private def failing(found: Map[String, Vector[CodeCompletion]], checks: Map[String, Set[String] => Boolean]): Map[String, Set[String]] = {
    assertEquals(checks.keySet, found.keySet)
    checks.collect { case (name, check) if !check(found(name).map(_.name).toSet) => name -> found(name).map(_.name).toSet }
  }

  private def exactly(names: String*): Set[String] => Boolean = _ == names.toSet

  private def including(names: String*): Set[String] => Boolean = names.toSet.subsetOf(_)

  private def excluding(names: String*): Set[String] => Boolean = found => names.forall(!found.contains(_))

  private def both(checks: (Set[String] => Boolean)*): Set[String] => Boolean = found => checks.forall(_(found))

  test("each kind of Java receiver offers the members of its declared type, and other places the names in scope") {
    val program =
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
        |        servers.«field»add(server);
        |        String name = server.«parameter»getName() + servers.get(0).«chained»getName();
        |        Server<T> first = servers.get(0);
        |        Server<T> all[] = null;
        |        Server<T>[] same = all;
        |        count = servers.si«written»ze() + Hasher.«statics»spread(count) + «scope»1; // «comment»
        String text = "«literal»";
        |        this.«self»count = first.«local»getName().length() + all.«brackets»length + same.«array»length;
        |    }
        |
        |    private static int spread(int key) { return key; }
        |}
        |
        |class User {
        |    void use(Hasher<String> hasher) {
        |        hasher.«outside»add(null);
        |        System.out.«library»println("used");
        |    }
        |}
        |""".stripMargin
    val found = offered(Java, program, Set(KnownDependencies.system))
    val array = found("array").map(_.name).toSet
    assertEquals(failing(found, Map(
      "field" -> including("add", "get", "size"),
      "parameter" -> exactly("getName", "getValue"),
      "chained" -> exactly("getName", "getValue"),
      // The name being written after the dot is left to the editor to filter.
      "written" -> including("add", "size"),
      "statics" -> exactly("spread"),
      // Without a receiver: locals and parameters in scope, the class's members, classes, libraries, keywords.
      "scope" -> both(including("server", "name", "first", "servers", "count", "add", "spread", "Hasher", "User", "Server",
        "System", "Integer", "this", "return", "int"), excluding("hasher", "use", "text")),
      "comment" -> exactly(),
      "literal" -> exactly(),
      // Within its class, private members are offered too.
      "self" -> including("servers", "count", "add"),
      "local" -> exactly("getName", "getValue"),
      // An array offers its own members, not its items'; `[]` after a local's name belongs to its type.
      "array" -> (names => !names.contains("getName")),
      "brackets" -> (_ == array),
      "outside" -> exactly("add"),
      "library" -> exactly("print", "println")
    )), Map.empty[String, Set[String]])
  }

  test("each kind of Python receiver offers the members of its declared type, and other places the names in scope") {
    val program =
      """import math
        |
        |class Server:
        |    def __init__(self, name: str):
        |        self.name: str = name
        |
        |    def rename(self, name: str) -> None:
        |        self.«self»name = name
        |
        |def show(server: Server, values: list[int], other):
        |    server.«hinted»rename("x")
        |    values.«list»append(1)
        |    root = math.«module»sqrt(2)
        |    other.«untyped»rename("y")
        |    for value in values:
        |        pr«scope»int(value)  # «comment»
        |
        |total = 0
        |for item in [1, 2]:
        |    total = total + it«module_code»em
        |""".stripMargin
    val found = offered(Python, program, Set(KnownDependencies.math))
    assertEquals(failing(found, Map(
      "self" -> including("name", "rename"),
      "hinted" -> including("name", "rename"),
      "list" -> including("append", "pop"),
      "module" -> including("sqrt"),
      "untyped" -> exactly(),
      // Without a receiver: parameters, assigned names, loop targets, the module's names, imports, built-ins, keywords.
      "scope" -> both(including("server", "values", "other", "root", "value", "Server", "show", "math", "len", "abs",
        "for", "None"), excluding("self", "name", "rename")),
      "comment" -> exactly(),
      // Module code's names are those the module assigns.
      "module_code" -> both(including("total", "item", "show", "Server"), excluding("values", "server", "value"))
    )), Map.empty[String, Set[String]])
    // A method's signature leaves out self.
    assertEquals(found("hinted").find(_.name == "rename").map(_.detail), Some("(name: str): None"))
  }

  test("an operation of several names is offered by the one writers write, and its box takes calls by all of them") {
    Map(Java -> ("class Main { void run() { Robot.«robot»} }", "turnLeft", "linksDrehen"),
      Python -> ("from robot import Robot\nRobot.«robot»", "turn_left", "links_drehen")).foreach { case (language, (program, written, further)) =>
      val names = offered(language, program, Set(KnownDependencies.robot))("robot").map(_.name)
      assert(names.contains(written) && !names.contains(further), names)
      val turn = LibraryUmlClasses(language, KnownDependencies.robot).flatMap(_.members).filter(member => Set(written, further)(member.name))
      assertEquals(turn.map(member => member.name -> member.paths), Vector(written -> Set(Seq("Robot", written), Seq("Robot", further))))
    }
  }
}

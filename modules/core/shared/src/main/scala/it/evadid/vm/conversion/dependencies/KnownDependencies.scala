package it.evadid.vm.conversion.dependencies

import it.evadid.core.util.io.JsonText
import it.evadid.core.util.io.serializer.{Persisted, PersistedNames}
import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDependency, BeFunctionSignature, BeIntrinsic}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.code.controlStructures.BeForEach
import it.evadid.vm.types.BeDataType
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.modules.{ArduinoFunctionality, ListFunctionality, RobotFunctionality, SystemFunctionality}
import it.evadid.vm.conversion.javacode.JavaProgramParser
import it.evadid.core.util.io.serializer.DefaultSerializer
import upickle.default.ReadWriter

/** The libraries programs may depend on, and how printers and parsers treat their definitions.
  *
  * A program's state carries its dependencies; binding resolves library calls against them ([[provides]]): a call of a
  * library the program does not depend on belongs to its unknown dependency. A dependency is required when the program
  * calls a function with its intrinsic. Printers add the required imports and helpers, never a library's class, which
  * only a download holds ([[it.evadid.vm.conversion.writing.ProjectLayout]]); the parsing pipeline's first step masks a
  * library class by its name ([[ofJavaClass]]), whatever its body ([[it.evadid.vm.conversion.javacode.JavaLibraryClasses]]).
  */
object KnownDependencies {
  /** Python's `turtle` module; Java gets a generated class with the same static methods. */
  val turtle: BeDependency = BeDependency(BeEntityName.fromCodeString("Turtle"),
    Map(Python -> "import turtle", Java -> JavaTurtleLibrary.source), definedClasses = List(TurtleOperations.turtleClass))

  /** Reading the text behind a URL; Snap's `url` reporter provides it natively. */
  val fetchText: BeDependency = BeDependency(BeEntityName.fromUniversalNameInParts("fetch_text"), Map(
    Python ->
      """import urllib.request
        |
        |def fetch_text(url: str) -> str:
        |    return urllib.request.urlopen(url).read().decode("utf-8")""".stripMargin,
    Java ->
      """class Web {
        |    // Reads the text behind a URL.
        |    static String fetchText(String url) {
        |        try {
        |            java.net.http.HttpClient client = java.net.http.HttpClient.newHttpClient();
        |            java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder(java.net.URI.create(url)).build();
        |            return client.send(request, java.net.http.HttpResponse.BodyHandlers.ofString()).body();
        |        } catch (java.io.IOException | InterruptedException error) {
        |            throw new IllegalStateException("Cannot read " + url, error);
        |        }
        |    }
        |}""".stripMargin))

  /** Console output, to the output and the error stream (`System.out`, `System.err`, `print`). */
  val system: BeDependency = BeDependency(BeEntityName.fromLiteral("SystemFunctionality"), Map.empty,
    definedClasses = List(SystemFunctionality.library))

  /** The Arduino library ([[it.evadid.vm.modules.ArduinoFunctionality]]): Arduino C has it built in, Python and Java add
    * the class `Arduino` ([[ArduinoLibrary]]).
    */
  val arduino: BeDependency = BeDependency(BeEntityName.fromLiteral(ArduinoFunctionality.moduleName),
    Map(Python -> ArduinoLibrary.python, Java -> ArduinoLibrary.java), definedClasses = List(ArduinoFunctionality.library))

  /** The robot library ([[it.evadid.vm.modules.RobotFunctionality]]): Python and Java add the class `Robot`
    * ([[RobotLibrary]]).
    */
  val robot: BeDependency = BeDependency(BeEntityName.fromLiteral(RobotFunctionality.moduleName),
    Map(Python -> RobotLibrary.python, Java -> RobotLibrary.java), definedClasses = List(RobotFunctionality.library))

  /** Python prints to the error stream with `print(..., file=sys.stderr)`: a detail of printing, not a module. */
  private val pythonErrorStreamImport = "import sys"

  /** Python imports `sqrt` and `random`; Java has them in `java.lang.Math`, Snap as reporters. */
  val squareRoot: BeDependency = BeDependency(BeEntityName.fromUniversalNameInParts("sqrt"), Map(Python -> "from math import sqrt"))
  val random: BeDependency = BeDependency(BeEntityName.fromUniversalNameInParts("random"), Map(Python -> "from random import random"))

  val signedRemainderImport: BeDependency = BeDependency(BeEntityName.fromCodeString("math"), Map(Python -> "import math"))

  /** Java's built-in operations the language has no call of the same meaning for, in one class, so a downloaded project
    * shows at most one helper: reading input through one shared `Scanner`, as a single `Scanner` per run keeps the lines
    * it buffered; a random whole number; splitting at a literal separator, Python's `isalpha` and a text's characters; and
    * a table of rows that are changed on their own, which `Collections.nCopies` of a row does not give. Every program has
    * them; what a program has only when it depends on it ([[provides]]) is a class of its own (`Web`, `Turtle`).
    */
  val workbookHelper: BeDependency = BeDependency(BeEntityName.fromLiteral("WorkbookHelper"), Map(Java ->
    """class WorkbookHelper {
      |    private static final java.util.Scanner scanner = new java.util.Scanner(System.in);
      |
      |    /** Prints the prompt and reads one line of input. */
      |    static String readLine(String prompt) {
      |        System.out.print(prompt);
      |        return scanner.nextLine();
      |    }
      |
      |    /** A random whole number from start to end, both included. */
      |    static int randomBetween(int start, int end) {
      |        if (start > end) throw new IllegalArgumentException("The random interval must not be empty.");
      |        return (int) java.util.concurrent.ThreadLocalRandom.current().nextLong(start, (long) end + 1);
      |    }
      |
      |    /** The parts of a text between the separators. */
      |    static java.util.List<String> split(String text, String separator) {
      |        if (separator.isEmpty()) throw new IllegalArgumentException("The separator must not be empty.");
      |        return new java.util.ArrayList<>(java.util.Arrays.asList(text.split(java.util.regex.Pattern.quote(separator), -1)));
      |    }
      |
      |    /** Whether a text is not empty and holds only letters. */
      |    static boolean isLetters(String text) {
      |        for (String character : characters(text)) {
      |            if (!Character.isLetter(character.codePointAt(0))) return false;
      |        }
      |        return !text.isEmpty();
      |    }
      |
      |    /** The characters of a text, one by one. */
      |    static java.util.List<String> characters(String text) {
      |        java.util.List<String> characters = new java.util.ArrayList<>();
      |        for (int i = 0; i < text.length(); i += Character.charCount(text.codePointAt(i))) {
      |            characters.add(Character.toString(text.codePointAt(i)));
      |        }
      |        return characters;
      |    }
      |
      |    /** A table whose rows can be changed on their own. */
      |    static <T> java.util.List<java.util.List<T>> table(int rows, int columns, T value) {
      |        java.util.List<java.util.List<T>> table = new java.util.ArrayList<>();
      |        for (int row = 0; row < rows; row++) {
      |            table.add(new java.util.ArrayList<>(java.util.Collections.nCopies(columns, value)));
      |        }
      |        return table;
      |    }
      |}""".stripMargin))
  /** The Java call that gives a text's characters, which Java loops over ([[BeForEach]]). */
  val textCharacters: Seq[String] = Seq("WorkbookHelper", "characters")
  /** Python imports `randint`; Java has it in [[workbookHelper]]. */
  val randomInteger: BeDependency = BeDependency(BeEntityName.fromLiteral("RandomInteger"), Map(Python -> "from random import randint"))
  val listIndexOf: BeDependency = BeDependency(BeEntityName.fromLiteral("ListIndexOf"), Map(Python ->
    """def index_of(items, value):
      |    try:
      |        return items.index(value)
      |    except ValueError:
      |        return -1""".stripMargin))

  /** One library: its persisted name (an explicit literal, not derived from code), the intrinsics that need it, the
    * Python modules that provide it (importing one in any form, `import turtle`, `from turtle import *`, means that
    * library, not user code), the static method Java calls for its function, and its APIs ([[LibraryStubs]]).
    * `optional`: its intrinsics are the library's own, which a program has only when it depends on it ([[provides]]);
    * the other entries' intrinsics are language built-ins every program has. Entries are in registry order.
    */
  private final case class Entry(persistedName: String, dependency: BeDependency, intrinsics: Seq[BeIntrinsic] = Nil, pythonModules: Seq[String] = Nil,
      javaFunction: Option[Seq[String]] = None, stubs: Map[ProgrammingLanguage, Seq[LibraryStub]] = Map.empty, optional: Boolean = false)
    extends Persisted

  /** The libraries, saved by name; they are values, not singletons, so they are registered here. */
  private val registry: PersistedNames[Entry] = PersistedNames(Seq(
    Entry("Turtle", turtle, Seq(BeIntrinsic.Turtle), Seq("turtle"), stubs = Map(Python -> Seq(LibraryStub(LibraryStubs.pythonTurtle, Some("turtle")))),
      optional = true),
    Entry("FetchText", fetchText, Seq(BeIntrinsic.FetchText), javaFunction = Some(Seq("Web", "fetchText")),
      stubs = Map(Python -> Seq(LibraryStub(LibraryStubs.pythonFetchText, Some("fetch_text")))), optional = true),
    // Its Java class also gives a text's characters, which Java loops over (requiredBy).
    Entry("WorkbookHelper", workbookHelper, Seq(BeIntrinsic.TextSplit, BeIntrinsic.TextIsLetters, BeIntrinsic.ListTable, BeIntrinsic.ReadLine, BeIntrinsic.RandomInteger)),
    Entry("RandomInteger", randomInteger, Seq(BeIntrinsic.RandomInteger),
      stubs = Map(Python -> Seq(LibraryStub(LibraryStubs.pythonRandom, Some("random"))))),
    Entry("ListIndexOf", listIndexOf, Seq(BeIntrinsic.ListIndexOf)),
    // Python's `math` import, for `fmod`, `pi` and rounding half up.
    Entry("SignedRemainder", signedRemainderImport, Seq(BeIntrinsic.Pi, BeIntrinsic.RoundHalfUp),
      stubs = Map(Java -> Seq(LibraryStub(LibraryStubs.javaMath)), Python -> Seq(LibraryStub(LibraryStubs.pythonMath, Some("math"))))),
    Entry("System", system, Seq(BeIntrinsic.Print, BeIntrinsic.PrintErr, BeIntrinsic.PrintInline, BeIntrinsic.PrintInlineErr), Seq("sys"),
      stubs = Map(Java -> Seq(LibraryStub(LibraryStubs.javaSystem)), Python -> Seq(LibraryStub(LibraryStubs.pythonBuiltins, Some("builtins"))))),
    Entry("SquareRoot", squareRoot, Seq(BeIntrinsic.SquareRoot), Seq("math"),
      stubs = Map(Java -> Seq(LibraryStub(LibraryStubs.javaMath)), Python -> Seq(LibraryStub(LibraryStubs.pythonMath, Some("math"))))),
    Entry("Arduino", arduino, Seq(BeIntrinsic.Arduino), optional = true),
    Entry("Robot", robot, Seq(BeIntrinsic.Robot), optional = true),
    Entry("Random", random, Seq(BeIntrinsic.Random), Seq("random"),
      stubs = Map(Java -> Seq(LibraryStub(LibraryStubs.javaMath)), Python -> Seq(LibraryStub(LibraryStubs.pythonRandom, Some("random"))))),
  ))

  private def entries: Seq[Entry] = registry.all

  private def entry(dependency: BeDependency): Option[Entry] = entries.find(_.dependency eq dependency).orElse(entries.find(_.dependency == dependency))

  /** The libraries every program of `language` has, whatever its state names: Arduino C's own library. */
  def builtIn(language: ProgrammingLanguage): Set[BeDependency] = if language == AppLanguage.ArduinoC then Set(arduino) else Set.empty

  def providedByPythonModule(module: String): Option[BeDependency] = entries.find(_.pythonModules.contains(module)).map(_.dependency)

  /** `dependency`'s API in `language`, which class diagrams show: its stubs, or the classes it adds to a Java program
    * itself (the generated `Turtle`, `Web`, `WorkbookHelper`), whose code is at once their API and what an export writes.
    */
  def api(dependency: BeDependency, language: ProgrammingLanguage): Seq[LibraryStub] =
    entry(dependency).flatMap(_.stubs.get(language))
      .getOrElse(dependency.definition(language).filter(_ => language == Java).map(LibraryStub(_, exported = true)).toSeq)

  /** Java calls a library function as a static method of the class its definition adds. */
  def javaCall(intrinsic: BeIntrinsic): Option[String] =
    entries.find(_.intrinsics.contains(intrinsic)).flatMap(_.javaFunction).map(_.mkString("."))

  /** The shared function names of the qualified Java calls of library functions, e.g. `Web.fetchText` → `fetch_text`. */
  lazy val javaFunctionNames: Map[Seq[String], String] =
    entries.flatMap(entry => entry.javaFunction.map(_ -> entry.dependency.structureName.universalInterpretation())).toMap

  /** Every library, in registry order. */
  val all: Seq[BeDependency] = entries.map(_.dependency)

  /** The Python lines printed for libraries: their definitions and the error stream's import. */
  def pythonLibraryDefinitions: Seq[String] = all.flatMap(_.definition(Python)) :+ pythonErrorStreamImport

  /** The libraries an exercise can give its programs: turtle graphics, console output and reading a URL. */
  val libraries: Set[BeDependency] = Set(turtle, system, fetchText)

  /** The library whose own function `intrinsic` is ([[Entry.optional]]): a program has it only when it depends on it. */
  def libraryOf(intrinsic: BeIntrinsic): Option[BeDependency] =
    entries.find(entry => entry.optional && entry.intrinsics.contains(intrinsic)).map(_.dependency)

  /** Whether a program depending on `dependencies` has `intrinsic`: a library's own function when it depends on that
    * library ([[libraryOf]]), a language built-in (operators, `int`, `max`, `print`, …) always.
    */
  def provides(dependencies: Set[BeDependency], intrinsic: BeIntrinsic): Boolean = libraryOf(intrinsic).forall(dependencies.contains)

  /** Whether a program depending on `dependencies` has `function` ([[provides]] for its intrinsic). */
  def provides(dependencies: Set[BeDependency], function: BeFunctionSignature): Boolean = function.intrinsic.forall(provides(dependencies, _))

  /** The libraries whose functions `expression`'s calls bind to, in registry order. */
  def calledIn(expression: BeExpression): Seq[BeDependency] = {
    val calls = expression.subtree.collect { case call: BeFunctionCall => call }
    // The search inside a removal of the first equal item is Python's `xs.remove(v)`, written without `index_of`.
    val removalSearches = calls.flatMap(call => ListFunctionality.removal(call).collect { case ListFunctionality.Removal.First(_) => call.arguments.head })
    val used = calls.filterNot(call => removalSearches.exists(_ eq call)).flatMap(_.signature.intrinsic).toSet
    entries.filter(_.intrinsics.exists(used)).map(_.dependency)
  }

  /** The dependencies a program calls into, in registry order: [[calledIn]] and the helpers its operators and loops need
    * (Java loops over a text's characters with `WorkbookHelper.characters`).
    */
  def requiredBy(expression: BeExpression): Seq[BeDependency] = {
    val calls = expression.subtree.collect { case call: BeFunctionCall => call }
    val operators = calls.flatMap(_.operatorSymbol).toSet
    val textLoops = expression.subtree.exists {
      case loop: BeForEach => BeForEach.iteratesText(loop)
      case _ => false
    }
    (calledIn(expression) ++ Option.when(operators("fmod"))(signedRemainderImport) ++ Option.when(textLoops)(workbookHelper)).distinct
  }

  /** The class `dependency` is in Python when no Python module provides it (`Arduino`, `Robot`; the turtle is the module
    * `turtle`). As a Java library's class, it is the library's: writing never puts it into a program's text and
    * reading a file takes it out ([[it.evadid.vm.conversion.ProgrammingStateConverter.readState]]); runs bind it
    * ([[it.evadid.vm.conversion.ExecutionRecording]]) and a download adds it
    * ([[it.evadid.vm.conversion.writing.ProjectLayout]]).
    */
  def pythonClass(dependency: BeDependency): Option[String] =
    entry(dependency).filter(found => found.pythonModules.isEmpty && dependency.definedClasses.nonEmpty).flatMap(_ => dependency.definition(Python))

  /** The definitions `expression`'s libraries add in `language`: Java's classes, or the imports and helpers a Python
    * text starts with (without the libraries' classes, [[pythonClass]]).
    */
  def definitionsFor(expression: BeExpression, language: ProgrammingLanguage): Seq[String] =
    requiredBy(expression).filter(language != Python || pythonClass(_).isEmpty).flatMap(_.definition(language)) ++ Option.when(language == Python && expression.subtree.exists {
      case call: BeFunctionCall => call.signature.intrinsic.exists(SystemFunctionality.toErrorStream)
      case _ => false
    })(pythonErrorStreamImport)


  /** A registry library persists as its name (`"Turtle"`); any other definition (a teacher's, in an exercise) in full, as
    * the tree codec writes it. A name the registry does not hold fails here; a program's set of libraries leaves it out.
    */
  given ReadWriter[BeDependency] = upickle.default.readwriter[ujson.Value].bimap(
    dependency => entry(dependency).fold(upickle.default.writeJs[BeExpression](dependency)(using BeExpression.rw))(found => ujson.Str(found.persistedName)),
    {
      case ujson.Str(name) => registry.read(name).dependency
      case json => JsonText.read[BeExpression](json)(using BeExpression.rw) match {
        case dependency: BeDependency => dependency
        case other => throw IllegalArgumentException(s"${other.getClass.getSimpleName} is no dependency.")
      }
    })

  /** The class `dependency`'s Java definition adds (`Turtle`, `Web`, `WorkbookHelper`, …), named by the grammar's header
    * rule.
    */
  def javaClass(dependency: BeDependency): Option[String] =
    dependency.definition(Java).flatMap(JavaProgramParser.declaredType)

  /** A program's libraries persist by name, in one order for the answer's fingerprint
    * ([[it.evadid.core.util.io.serializer.DefaultSerializer.canonicalSet]]). Names the registry no longer holds (libraries
    * withdrawn since, such as `IeeeDivide` or `WorkbookMath`) are left out: the exercise supplies a program's libraries,
    * and its text names them only where it calls them. An answer read without them keeps the reference its feedback
    * uses ([[it.evadid.workbook.abstractions.InteractionFormat.Typed]]).
    */
  given ReadWriter[Set[BeDependency]] = {
    val canonical = DefaultSerializer.canonicalSet(upickle.default.readwriter[BeDependency])
    upickle.default.readwriter[ujson.Value].bimap[Set[BeDependency]](
      upickle.default.writeJs(_)(using canonical),
      json => JsonText.read(ujson.Arr.from(json.arr.filterNot {
        case ujson.Str(name) => registry.find(name).isEmpty
        case _ => false
      }))(using canonical))
  }

  /** The dependency whose Java definition declares the top-level class `name` (`Turtle`, `Web`, …). */
  def ofJavaClass(name: String): Option[BeDependency] = javaClasses.get(name)

  private lazy val javaClasses: Map[String, BeDependency] =
    all.flatMap(dependency => javaClass(dependency).map(_ -> dependency)).toMap
}

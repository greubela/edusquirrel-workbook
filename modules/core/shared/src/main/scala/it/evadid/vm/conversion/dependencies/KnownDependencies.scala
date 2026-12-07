package it.evadid.vm.conversion.dependencies

import it.evadid.vm.modules.TurtleFunctionality
import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineFunction, BeDependency, BeIntrinsic}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.modules.{ListFunctionality, SystemFunctionality}
import it.evadid.vm.conversion.layer.SourceText
import it.evadid.vm.conversion.intrinsics.OperatorIntrinsics
import it.evadid.vm.conversion.javacode.JavaProgramParser

/** The libraries programs may depend on, and how printers and parsers treat their definitions.
  *
  * A program's state carries its dependencies; binding resolves library calls against them ([[provides]]): a call of a
  * library the program does not depend on belongs to its unknown dependency. A dependency is required when the program
  * calls a function with its intrinsic. Printers add the required definitions; the parsing pipeline's first step masks a
  * library class by its name ([[ofJavaClass]]), whatever its body: students do not re-implement library behaviour (the
  * editor shows library classes read-only), so a program holding an older or changed copy gets the current library.
  */
object KnownDependencies {
  /** Python's `turtle` module; Java gets a generated class with the same static methods. */
  val turtle: BeDependency = BeDependency(BeEntityName.fromCodeString("Turtle"),
    Map(Python -> "import turtle", Java -> JavaTurtleLibrary.source), definedClasses = List(TurtleFunctionality.turtleClass))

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

  /** Python prints to the error stream with `print(..., file=sys.stderr)`: a detail of printing, not a module. */
  private val pythonErrorStreamImport = "import sys"

  /** Python imports `sqrt` and `random`; Java has them in `java.lang.Math`, Snap as reporters. */
  val squareRoot: BeDependency = BeDependency(BeEntityName.fromUniversalNameInParts("sqrt"), Map(Python -> "from math import sqrt"))
  val random: BeDependency = BeDependency(BeEntityName.fromUniversalNameInParts("random"), Map(Python -> "from random import random"))

  val ieeeDivide: BeDependency = BeDependency(BeEntityName.fromCodeString("ieeeDivide"), Map(Python ->
    """def ieee_divide(value, divisor):
      |    import math
      |    if divisor != 0:
      |        return value / divisor
      |    if value == 0 or math.isnan(value):
      |        return math.nan
      |    return math.copysign(math.inf, math.copysign(1.0, value) * math.copysign(1.0, divisor))""".stripMargin))

  val signedRemainderImport: BeDependency = BeDependency(BeEntityName.fromCodeString("math"), Map(Python -> "import math"))

  /** Java's arithmetic helper class ([[OperatorIntrinsics.javaArithmeticHelper]]). */
  val modulo: BeDependency = BeDependency(BeEntityName.fromCodeString("WorkbookMath"), Map(Java ->
    """class WorkbookMath {
      |    static double divide(double value, double divisor) {
      |        if (divisor == 0) throw new ArithmeticException("Division by zero.");
      |        return value / divisor;
      |    }
      |    static double floorDivide(double value, double divisor) {
      |        double rest = signedRemainder(value, divisor);
      |        double quotient = (value - rest) / divisor;
      |        if (rest != 0 && (rest < 0) != (divisor < 0)) quotient--;
      |        if (quotient == 0) return Math.copySign(0.0, value / divisor);
      |        double floor = Math.floor(quotient);
      |        return quotient - floor > 0.5 ? floor + 1 : floor;
      |    }
      |    static double signedRemainder(double value, double divisor) {
      |        if (divisor == 0) throw new ArithmeticException("Remainder by zero.");
      |        return value % divisor;
      |    }
      |    static double modulo(double value, double divisor) {
      |        if (divisor == 0) throw new ArithmeticException("Modulo by zero.");
      |        double rest = value % divisor;
      |        if (rest == 0) return Math.copySign(0.0, divisor);
      |        return (rest < 0) == (divisor < 0) ? rest : rest + divisor;
      |    }
      |}""".stripMargin))

  val textSplit: BeDependency = BeDependency(BeEntityName.fromLiteral("WorkbookText"), Map(Java ->
    """class WorkbookText {
      |    static java.util.List<String> split(String text, String separator) {
      |        if (separator.isEmpty()) throw new IllegalArgumentException("The separator must not be empty.");
      |        return new java.util.ArrayList<>(java.util.Arrays.asList(text.split(java.util.regex.Pattern.quote(separator), -1)));
      |    }
      |}""".stripMargin))
  val randomInteger: BeDependency = BeDependency(BeEntityName.fromLiteral("WorkbookRandom"), Map(
    Python -> "from random import randint",
    Java -> """class WorkbookRandom {
      |    static int between(int start, int end) {
      |        if (start > end) throw new IllegalArgumentException("The random interval must not be empty.");
      |        return (int) java.util.concurrent.ThreadLocalRandom.current().nextLong(start, (long) end + 1);
      |    }
      |}""".stripMargin))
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
  private final case class Entry(key: String, dependency: BeDependency, intrinsics: Seq[BeIntrinsic] = Nil, pythonModules: Seq[String] = Nil,
      javaFunction: Option[Seq[String]] = None, stubs: Map[ProgrammingLanguage, Seq[LibraryStub]] = Map.empty, optional: Boolean = false)

  private val entries: Seq[Entry] = Seq(
    Entry("Turtle", turtle, Seq(BeIntrinsic.Turtle), Seq("turtle"), stubs = Map(Python -> Seq(LibraryStub(LibraryStubs.pythonTurtle, Some("turtle")))),
      optional = true),
    Entry("FetchText", fetchText, Seq(BeIntrinsic.FetchText), javaFunction = Some(Seq("Web", "fetchText")),
      stubs = Map(Python -> Seq(LibraryStub(LibraryStubs.pythonFetchText, Some("fetch_text")))), optional = true),
    Entry("TextSplit", textSplit, Seq(BeIntrinsic.TextSplit)),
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
    Entry("Random", random, Seq(BeIntrinsic.Random), Seq("random"),
      stubs = Map(Java -> Seq(LibraryStub(LibraryStubs.javaMath)), Python -> Seq(LibraryStub(LibraryStubs.pythonRandom, Some("random"))))),
    Entry("WorkbookMath", modulo),
    Entry("IeeeDivide", ieeeDivide))

  private def entry(dependency: BeDependency): Option[Entry] = entries.find(_.dependency eq dependency).orElse(entries.find(_.dependency == dependency))

  def providedByPythonModule(module: String): Option[BeDependency] = entries.find(_.pythonModules.contains(module)).map(_.dependency)

  /** `dependency`'s API in `language`, which class diagrams show: its stubs, or the classes it adds to a Java program
    * itself (the generated `Turtle`, `Web`, `WorkbookMath`), whose code is at once their API and what an export writes.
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
  def provides(dependencies: Set[BeDependency], function: BeDefineFunction): Boolean = function.intrinsic.forall(provides(dependencies, _))

  /** The libraries whose functions `expression`'s calls bind to, in registry order. */
  def calledIn(expression: BeExpression): Seq[BeDependency] = {
    val calls = expression.subtree.collect { case call: BeFunctionCall => call }
    // The search inside a removal of the first equal item is Python's `xs.remove(v)`, written without `index_of`.
    val removalSearches = calls.flatMap(call => ListFunctionality.removal(call).collect { case ListFunctionality.Removal.First(_) => call.arguments.head })
    val used = calls.filterNot(call => removalSearches.exists(_ eq call)).flatMap(_.funcDef.intrinsic).toSet
    entries.filter(_.intrinsics.exists(used)).map(_.dependency)
  }

  /** The dependencies a program calls into, in registry order: [[calledIn]] and the helpers its operators need. */
  def requiredBy(expression: BeExpression): Seq[BeDependency] = {
    val calls = expression.subtree.collect { case call: BeFunctionCall => call }
    val operators = calls.filter(_.isOperator).map(_.funcDef.functionTypeInfo.displayName.universalInterpretation()).toSet
    calledIn(expression) ++
      Option.when(calls.exists(call => call.isOperator && OperatorIntrinsics.javaArithmeticHelper(call).isDefined))(modulo) ++ Option.when(operators("fmod"))(signedRemainderImport) ++
      Option.when(operators("quotient"))(ieeeDivide)
  }

  def definitionsFor(expression: BeExpression, language: ProgrammingLanguage): Seq[String] =
    requiredBy(expression).flatMap(_.definition(language)) ++ Option.when(language == Python && expression.subtree.exists {
      case call: BeFunctionCall => call.funcDef.intrinsic.exists(SystemFunctionality.toErrorStream)
      case _ => false
    })(pythonErrorStreamImport)


  /** A registry library persists as its name (`"Turtle"`); any other definition (a teacher's, in an exercise) in full, as
    * the tree codec writes it. A name the registry does not hold is malformed data and fails.
    */
  given upickle.default.ReadWriter[BeDependency] = upickle.default.readwriter[ujson.Value].bimap(
    dependency => entry(dependency).fold(upickle.default.writeJs[BeExpression](dependency)(using BeExpression.rw))(found => ujson.Str(found.key)),
    {
      case ujson.Str(key) => entries.find(_.key == key).map(_.dependency).getOrElse(throw IllegalArgumentException(s"Unknown dependency '$key'."))
      case json => upickle.default.read[BeExpression](json)(using BeExpression.rw) match {
        case dependency: BeDependency => dependency
        case other => throw IllegalArgumentException(s"${other.getClass.getSimpleName} is no dependency.")
      }
    })

  /** The class `dependency`'s Java definition adds (`Turtle`, `Web`, `WorkbookMath`, …), named by the grammar's header
    * rule.
    */
  def javaClass(dependency: BeDependency): Option[String] =
    dependency.definition(Java).flatMap(JavaProgramParser.declaredType)

  /** A program's libraries persist by name, in one order for the answer's fingerprint
    * ([[it.evadid.core.util.io.serializer.DefaultSerializer.canonicalSet]]).
    */
  given upickle.default.ReadWriter[Set[BeDependency]] =
    it.evadid.core.util.io.serializer.DefaultSerializer.canonicalSet(upickle.default.readwriter[BeDependency])

  /** The dependency whose Java definition declares the top-level class `name` (`Turtle`, `Web`, …). */
  def ofJavaClass(name: String): Option[BeDependency] = javaClasses.get(name)

  private lazy val javaClasses: Map[String, BeDependency] =
    all.flatMap(dependency => javaClass(dependency).map(_ -> dependency)).toMap
}

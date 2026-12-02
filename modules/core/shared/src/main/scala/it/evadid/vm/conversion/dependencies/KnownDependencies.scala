package it.evadid.vm.conversion.dependencies

import it.evadid.vm.modules.TurtleFunctionality
import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDependency, BeIntrinsic}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.binding.SymbolTable.{CurrentlyKnownStructures, ParseContext}
import it.evadid.vm.modules.SystemFunctionality
import it.evadid.vm.parsing.source.{SourceCalls, SourceText}
import it.evadid.vm.conversion.intrinsics.{IntrinsicSpellings, OperatorIntrinsics}

/** The libraries printed programs may need, and how printers and parsers treat their definitions.
  *
  * A dependency is required when the program calls a function with its intrinsic. Printers add the
  * required definitions; the parsing pipeline's first step masks a definition only when it matches exactly
  * (ignoring layout), so an edited copy stays an ordinary user definition.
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
    * Entries are in registry order.
    */
  private final case class Entry(key: String, dependency: BeDependency, intrinsics: Seq[BeIntrinsic] = Nil, pythonModules: Seq[String] = Nil,
      javaFunction: Option[Seq[String]] = None, stubs: Map[ProgrammingLanguage, Seq[LibraryStub]] = Map.empty)

  private val entries: Seq[Entry] = Seq(
    Entry("Turtle", turtle, Seq(BeIntrinsic.Turtle), Seq("turtle"), stubs = Map(Python -> Seq(LibraryStub(LibraryStubs.pythonTurtle, Some("turtle"))))),
    Entry("FetchText", fetchText, Seq(BeIntrinsic.FetchText), javaFunction = Some(Seq("Web", "fetchText")),
      stubs = Map(Python -> Seq(LibraryStub(LibraryStubs.pythonFetchText, Some("fetch_text"))))),
    Entry("TextSplit", textSplit, Seq(BeIntrinsic.TextSplit)),
    Entry("RandomInteger", randomInteger, Seq(BeIntrinsic.RandomInteger),
      stubs = Map(Python -> Seq(LibraryStub(LibraryStubs.pythonRandom, Some("random"))))),
    Entry("ListIndexOf", listIndexOf, Seq(BeIntrinsic.ListIndexOf)),
    // Python's `math` import, for `fmod`, `pi` and rounding half up.
    Entry("SignedRemainder", signedRemainderImport, Seq(BeIntrinsic.Pi, BeIntrinsic.RoundHalfUp),
      stubs = Map(Java -> Seq(LibraryStub(LibraryStubs.javaMath)), Python -> Seq(LibraryStub(LibraryStubs.pythonMath, Some("math"))))),
    Entry("System", system, Seq(BeIntrinsic.Print, BeIntrinsic.PrintErr), Seq("sys"),
      stubs = Map(Java -> Seq(LibraryStub(LibraryStubs.javaSystem)), Python -> Seq(LibraryStub(LibraryStubs.pythonBuiltins, Some("builtins"))))),
    Entry("SquareRoot", squareRoot, Seq(BeIntrinsic.SquareRoot), Seq("math"),
      stubs = Map(Java -> Seq(LibraryStub(LibraryStubs.javaMath)), Python -> Seq(LibraryStub(LibraryStubs.pythonMath, Some("math"))))),
    Entry("Random", random, Seq(BeIntrinsic.Random), Seq("random"),
      stubs = Map(Java -> Seq(LibraryStub(LibraryStubs.javaMath)), Python -> Seq(LibraryStub(LibraryStubs.pythonRandom, Some("random"))))),
    Entry("WorkbookMath", modulo),
    Entry("IeeeDivide", ieeeDivide))

  private def entry(dependency: BeDependency): Option[Entry] = entries.find(_.dependency eq dependency)

  private def byIntrinsic(intrinsic: BeIntrinsic): Option[BeDependency] = entries.find(_.intrinsics.contains(intrinsic)).map(_.dependency)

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

  /** The dependencies a program calls into, in registry order. */
  def requiredBy(expression: BeExpression): Seq[BeDependency] = {
    val calls = expression.subtree.collect { case call: BeFunctionCall => call }
    val used = calls.flatMap(_.funcDef.intrinsic).toSet
    val operators = calls.filter(_.isOperator).map(_.funcDef.functionTypeInfo.displayName.universalInterpretation()).toSet
    entries.filter(_.intrinsics.exists(used)).map(_.dependency) ++
      Option.when(calls.exists(call => call.isOperator && OperatorIntrinsics.javaArithmeticHelper(call).isDefined))(modulo) ++ Option.when(operators("fmod"))(signedRemainderImport) ++
      Option.when(operators("quotient"))(ieeeDivide)
  }

  def definitionsFor(expression: BeExpression, language: ProgrammingLanguage): Seq[String] =
    requiredBy(expression).flatMap(_.definition(language)) ++ Option.when(language == Python && expression.subtree.exists {
      case call: BeFunctionCall => call.funcDef.intrinsic.contains(BeIntrinsic.PrintErr)
      case _ => false
    })(pythonErrorStreamImport)


  /** The dependencies of `environment`'s libraries: what a program in it may use from the start. */
  def ofLibraries(environment: ProgrammingEnvironment): Set[BeDependency] =
    entries.filter(_.intrinsics.exists(intrinsic => environment.libraries.exists(_.intrinsics(intrinsic)))).map(_.dependency).toSet

  /** `dependencies` that `environment` provides, in registry order: the libraries a program's views show. */
  def providedIn(dependencies: Set[BeDependency], environment: ProgrammingEnvironment): Seq[BeDependency] =
    entries.filter(entry => dependencies.exists(_ eq entry.dependency) && entry.intrinsics.forall(environment.provides)).map(_.dependency)

  /** Dependencies persist by name; an unknown name fails. */
  given upickle.default.ReadWriter[BeDependency] = upickle.default.readwriter[String].bimap(
    dependency => entry(dependency).map(_.key)
      .getOrElse(throw IllegalArgumentException(s"Dependency ${dependency.structureName.universalInterpretation()} has no persisted name.")),
    key => entries.find(_.key == key).map(_.dependency).getOrElse(throw IllegalArgumentException(s"Unknown dependency '$key'.")))

  /** The dependencies `source` calls into, also when it does not compile: each written call binds as the parser binds
    * it in `environment` ([[it.evadid.vm.conversion.binding.SymbolTable.ParseContext.resolveFunction]]); Python imports
    * of a library's module count as well.
    */
  def detectedIn(source: String, language: ProgrammingLanguage, environment: ProgrammingEnvironment): Set[BeDependency] = {
    val context = ParseContext.initial(CurrentlyKnownStructures.fromKnown(environment.knownStructures), environment)
    val calls = SourceCalls.of(source, python = language == Python).map { call =>
      val written = IntrinsicSpellings.sharedName(language, call.path, call.arity).getOrElse(call.path.mkString("."))
      context.resolveFunction(written, call.arity)._1
    }
    val called = calls.flatMap(_.intrinsic).flatMap(byIntrinsic)
    val imported = if language == Python then SourceCalls.pythonImports(source).flatMap(providedByPythonModule) else Nil
    (called ++ imported).toSet
  }

  /** The dependency whose Java definition `classSource` is verbatim, ignoring layout. */
  def ofJavaDefinition(classSource: String): Option[BeDependency] = javaDefinitions.get(SourceText.compact(classSource))

  /** Whether `classSource` is a dependency's Java definition verbatim, ignoring layout. */
  def isJavaDefinition(classSource: String): Boolean = ofJavaDefinition(classSource).nonEmpty

  private lazy val javaDefinitions: Map[String, BeDependency] =
    all.flatMap(dependency => dependency.definition(Java).map(SourceText.compact(_) -> dependency)).toMap
}

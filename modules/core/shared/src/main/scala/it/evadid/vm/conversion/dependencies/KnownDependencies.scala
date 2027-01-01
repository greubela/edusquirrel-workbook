package it.evadid.vm.conversion.dependencies

import it.evadid.core.util.io.JsonText
import it.evadid.core.util.io.serializer.{Persisted, PersistedNames}
import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDependency, BeFunctionSignature, BeIntrinsic, LibraryFile}
import it.evadid.vm.code.defining.LibraryFile.Origin
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.types.BeDataType
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.modules.{ArduinoFunctionality, ListFunctionality, RobotFunctionality, SystemFunctionality}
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
  private def python(name: String, text: String, origin: Origin): (ProgrammingLanguage, Seq[LibraryFile]) = Python -> Seq(LibraryFile(name, text, origin))

  private def java(name: String, text: String, origin: Origin = Origin.Delivered): (ProgrammingLanguage, Seq[LibraryFile]) = Java -> Seq(LibraryFile(name, text, origin))

  /** Python's `turtle` module; Java gets a class with the same static methods. */
  val turtle: BeDependency = BeDependency(BeEntityName.fromCodeString("Turtle"),
    Map(python("turtle", LibraryTexts.Python.turtle, Origin.Imported), java("Turtle", LibraryTexts.Java.Turtle)), definedClasses = List(TurtleOperations.turtleClass))

  /** Reading the text behind a URL; Snap's `url` reporter provides it natively. */
  val fetchText: BeDependency = BeDependency(BeEntityName.fromUniversalNameInParts("fetch_text"),
    Map(python("web", LibraryTexts.Python.web, Origin.Always), java("Web", LibraryTexts.Java.Web)))

  /** Console output, to the output and the error stream (`System.out`, `System.err`, `print`). */
  val system: BeDependency = BeDependency(BeEntityName.fromLiteral("SystemFunctionality"),
    Map(python("builtins", LibraryTexts.Python.builtins, Origin.Always), java("System", LibraryTexts.Java.System, Origin.Always)),
    definedClasses = List(SystemFunctionality.library))

  /** Python's output streams, which `print(…, file=sys.stderr)` names. */
  val streams: BeDependency = BeDependency(BeEntityName.fromLiteral("sys"), Map(python("sys", LibraryTexts.Python.sys, Origin.Imported)))

  /** The Arduino library ([[it.evadid.vm.modules.ArduinoFunctionality]]): Arduino C has it built in, Python and Java add
    * the class `Arduino`, whose commands do nothing but wait for `delay`, whose reads answer 0 and whose `millis` the time
    * since the program started. The board is simulated only where the program runs in the workbook.
    */
  val arduino: BeDependency = BeDependency(BeEntityName.fromLiteral(ArduinoFunctionality.moduleName),
    Map(python("arduino", LibraryTexts.Python.arduino, Origin.Delivered), java("Arduino", LibraryTexts.Java.Arduino)), definedClasses = List(ArduinoFunctionality.library))

  /** The robot library ([[it.evadid.vm.modules.RobotFunctionality]]): Python and Java add the class `Robot`, whose commands do
    * nothing and whose queries answer false, under their English and their German names. The world is simulated only where
    * the program runs in the workbook.
    */
  val robot: BeDependency = BeDependency(BeEntityName.fromLiteral(RobotFunctionality.moduleName),
    Map(python("robot", LibraryTexts.Python.robot, Origin.Delivered), java("Robot", LibraryTexts.Java.Robot)), definedClasses = List(RobotFunctionality.library))

  /** Python prints to the error stream with `print(..., file=sys.stderr)`: a detail of printing, not a module. */
  private val pythonErrorStreamImport = "import sys"

  private val math = Map(python("math", LibraryTexts.Python.math, Origin.Imported), java("Math", LibraryTexts.Java.Math, Origin.Always))
  private val randomNumbers = Map(python("random", LibraryTexts.Python.random, Origin.Imported), java("Math", LibraryTexts.Java.Math, Origin.Always))

  /** Python imports `sqrt` and `random`; Java has them in `java.lang.Math`, Snap as reporters. */
  val squareRoot: BeDependency = BeDependency(BeEntityName.fromUniversalNameInParts("sqrt"), math)
  val random: BeDependency = BeDependency(BeEntityName.fromUniversalNameInParts("random"), randomNumbers)

  val signedRemainderImport: BeDependency = BeDependency(BeEntityName.fromCodeString("math"), math)

  /** Java's built-in operations the language has no call of the same meaning for, in one class, so a downloaded project
    * shows at most one helper. Every program has them; what a program has only when it depends on it ([[provides]]) is a
    * class of its own (`Web`, `Turtle`).
    */
  val workbookHelper: BeDependency = BeDependency(BeEntityName.fromLiteral("WorkbookHelper"), Map(java("WorkbookHelper", LibraryTexts.Java.WorkbookHelper)))

  /** Python imports `randint`; Java has it in [[workbookHelper]]. */
  val randomInteger: BeDependency = BeDependency(BeEntityName.fromLiteral("RandomInteger"), randomNumbers - Java)
  val listIndexOf: BeDependency = BeDependency(BeEntityName.fromLiteral("ListIndexOf"), Map.empty)

  /** One library: its persisted name (an explicit literal, not derived from code), the intrinsics that need it, the
    * Python modules that provide it (importing one in any form, `import turtle`, `from turtle import *`, means that
    * library, not user code), and the lines a Python text that uses it starts with.
    * `optional`: its intrinsics are the library's own, which a program has only when it depends on it ([[provides]]);
    * the other entries' intrinsics are language built-ins every program has. Entries are in registry order.
    */
  private final case class Entry(persistedName: String, dependency: BeDependency, intrinsics: Seq[BeIntrinsic] = Nil, pythonModules: Seq[String] = Nil,
      pythonLines: Option[String] = None, optional: Boolean = false)
    extends Persisted

  /** The libraries, saved by name; they are values, not singletons, so they are registered here. */
  private val registry: PersistedNames[Entry] = PersistedNames(Seq(
    Entry("Turtle", turtle, Seq(BeIntrinsic.Turtle), Seq("turtle"), Some("import turtle"), optional = true),
    Entry("FetchText", fetchText, Seq(BeIntrinsic.FetchText), pythonLines = Some(LibraryTexts.Python.web.trim), optional = true),
    Entry("WorkbookHelper", workbookHelper, Seq(BeIntrinsic.TextSplit, BeIntrinsic.TextCharacters, BeIntrinsic.TextIsLetters, BeIntrinsic.ListTable, BeIntrinsic.ReadLine, BeIntrinsic.RandomInteger)),
    Entry("RandomInteger", randomInteger, Seq(BeIntrinsic.RandomInteger), pythonLines = Some("from random import randint")),
    Entry("ListIndexOf", listIndexOf, Seq(BeIntrinsic.ListIndexOf), pythonLines = Some(
      """def index_of(items, value):
        |    try:
        |        return items.index(value)
        |    except ValueError:
        |        return -1""".stripMargin)),
    // Python's `math` import, for `fmod`, `pi` and rounding half up.
    Entry("SignedRemainder", signedRemainderImport, Seq(BeIntrinsic.Pi, BeIntrinsic.RoundHalfUp), pythonLines = Some("import math")),
    Entry("System", system, Seq(BeIntrinsic.Print, BeIntrinsic.PrintErr, BeIntrinsic.PrintInline, BeIntrinsic.PrintInlineErr)),
    Entry("Streams", streams, pythonModules = Seq("sys")),
    Entry("SquareRoot", squareRoot, Seq(BeIntrinsic.SquareRoot), Seq("math"), Some("from math import sqrt")),
    Entry("Arduino", arduino, Seq(BeIntrinsic.Arduino), optional = true),
    Entry("Robot", robot, Seq(BeIntrinsic.Robot), optional = true),
    Entry("Random", random, Seq(BeIntrinsic.Random), Seq("random"), Some("from random import random"))))

  private def entries: Seq[Entry] = registry.all

  private def entry(dependency: BeDependency): Option[Entry] = entries.find(_.dependency eq dependency).orElse(entries.find(_.dependency == dependency))

  /** The libraries every program of `language` has, whatever its state names: Arduino C's own library. */
  def builtIn(language: ProgrammingLanguage): Set[BeDependency] = if language == AppLanguage.ArduinoC then Set(arduino) else Set.empty

  def providedByPythonModule(module: String): Option[BeDependency] = entries.find(_.pythonModules.contains(module)).map(_.dependency)

  /** Every library, in registry order. */
  val all: Seq[BeDependency] = entries.map(_.dependency)

  /** The Python lines printed for libraries: their definitions and the error stream's import. */
  def pythonLibraryDefinitions: Seq[String] = entries.flatMap(_.pythonLines) ++ all.flatMap(pythonClass) :+ pythonErrorStreamImport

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

  /** The dependencies a program calls into, in registry order: [[calledIn]] and the helper its operators need. */
  def requiredBy(expression: BeExpression): Seq[BeDependency] = {
    val calls = expression.subtree.collect { case call: BeFunctionCall => call }
    val operators = calls.flatMap(_.operatorSymbol).toSet
    (calledIn(expression) ++ Option.when(operators("fmod"))(signedRemainderImport)).distinct
  }

  /** The class `dependency` is in Python when no Python module provides it (`Arduino`, `Robot`; the turtle is the module
    * `turtle`). As a Java library's class, it is the library's: writing never puts it into a program's text and
    * reading a file takes it out ([[it.evadid.vm.conversion.ProgrammingStateConverter.readState]]); runs bind it
    * ([[it.evadid.vm.conversion.ExecutionRecording]]) and a download adds it
    * ([[it.evadid.vm.conversion.writing.ProjectLayout]]).
    */
  def pythonClass(dependency: BeDependency): Option[String] = dependency.delivered(Python).map(_.text.trim).headOption

  /** The imports and helpers a Python text starts with for the libraries `expression` calls (without the libraries'
    * classes, [[pythonClass]]).
    */
  def pythonLines(expression: BeExpression): Seq[String] =
    requiredBy(expression).flatMap(entry).flatMap(_.pythonLines) ++ Option.when(expression.subtree.exists {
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

  /** The class `dependency` adds to a Java program (`Turtle`, `Web`, `WorkbookHelper`, …), its file's name. */
  def javaClass(dependency: BeDependency): Option[String] = dependency.delivered(Java).map(_.name).headOption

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

  /** The dependency that adds the class `name` (`Turtle`, `Web`, …). */
  def ofJavaClass(name: String): Option[BeDependency] = javaClasses.get(name)

  private lazy val javaClasses: Map[String, BeDependency] =
    all.flatMap(dependency => javaClass(dependency).map(_ -> dependency)).toMap
}

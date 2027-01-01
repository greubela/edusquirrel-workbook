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
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.modules.{ArduinoFunctionality, RobotFunctionality, SystemFunctionality}
import it.evadid.core.util.io.serializer.DefaultSerializer
import upickle.default.ReadWriter

/** The libraries programs may depend on, and how printers and parsers treat their definitions.
  *
  * A program's state carries its dependencies; binding resolves library calls against them ([[provides]]): a call of a
  * library the program does not depend on belongs to its unknown dependency. What a text uses of the libraries its own
  * names say ([[LibraryFilesUsed]]): printers add the imports, a download the files.
  */
object KnownDependencies {
  private def python(name: String, text: String, origin: Origin): (ProgrammingLanguage, Seq[LibraryFile]) = Python -> Seq(LibraryFile(name, text, origin))

  private def java(name: String, text: String, origin: Origin = Origin.Delivered): (ProgrammingLanguage, Seq[LibraryFile]) = Java -> Seq(LibraryFile(name, text, origin))

  /** Python's `turtle` module; Java gets a class with the same static methods. */
  val turtle: BeDependency = BeDependency(BeEntityName.fromCodeString("Turtle"),
    Map(python("turtle", LibraryTexts.Python.turtle, Origin.Imported), java("Turtle", LibraryTexts.Java.Turtle)), definedClasses = List(TurtleOperations.turtleClass))

  /** Reading the text behind a URL; Snap's `url` reporter provides it natively. */
  val fetchText: BeDependency = BeDependency(BeEntityName.fromUniversalNameInParts("fetch_text"),
    Map(python("web", LibraryTexts.Python.web, Origin.Delivered), java("Web", LibraryTexts.Java.Web)))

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

  /** The robot library ([[it.evadid.vm.modules.RobotFunctionality]]): Python and Java add the class `Robot`, whose commands,
    * under their English and their German names, change a world that a window shows. Its parts are that world with its rules,
    * the window and the start world ([[RobotStartWorld]]). In the workbook the program runs in the simulated world instead.
    */
  val robot: BeDependency = BeDependency(BeEntityName.fromLiteral(RobotFunctionality.moduleName),
    Map(
      Python -> Seq(LibraryFile("robot", LibraryTexts.Python.robot, Origin.Delivered, Seq(
        LibraryFile("robot_world", LibraryTexts.Python.robot_world, Origin.Delivered),
        LibraryFile("robot_window", LibraryTexts.Python.robot_window, Origin.Delivered),
        RobotStartWorld.python))),
      Java -> Seq(LibraryFile("Robot", LibraryTexts.Java.Robot, Origin.Delivered, Seq(
        LibraryFile("RobotWorld", LibraryTexts.Java.RobotWorld, Origin.Delivered),
        LibraryFile("RobotWindow", LibraryTexts.Java.RobotWindow, Origin.Delivered),
        RobotStartWorld.java)))), definedClasses = List(RobotFunctionality.library))

  /** Mathematical functions and constants. */
  val math: BeDependency = BeDependency(BeEntityName.fromLiteral("math"),
    Map(python("math", LibraryTexts.Python.math, Origin.Imported), java("Math", LibraryTexts.Java.Math, Origin.Always)))

  /** Random numbers, which Java has in `Math`, too. */
  val random: BeDependency = BeDependency(BeEntityName.fromLiteral("random"),
    Map(python("random", LibraryTexts.Python.random, Origin.Imported), java("Math", LibraryTexts.Java.Math, Origin.Always)))

  /** Built-in operations a language has no call of the same meaning for, in one file, so a downloaded project shows at
    * most one helper. Every program has them; what a program has only when it depends on it ([[provides]]) is a file of its
    * own (`Web`, `Turtle`).
    */
  val workbookHelper: BeDependency = BeDependency(BeEntityName.fromLiteral("WorkbookHelper"),
    Map(python("workbook_helper", LibraryTexts.Python.workbook_helper, Origin.Delivered), java("WorkbookHelper", LibraryTexts.Java.WorkbookHelper)))

  /** One library: its persisted name (an explicit literal, not derived from code) and the intrinsics its functions have where
    * they are its own, which a program has only when it depends on it ([[provides]]); what the other libraries offer every
    * program has. Entries are in registry order.
    */
  private final case class Entry(persistedName: String, dependency: BeDependency, own: BeIntrinsic*) extends Persisted

  /** The libraries, saved by name; they are values, not singletons, so they are registered here. */
  private val registry: PersistedNames[Entry] = PersistedNames(Seq(
    Entry("Turtle", turtle, BeIntrinsic.Turtle, BeIntrinsic.TurtleDone),
    Entry("FetchText", fetchText, BeIntrinsic.FetchText),
    Entry("WorkbookHelper", workbookHelper),
    Entry("Math", math),
    Entry("Random", random),
    Entry("System", system),
    Entry("Streams", streams),
    Entry("Arduino", arduino, BeIntrinsic.Arduino),
    Entry("Robot", robot, BeIntrinsic.Robot)))

  private def entries: Seq[Entry] = registry.all

  private def entry(dependency: BeDependency): Option[Entry] = entries.find(_.dependency eq dependency).orElse(entries.find(_.dependency == dependency))

  /** The libraries every program of `language` has, whatever its state names: Arduino C's own library. */
  def builtIn(language: ProgrammingLanguage): Set[BeDependency] = if language == AppLanguage.ArduinoC then Set(arduino) else Set.empty

  /** Every library, in registry order. */
  val all: Seq[BeDependency] = entries.map(_.dependency)

  /** The libraries an exercise can give its programs: turtle graphics, console output and reading a URL. */
  val libraries: Set[BeDependency] = Set(turtle, system, fetchText)

  /** The library whose own function `intrinsic` is ([[Entry.own]]): a program has it only when it depends on it. */
  def libraryOf(intrinsic: BeIntrinsic): Option[BeDependency] = entries.find(_.own.contains(intrinsic)).map(_.dependency)

  /** Whether a program depending on `dependencies` has `intrinsic`: a library's own function when it depends on that
    * library ([[libraryOf]]), a language built-in (operators, `int`, `max`, `print`, …) always.
    */
  def provides(dependencies: Set[BeDependency], intrinsic: BeIntrinsic): Boolean = libraryOf(intrinsic).forall(dependencies.contains)

  /** Whether a program depending on `dependencies` has `function` ([[provides]] for its intrinsic). */
  def provides(dependencies: Set[BeDependency], function: BeFunctionSignature): Boolean = function.intrinsic.forall(provides(dependencies, _))

  /** The libraries whose own functions ([[libraryOf]]) `expression` calls, in registry order. */
  def calledIn(expression: BeExpression): Seq[BeDependency] = {
    val called = expression.subtree.collect { case call: BeFunctionCall => call.signature.intrinsic }.flatten.toSet.flatMap(libraryOf)
    all.filter(called)
  }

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
}

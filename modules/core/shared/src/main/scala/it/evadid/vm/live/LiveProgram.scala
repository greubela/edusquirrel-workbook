package it.evadid.vm.live

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{GeneratedConstructor, Lineage, ParameterDeclaration}
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ModuleIdPathBased, SourceKind, TextBasedProgramModule}
import it.evadid.vm.editing.text.PythonMethodEditing
import it.evadid.vm.execution.{ExecutionLimits, ProgramEngine, ProgramRecording, ProgramRunRecord, ProgramRunRequest, ProgramStop, RunnableProgram}
import it.evadid.vm.state.ProgrammingStateTextBased
import it.evadid.vm.uml.{UmlClass, UmlClassDiagram, UmlMember, UmlRelation, UmlVisibility}

/** The live mode's program: the Python program `answer` followed by the `script`, a program of one module holding a
  * line for each action the learner clicked ([[LiveCall.line]]: `abc = MyClass()`, `abc.doStuff(3)`). No interpreter
  * stays alive between two clicks: running [[state]] from its start gives the state shown ([[LiveState]]). So the
  * program itself runs first (its main method too, which its runs start), then the script.
  */
final case class LiveProgram(answer: ProgrammingStateTextBased, script: ProgrammingStateTextBased = LiveProgram.emptyScript) {
  /** The program's own classes and functions with what the live mode can call of them. */
  lazy val diagram: UmlClassDiagram = ProgrammingStateConverter.umlDiagram(answer).editable

  private def lines: Vector[String] = LiveProgram.linesOf(script)

  /** The program that runs: the answer's modules, the call of a main method the answer does not call itself, then the
    * script as the last module.
    */
  lazy val state: ProgrammingStateTextBased = {
    // A run calls such a main after the last file; here that would be after the script.
    val main = RunnableProgram.mainsOf(answer).headOption.filterNot(_.called)
    val modules = main.fold(answer.modules)(entry => answer.modules :+ LiveProgram.module(freeModule("start"), entry.calledAfter("")))
    answer.copy(modules = if lines.isEmpty then modules else modules :+ scriptModule)
  }

  /** The script as the module that runs last. */
  private lazy val scriptModule: TextBasedProgramModule = LiveProgram.module(freeModule("live"), script.moduleTexts.mkString)

  /** `line` added to the script. */
  def adding(line: String): LiveProgram = copy(script = LiveProgram.scriptOf(lines :+ line))

  /** The call creating an object of `umlClass`, by the nearest constructor it has or inherits, written or generated;
    * none for module code, for a class with abstract methods and where a generated constructor's parameters are not read.
    */
  def creation(umlClass: UmlClass): Option[LiveCall] =
    Option.unless(isModule(umlClass) || methods(umlClass).exists(_._2.isAbstract)) {
      val owners = lineage(umlClass)
      owners.find(owner => owner.generated.nonEmpty || owner.functions.exists(_.name == "__init__"))
        .fold(Some(Vector.empty))(owner => owner.functions.find(_.name == "__init__").map(_.parameters).orElse(generated(owner)))
    }.flatten.map(declared =>
      LiveCall(umlClass.name, declared.map(_.text).mkString(s"${umlClass.name}(", ", ", ")"), declared, LiveCall.Gives.Object))

  /** The calls `umlClass` offers without an object: a class's static methods, module code's functions. */
  def staticCalls(umlClass: UmlClass): Vector[LiveCall] =
    if isModule(umlClass) then umlClass.functions.filter(offered).map(member => LiveCall.of(member.name, member)).toVector
    else umlClass.functions.filter(member => member.isStatic && offered(member)).map(member => LiveCall.of(s"${umlClass.name}.${member.name}", member)).toVector

  /** The calls the object `found` offers, by the class defining them: its own class first, then those it inherits from,
    * without the methods a class before them overrides.
    */
  def callsOn(found: LiveState.LiveObject): Vector[(String, Vector[LiveCall])] =
    diagram.classes.find(_.name == found.instance.className).toVector.flatMap(methods).filter((_, member) => offered(member))
      .foldLeft(Vector.empty[(String, Vector[LiveCall])]) { case (groups, (owner, member)) =>
        val call = LiveCall.of(s"${found.name}.${member.name}", member)
        groups.lastOption.filter(_._1 == owner).fold(groups :+ (owner -> Vector(call)))((_, calls) => groups.init :+ (owner -> (calls :+ call)))
      }

  /** The line taking the object `found` off the bench: its name, not the object other names may still hold. */
  def removal(found: LiveState.LiveObject): String = s"del ${found.name}"

  /** The line of the script that stopped `run`, a run of this program: one that fits the answer no more after a change. */
  def failedLine(run: ProgramRunRecord): Option[String] = run match {
    case stepped: ProgramRunRecord.Stepped if !run.completed =>
      stepped.steps.lastOption.flatMap(_.frames.headOption).map(_.at).filter(_.file == scriptModule.id.name).flatMap(at => lines.lift(at.line - 1))
    case _ => None
  }

  /** The parameters of the constructor Python generates for `umlClass`: its bases' fields first; none if one is not read. */
  private def generated(umlClass: UmlClass): Option[Vector[ParameterDeclaration]] =
    lineage(umlClass).reverse.flatMap(_.generated).foldLeft(Option(Vector.empty[ParameterDeclaration])) {
      case (Some(found), GeneratedConstructor.Of(fields)) => Some(fields.foldLeft(found)((known, next) =>
        if known.exists(_.name == next.name) then known.map(field => if field.name == next.name then next else field) else known :+ next))
      case _ => None
    }

  private def isModule(umlClass: UmlClass): Boolean = umlClass.sourceKey == PythonMethodEditing.module

  private def offered(member: UmlMember): Boolean = member.visibility == UmlVisibility.Public && !member.isProperty && !member.name.startsWith("__")

  /** `umlClass` and the program's classes it inherits from, nearest first. */
  private def lineage(umlClass: UmlClass): Vector[UmlClass] = Lineage.of(umlClass, _.name, next =>
    diagram.relations.filter(relation => relation.from == next.name && relation.kind == UmlRelation.Kind.Inheritance)
      .flatMap(relation => diagram.classes.find(_.name == relation.to)))

  /** The methods of `umlClass` with the class defining each, inherited ones last, without overridden ones. */
  private def methods(umlClass: UmlClass): Vector[(String, UmlMember)] =
    lineage(umlClass).flatMap(owner => owner.functions.map(owner.name -> _)).distinctBy(_._2.name)

  /** A module name that no module of the answer has. */
  private def freeModule(wished: String): String =
    LiveState.numbered(wished, answer.modules.flatMap(_.id.importedAs).toSet)
}

object LiveProgram {
  /** The script before the first click. */
  val emptyScript: ProgrammingStateTextBased = scriptOf(Vector.empty)

  /** The run that gives a live program's state: on the page's shared worker, which keeps Python loaded, so that a
    * click is answered at once; an endless loop ends there by its time limit. It records only the final state. `randomSeed` repeats the program's random numbers at each click, so what the learner sees changes
    * only by what they clicked.
    */
  def request(randomSeed: Int): ProgramRunRequest = ProgramRunRequest(limits = ExecutionLimits.shared, recording = ProgramRecording.End,
    engine = ProgramEngine.Pyodide, stop = ProgramStop.Limits, randomSeed = Some(randomSeed))

  /** The lines of `script`, one per action. */
  def linesOf(script: ProgrammingStateTextBased): Vector[String] = script.moduleTexts.flatMap(_.linesIterator)

  /** `script` without its last action. */
  def undone(script: ProgrammingStateTextBased): ProgrammingStateTextBased = scriptOf(linesOf(script).dropRight(1))

  private def scriptOf(lines: Vector[String]): ProgrammingStateTextBased =
    ProgrammingStateTextBased(Vector(module("live", lines.map(_ + "\n").mkString)), Set.empty)

  private def module(name: String, text: String): TextBasedProgramModule =
    TextBasedProgramModule(ModuleIdPathBased(s"$name.${SourceKind.PythonModule.extension}"), ModuleFormat(SourceKind.PythonModule, ModuleEncoding.Source), text)
}

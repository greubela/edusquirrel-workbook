package it.evadid.vm.editing.commits

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.core.datastructures.uml.{UmlClass, UmlClassDiagram, UmlEntityKey}
import it.evadid.vm.conversion.{AtomarModules, ProgrammingStateConverter}
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.layer.{FunctionDeclaration, PipelineResult, StructurePath}
import it.evadid.vm.conversion.project.{ModuleId, ModuleIdUuidBased, SourceKind, TextBasedProgramModule}
import it.evadid.vm.editing.text.{ProgramOwners, PythonMethodEditing}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.{ConvertibleToProgrammingState, ProgrammingState, ProgrammingStateTextBased, PseudoProgrammingState}
import it.evadid.vm.state.ProgrammingStateTextBased.SingleModule
import it.evadid.core.util.io.serializer.DefaultSerializer
import upickle.default.*

import scala.collection.immutable.VectorMap
import it.evadid.vm.conversion.views.CodeCompletion

/** What a code component editor holds locally while it is shown: the committed answer (`fullProgram`, the editor's
  * modules), the module it edits (`focus`), the definition its editor shows (`currentlyShowing`, the whole program in
  * UML Mode) and the drafts not yet committed, keyed by the paths of the definitions they replace in the focused
  * module ([[ProgramCommits.Drafts]]). Keystrokes change only the drafts; commits ([[ProgramCommits.automatic]],
  * [[ProgramCommits.forced]]) move them into `fullProgram` and the central answer.
  *
  * The editors edit one module at a time ([[focused]]); the class diagram shows the classes of all modules
  * ([[diagram]]), and choosing one of another module focuses that module ([[focusedOn]], once its drafts are
  * committed). A commit writes the focused module back in place: a commit whose text no longer defines the one class
  * it removes but one new class renames the module, whose path follows the class ([[ModuleId.renamed]]); a path another
  * module has is refused and named by `clashing`. Classes a commit adds to a Java module get modules of their own
  * ([[splitOff]]).
  *
  * The structure editors read and change it as owners ([[owners]]: Java's classes, Python's classes and module), as
  * they show them: drafts keep the text as written.
  *
  * It is no programming state: converting it commits its drafts (a pipeline step,
  * [[it.evadid.vm.conversion.ProgrammingStateConverter.convert]]). Held as an answer
  * ([[PseudoProgrammingState.of]]), it is only ever a TEMPORARY one: the drafts a forced commit leaves, kept across a
  * reload ([[opened]]).
  */
final case class CodeComponentEditorState(fullProgram: ProgrammingStateTextBased, focus: ModuleId, currentlyShowing: StructurePath,
    uncommittedChanges: ProgramCommits.Drafts, clashing: Option[String] = None) extends ConvertibleToProgrammingState.CodeEditorState {
  require(fullProgram.modules.exists(_.id == focus), s"The focused module ${focus.name} is one of the program's.")

  /** Where the focused module is in the program's module order. */
  private lazy val focusIndex: Int = fullProgram.modules.indexWhere(_.id == focus)

  /** The focused module as a program of its own, with the program's libraries: what the drafts are keyed in. */
  lazy val focused: SingleModule = fullProgram.singleModules(focusIndex)

  /** The owners as the editors show them: the focused module's, committed, with the drafts in place
    * ([[ProgramCommits.shown]]).
    */
  lazy val owners: ProgramOwners.Owners =
    if uncommittedChanges.isEmpty then focused.owners else ProgramCommits.shown(focused, uncommittedChanges)

  /** The shown classes: Java's owners; Python's owners without the module. */
  lazy val definedClasses: VectorMap[BeEntityName, String] = VectorMap.from(owners.filterNot(_._1 == PythonMethodEditing.module))

  /** The shown module code (Python's, a `.jsh` module's loose statements); empty for a Java compilation unit. */
  def mainScript: String = owners.find(_._1 == PythonMethodEditing.module).fold("")(_._2)

  /** Whether the focused module holds module code ([[ProgrammingStateTextBased.holdsModuleCode]]). */
  def holdsModuleCode: Boolean = focused.holdsModuleCode

  /** The focused module as shown, drafts included: what the code editors show. */
  lazy val program: SingleModule = ProgramCommits.showing(focused, uncommittedChanges)

  /** All modules as shown: the focused module with its drafts in place. */
  lazy val whole: ProgrammingStateTextBased =
    if uncommittedChanges.isEmpty then fullProgram
    else fullProgram.copy(modules = fullProgram.modules.updated(focusIndex, program.module))

  /** The class diagram of all modules as shown, drafts included. */
  lazy val diagram: UmlClassDiagram = ProgrammingStateConverter.umlDiagram(whole)

  /** The editable classes of the committed program's class diagram: the mode, the selection and what the editor shows
    * follow it, so drafts alone, read or not, never change them.
    */
  lazy val committedDiagram: UmlClassDiagram = ProgrammingStateConverter.umlDiagram(fullProgram).editable

  /** The box of the focused module's owner `owner` in [[diagram]] (a class several modules define: the first's). */
  def boxOf(owner: BeEntityName): Option[UmlClass] =
    diagram.classes.find(box => box.sourceKey == owner && box.module.contains(focus)).orElse(diagram.classes.find(_.sourceKey == owner))

  /** The functions the source `code` of the focused module's owner `owner` declares (as shown, drafts included), each
    * with its entry in [[diagram]]: the box's functions are keyed by name and occurrence in declaration order, so the
    * same order finds them. Java reads the owner's class or a `.jsh` module's methods, Python its class or module.
    */
  def functionsOf(owner: BeEntityName, code: String): Vector[(UmlEntityKey, FunctionDeclaration)] = {
    val moduleCode = owner == PythonMethodEditing.module
    val declared =
      if focused.associatedLanguage == Java then {
        val declarations = ProgrammingStateConverter.source(code, Java).declarations
        if moduleCode then declarations.functions else declarations.topLevelClasses.find(!_.library).toVector.flatMap(_.functions)
      } else PythonMethodEditing.functions(code, moduleCode)
    val keys = boxOf(owner).toVector.flatMap(_.functions.map(_.key))
    declared.zipWithIndex.flatMap { (function, index) =>
      val occurrence = declared.take(index).count(_.name == function.name)
      keys.find(_.member.exists(member => member.name == function.name && member.occurrence == occurrence)).map(_ -> function)
    }
  }

  /** The entry of [[diagram]] that `key`, an entry of the diagram of the focused module alone ([[program]]), is: the
    * structure dialogs draw the module they change (Python's module code of another module than the script module is
    * named after its module in [[diagram]]).
    */
  def inDiagram(key: UmlEntityKey): UmlEntityKey =
    ProgrammingStateConverter.umlDiagram(program.state).sourceKey(key).flatMap(boxOf).fold(key)(box => key.copy(className = box.name))

  /** The shown program's text with where each shown owner is written in it ([[ProgramCommits.written]], as [[program]]
    * writes them): the fragment editors place their fragments, marks and flags through it.
    */
  lazy val written: ProgramOwners.Written = ProgramCommits.written(focused, uncommittedChanges, owners)

  /** The shown program's text. */
  def text: String = written.text

  /** The names that can be written at `offset` of the shown text ([[text]]), members after a receiver and a dot, read
    * with all modules as shown ([[ProgrammingStateConverter.completions]]).
    */
  def completions(offset: Int): Vector[CodeCompletion] = ProgrammingStateConverter.completions(whole, focus, offset)

  /** Whether drafts change the committed text ([[ProgramCommits.pending]]): a commit leaving them is MINOR. */
  lazy val pending: Boolean = ProgramCommits.pending(focused, uncommittedChanges)

  /** This state showing `shown` as its owners: the drafts with which the committed program shows them. */
  def withOwners(shown: ProgramOwners.Owners): CodeComponentEditorState =
    copy(uncommittedChanges = ProgramCommits.drafts(focused, shown))

  /** This state showing the classes `classes` (Python's module code stays). */
  def withClasses(classes: Iterable[(BeEntityName, String)]): CodeComponentEditorState =
    withOwners(classes.toVector ++ owners.filter(_._1 == PythonMethodEditing.module))

  /** This state showing the focused module `shown` (a structure dialog's result). */
  def withProgram(shown: SingleModule): CodeComponentEditorState = withOwners(shown.owners)

  /** This state showing the program text `edited` as typed ([[ProgramCommits.typed]]: the whole text of a module holding
    * only module code, as its class editor writes it).
    */
  def withText(edited: String): CodeComponentEditorState = copy(uncommittedChanges = ProgramCommits.typed(focused, edited))

  /** A forced commit of the drafts ([[ProgramCommits.forced]]); nothing without drafts. */
  def forcedCommit: ProgramCommits.Commit =
    if uncommittedChanges.isEmpty then ProgramCommits.Commit(focused, uncommittedChanges, Map.empty)
    else ProgramCommits.forced(focused, uncommittedChanges)

  /** An automatic commit of the drafts ([[ProgramCommits.automatic]]). */
  def automaticCommit: ProgramCommits.Commit = ProgramCommits.automatic(focused, uncommittedChanges)

  /** This state after `commit` of the focused module (computed from [[focused]]): the module written back in place, with
    * the drafts left, renamed when the commit renames its class.
    */
  def committed(commit: ProgramCommits.Commit): CodeComponentEditorState = {
    val (kept, split) = splitOff(commit)
    val (id, clash) = renamedId(kept.program)
    val module = kept.program.module.copy(id = id)
    val modules = split.foldLeft(fullProgram.modules.updated(focusIndex, module)) { case (all, (name, text)) =>
      all :+ TextBasedProgramModule(ModuleId.named(Some(name), module.format.kind, all.map(_.id)), module.format, text)
    }
    copy(fullProgram = ProgrammingStateTextBased(modules, kept.program.availableDependencies),
      focus = id, uncommittedChanges = kept.drafts, clashing = clash)
  }

  /** `commit` of the focused Java module without the classes it gains, and those classes, each split off as written
    * with the module's package and imports ([[AtomarModules.split]]) to a module of its own, as
    * a class added in the diagram is ([[withModule]]): the module keeps the classes it had and as many gained ones as
    * it lost (renames), else the first class it holds (which a rename then names). A gained class with drafts left stays
    * until they are committed with it.
    */
  private def splitOff(commit: ProgramCommits.Commit): (ProgramCommits.Commit, Vector[(String, String)]) = {
    val written = commit.program.module
    if written.format.kind != SourceKind.JavaCompilationUnit then (commit, Vector.empty)
    else {
      val before = focused.definedClasses.keys.toVector
      val owners = commit.program.owners
      val gained = owners.map(_._1).filterNot(name => before.exists(ProgramOwners.sameName(_, name)))
      // A gained class in the place of a lost one is its rename; a module holding only new classes keeps the first.
      val lost = before.count(name => !owners.exists((owner, _) => ProgramOwners.sameName(name, owner)))
      val moving = gained.drop(lost.max(if gained.size == owners.size then 1 else 0))
        .filterNot(name => commit.drafts.keys.exists(_.startsWith(ProgramCommits.ownerPath(name))))
      if moving.isEmpty then (commit, Vector.empty)
      else {
        val texts = AtomarModules.split(written, keepPackage = true).toVector.flatMap(_.classes)
        val split = moving.map(name => name.spelling() -> texts.find(_.name == name.spelling()).fold(owners.find(_._1 == name).get._2.trim + "\n")(_.text))
        val remaining = commit.program.withOwners(owners.filterNot((name, _) => moving.contains(name)))
        (commit.copy(program = remaining, drafts = ProgramCommits.rebased(commit.program, remaining, commit.drafts)), split)
      }
    }
  }

  /** The focused module's id once `next` is committed, and the derived path refused because another module has it: a
    * commit that removes one class and adds one renames it ([[ModuleId.renamed]]); a module without a name takes the
    * name of the one class it gains. A `.jsh` module, named after no class, keeps its id.
    */
  private def renamedId(next: SingleModule): (ModuleId, Option[String]) = {
    def names(program: SingleModule) = program.definedClasses.keys.map(_.spelling()).toSet

    val (before, after) = (names(focused), names(next))
    ((before -- after).toVector, (after -- before).toVector) match {
      case _ if focused.holdsModuleCode && focused.associatedLanguage == Java => (focus, None)
      case (Vector(from), Vector(to)) => following(next, from, to)
      case (Vector(), Vector(to)) if focus.isInstanceOf[ModuleIdUuidBased] => following(next, "", to)
      case _ => (focus, clashing.filter(_ => before == after))
    }
  }

  /** The focused module's id after its class `from` is renamed to `to` in `next`. */
  private def following(next: SingleModule, from: String, to: String): (ModuleId, Option[String]) = {
    val kind = focused.module.format.kind
    val public = kind == SourceKind.JavaCompilationUnit && ProgrammingStateConverter.source(next.text, Java).declarations.topLevelClasses
      .exists(found => found.name == to && found.modifiers.visibility == BeVisibility.Public)
    ModuleId.renamed(focus, from, to, kind, public, fullProgram.modules.map(_.id)) match {
      case ModuleId.Renaming.Kept => (focus, None)
      case ModuleId.Renaming.Renamed(id) => (id, None)
      case ModuleId.Renaming.Clashing(path) => (focus, Some(path))
    }
  }

  /** The functions of [[diagram]] (drafts included) that `template`, an exercise's starting program, defines
    * differently ([[TemplateFunctions.differing]]).
    */
  def differingFrom(template: ProgrammingStateTextBased): Set[UmlEntityKey] = {
    val differing = TemplateFunctions.differing(whole, template).keySet
    diagram.classes.flatMap(_.functions.map(_.key)).filter(key => located(key).exists(differing)).toSet
  }

  /** This state with the function of [[diagram]]'s entry `key` reset to `template`'s in the committed program
    * ([[TemplateFunctions.reset]]): the function's drafts are dropped, the others rebased ([[rebasedOn]]). Commit the
    * drafts first, so that a draft of its owner keeps the owner's other changes.
    */
  def withTemplateFunction(template: ProgrammingStateTextBased, key: UmlEntityKey): CodeComponentEditorState =
    located(key).fold(this) { at =>
      val undrafted = if at.module == focus then copy(uncommittedChanges = uncommittedChanges.filterNot(_._1.startsWith(at.path))) else this
      TemplateFunctions.reset(fullProgram, template, at).fold(undrafted)(undrafted.rebasedOn)
    }

  /** Where the entry `key` of [[diagram]] is defined. */
  private def located(key: UmlEntityKey): Option[TemplateFunctions.Location] = for {
    box <- diagram.classes.find(_.name == key.className)
    module <- box.module
    path <- diagram.pathOf(key)
  } yield TemplateFunctions.Location(module, path)

  /** This state with the committed focused module formatted where the editor shows it (`currentlyShowing`,
    * [[ProgrammingStateConverter.formatted]]); only while no draft changes the module (commit them first), else this
    * state. Fails where that code cannot be formatted.
    */
  def formatted: PipelineResult[CodeComponentEditorState] =
    if pending then PipelineResult.Succeeded(this)
    else ProgrammingStateConverter.formatted(focused, currentlyShowing).map(module =>
      copy(fullProgram = fullProgram.copy(modules = fullProgram.modules.updated(focusIndex, module.module)),
        uncommittedChanges = ProgramCommits.rebased(focused, module, uncommittedChanges)))

  /** This state editing the module `id` instead: only while no draft changes the focused module (commit them first). */
  def focusedOn(id: ModuleId): CodeComponentEditorState =
    if id == focus || pending || !fullProgram.modules.exists(_.id == id) then this
    else copy(focus = id, uncommittedChanges = Map.empty, clashing = None)

  /** This state with a new module of the text `text`, written like the focused one (a compilation unit beside a `.jsh`
    * module) and named after its class
    * `className` ([[ModuleId.named]]), added after the other modules and focused; only while no draft changes the
    * focused module and no module defines the class.
    */
  def withModule(className: String, text: String): CodeComponentEditorState =
    if pending || fullProgram.singleModules.exists(_.owners.exists((owner, _) =>
      ProgramOwners.sameName(owner, BeEntityName.fromCodeString(className)))) then this
    else {
      val format = focused.module.format match {
        case statements if statements.kind == SourceKind.JavaStatements => statements.copy(kind = SourceKind.JavaCompilationUnit)
        case other => other
      }
      val module = TextBasedProgramModule(ModuleId.named(Some(className), format.kind, fullProgram.modules.map(_.id)), format, text)
      copy(fullProgram = fullProgram.copy(modules = fullProgram.modules :+ module), focus = module.id, uncommittedChanges = Map.empty,
        clashing = None)
    }

  /** This state on the central answer `answer` after an outside change: drafts of definitions the change left alone
    * stay, the others are dropped ([[ProgramCommits.rebased]]); without the focused module, the answer is edited as
    * when opened ([[CodeComponentEditorState.of]]).
    */
  def rebasedOn(answer: ProgrammingStateTextBased): CodeComponentEditorState =
    if answer == fullProgram then this
    else answer.modules.indexWhere(_.id == focus) match {
      case -1 => CodeComponentEditorState.of(answer).copy(currentlyShowing = currentlyShowing)
      case index => copy(fullProgram = answer,
        uncommittedChanges = ProgramCommits.rebased(focused, answer.singleModules(index), uncommittedChanges), clashing = None)
    }
}

object CodeComponentEditorState {
  /** An editor's state when it is opened on `answer`: nothing drafted, showing the whole program, focused on the module
    * holding the program's first main method (else its first module).
    */
  def of(answer: ProgrammingStateTextBased): CodeComponentEditorState = {
    val start = if answer.modules.size == 1 then None
    else ProgrammingStateConverter.mainEntries(answer).toOption.flatMap(_.headOption).map(_.module).filter(id => answer.modules.exists(_.id == id))
    CodeComponentEditorState(answer, start.getOrElse(answer.modules.head.id), StructurePath.program, Map.empty)
  }

  /** An editor's state when it is opened on the central answer `answer`, shown as `committed`: the editor state it holds
    * when it is a pseudo state of one in the same language (its drafts and shown definition restored), else [[of]].
    */
  def opened(answer: ProgrammingState, committed: ProgrammingStateTextBased): CodeComponentEditorState = answer match {
    case PseudoProgrammingState(saved: CodeComponentEditorState, _) if saved.fullProgram == committed => saved
    case _ => of(committed)
  }

  private given ReadWriter[ProgramCommits.Drafts] = DefaultSerializer.canonicalMap(summon[ReadWriter[StructurePath]], readwriter[String])

  @upickle.implicits.key("CodeComponentEditorState")
  private final case class Saved(fullProgram: ProgrammingStateTextBased, focus: ModuleId, currentlyShowing: StructurePath,
      uncommittedChanges: ProgramCommits.Drafts) derives ReadWriter

  /** Persisted only inside a TEMPORARY pseudo state: the committed program, the focused module, the shown definition
    * and the drafts.
    */
  given ReadWriter[CodeComponentEditorState] = readwriter[Saved].bimap(
    state => Saved(state.fullProgram, state.focus, state.currentlyShowing, state.uncommittedChanges),
    saved => CodeComponentEditorState(saved.fullProgram, saved.focus, saved.currentlyShowing, saved.uncommittedChanges))
}

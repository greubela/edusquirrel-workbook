package it.evadid.vm.conversion

import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.core.datastructures.language.MessageText

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Java, ProgrammingLanguage, Python, Scala, SnapLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.diagnostics.Diagnostic
import it.evadid.vm.conversion.layer.{Pipeline, Messages, PipelineResult}
import it.evadid.vm.conversion.project.{ProgrammingProjectFormat, ProjectError, RawProgram, SourceKind}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased, ProgrammingStateSnapStructured}

import scala.concurrent.{ExecutionContext, Future}

/** Importing a program into an answer from outside the editor: a project file or pasted text, read as Layer 0
  * ([[ProgrammingStateConverter.readProject]], [[ProgrammingStateConverter.readText]]), then converted as any raw text
  * converts ([[ProgrammingStateConverter.convert]]) and written in the answer's language as a language switch writes it
  * ([[ProgrammingStateConverter.convertToLanguage]]). Nothing here writes the answer: [[ProgramImport.Plan]] says what
  * an import would write.
  */
object ProgramImport {
  /** What importing a program does: the `languages` its modules are written in, the `conversion` to the answer (its
    * report and dependencies as Eva's dialogs show them, failing where the program does not read or convert), and what
    * only an import reports: the parts reading keeps without a shared form (`unsupported`, a Java or Python text of one
    * module) and the libraries the program holds or calls that the answer does not depend on (`notAllowed`: reported,
    * never added).
    */
  final case class Plan(languages: Vector[ProgrammingLanguage], conversion: PipelineResult[ConvertedState],
      unsupported: Vector[Diagnostic], notAllowed: Set[BeDependency]) {
    /** The answer an import writes; none when the program does not read or does not convert. */
    def answer: Option[ProgrammingState] = conversion.toOption.map(_.state)
  }

  /** Why a file cannot be imported. */
  enum Unreadable {
    /** An unknown extension, or the storage error, as a message. */
    case Reason(message: MessageText)
    /** The archive holds no module ([[ProjectError.NoProgram]]); the import dialog names it with its own label. */
    case NoProgram
  }

  /** The languages pasted text can be read in, in the order the import offers them. */
  val textLanguages: Vector[ProgrammingLanguage] = Vector(Java, Python, Scala, SnapLanguage, AppLanguage.ArduinoC)

  private def kind(language: ProgrammingLanguage): SourceKind = SourceKind.ofText(language).filter(_ => textLanguages.contains(language))
    .getOrElse(throw IllegalArgumentException(s"Text in $language cannot be imported."))

  /** `text` as a program of one module in `language` (one of [[textLanguages]]). */
  def text(text: String, language: ProgrammingLanguage): RawProgram = ProgrammingStateConverter.readText(text, kind(language))

  /** The languages [[detect]] tells apart by their grammars, in the order that decides a tie. */
  private val detected: Vector[ProgrammingLanguage] = Vector(Java, Python, Scala)

  /** The language `text` reads best in:
    *  - text starting with `<` whose XML holds a Snap project ([[ProgrammingStateConverter.readState]]) is Snap;
    *  - otherwise Java, Python or, where the text declares something in it, Scala, whichever parse leaves the fewest unparsable nodes: the text as converter 1 reads it
    *    (trimmed, Python's empty blocks with `pass`), parsed by the language's parse step, its Parsed layer's nodes the
    *    grammar cannot read counted ([[ProgrammingStateConverter.source]], `unreadable`); later layers (parts without
    *    a shared form) do not count;
    *  - ties (blank text, or text neither grammar reads better) go to `preferred` (the answer's language) if it is one
    *    of them, then to Java, Python and Scala in this order.
    *    Every text parses in the tolerant grammars, so whether parsing fails decides nothing on its own.
    */
  def detect(text: String, preferred: ProgrammingLanguage): ProgrammingLanguage = {
    def snap = text.trim.startsWith("<") && ProgrammingStateConverter.readState(text, SnapLanguage).toOption.exists {
      case project: ProgrammingStateSnapStructured => project.model.project.nonEmpty
      case _ => false
    }

    def unparsable(language: ProgrammingLanguage): Int = ProgrammingStateConverter.readState(text, language).toOption match {
      case Some(state: ProgrammingStateTextBased) => state.moduleTexts.map(ProgrammingStateConverter.source(_, language).unreadable.size).sum
      case _ => Int.MaxValue
    }

    // Scala reads a line of words as calls without dots.
    def declaresScala = ProgrammingStateConverter.source(text, Scala).definitions.nonEmpty

    if snap then SnapLanguage
    else (preferred +: detected).distinct.filter(language => detected.contains(language) && (language != Scala || declaresScala)).minBy(unparsable)
  }

  /** The file `name` with `bytes` as Layer 0, in the format its name gives ([[ProgrammingProjectFormat.forFileName]]):
    * a ZIP or .tar.gz is read as a BlueJ project, which also reads an archive with its manifest at the root; Left why it cannot be
    * read ([[Unreadable]]: an unknown extension, the storage error, or an archive without modules).
    */
  def readFile(name: String, bytes: Array[Byte])(using ExecutionContext): Future[Either[Unreadable, RawProgram]] =
    ProgrammingProjectFormat.forFileName(name) match {
      case None => Future.successful(Left(Unreadable.Reason(Messages("ImportUnknownFormat", Messages.code(name)))))
      case Some(format) =>
        val reading = format match {
          case _: ProgrammingProjectFormat.Archive => ProgrammingProjectFormat.BlueJ(name)
          case other => other
        }
        ProgrammingStateConverter.readProject(bytes, reading).map(_.left.map {
          case ProjectError.NoProgram => Unreadable.NoProgram
          case error => Unreadable.Reason(Messages("ImportUnreadable", Messages.code(name), Messages.code(error.message)))
        })
    }

  /** What importing `raw` into an answer in `target` depending on `answerLibraries` does: `raw` converted in its first module's
    * language with the answer's libraries ([[ProgrammingStateConverter.convert]]: a module is read by converter 1, a
    * library's classes, a downloaded Java project's `Turtle` or Python file's `Robot`, are that library, a Java and a Python module
    * stay text, several classes and `.jsh` are read to the shared tree), then made to depend on `allowed` only and
    * written in `target` ([[ProgrammingStateConverter.convertToLanguage]]). `allowed` also holds the libraries of the
    * program's languages ([[KnownDependencies.builtIn]]). Libraries the program holds or calls beyond `allowed` are
    * `notAllowed`.
    */
  def plan(raw: RawProgram, answerLibraries: Set[BeDependency], target: ProgrammingLanguage): Plan = {
    // A language's own library (Arduino C's) comes with its programs.
    val allowed = answerLibraries ++ raw.modules.map(_.format.kind.language).distinct.flatMap(KnownDependencies.builtIn)
    val read = ProgrammingStateConverter.convert(raw, raw.associatedLanguage, allowed)
    val conversion = Pipeline.continue(read)(found => ProgrammingStateConverter.convertToLanguage(found.state.updateDependencies(_ => allowed), target)
      .map(ConvertibleReading.yielded(_, allowed)))
    val unsupported = read.toOption.map(_.state).collect {
      case state: ProgrammingStateTextBased if state.modules.size == 1 => ProgrammingStateConverter.unsupported(state)
    }.getOrElse(Vector.empty)
    Plan(raw.modules.map(_.format.kind.language).distinct, conversion, unsupported,
      read.toOption.fold(Set.empty)(found => found.added ++ found.missing) -- allowed)
  }
}

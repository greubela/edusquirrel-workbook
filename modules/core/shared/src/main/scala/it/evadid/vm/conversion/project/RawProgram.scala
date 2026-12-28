package it.evadid.vm.conversion.project

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.BeProgram
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.AtomarModules
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.ConvertibleToProgrammingState
import java.util.{Locale, UUID}
import scala.util.hashing.MurmurHash3
import upickle.default.*
import upickle.implicits.key

/** A module's identity within its program, also used to locate diagnostics and edits: a portable, relative archive
  * path ([[ModuleIdPathBased]]: modules read from files and archives, and those an editor creates whose name the
  * writer can derive, [[ModuleId.named]]), or a UUID ([[ModuleIdUuidBased]]) for a module without a name yet (a draft
  * module without a class). A program may mix both. Persisted with explicit `$type` literals (`PathBased`, `UuidBased`).
  */
sealed trait ModuleId derives ReadWriter {
  /** How students and messages name the module: its path, or its UUID. */
  def name: String

  /** The relative file path writing the module as a file takes: its path, else its UUID with `kind`'s extension. */
  def fileName(kind: SourceKind): String

  /** This module written as `kind`: a path's stem with `kind`'s extension; a UUID stays. */
  def withKind(kind: SourceKind): ModuleId

  /** Whether the module holds the program's unused code: its file name is the unused code's in its language
    * (`UnusedCode.java`, `unused_code.py`; names reserved by [[it.evadid.vm.BeProgram.isUnusedCodeName]]), as a layout
    * writes it ([[ArchiveLayout.unusedCode]]). Reading gives its functions back as the program's `unused_code` functions.
    * A module without a path holds none.
    */
  def holdsUnusedCode: Boolean

  /** The name another module imports this one by (`from Circle import Circle`): its file's stem; none without a path. */
  def importedAs: Option[String]
}

@key("PathBased")
final case class ModuleIdPathBased(path: String) extends ModuleId {
  require(ModuleId.valid(path), s"Invalid module path: $path")

  override def name: String = path

  override def fileName(kind: SourceKind): String = path

  /** The path without its file's extension. */
  def stem: String = ModuleId.withoutExtension(path)._1

  /** The directory holding the file, with its trailing `/`; empty at the root. */
  def directory: String = path.substring(0, path.lastIndexOf('/') + 1)

  /** The file's name without its extension (`scripts/draw.jsh` gives `draw`). */
  def fileStem: String = stem.substring(directory.length)

  override def withKind(kind: SourceKind): ModuleId = ModuleIdPathBased(s"$stem.${kind.extension}")

  override def holdsUnusedCode: Boolean =
    BeProgram.isUnusedCodeName(BeEntityName.fromCodeString(fileStem).universalInterpretation())

  override def importedAs: Option[String] = Some(fileStem)
}

@key("UuidBased")
final case class ModuleIdUuidBased(uuid: UUID) extends ModuleId {
  override def name: String = uuid.toString

  override def fileName(kind: SourceKind): String = s"$uuid.${kind.extension}"

  override def withKind(kind: SourceKind): ModuleId = this

  override def holdsUnusedCode: Boolean = false

  override def importedAs: Option[String] = None
}

object ModuleId {
  private[project] def valid(path: String): Boolean = path.nonEmpty && !path.exists(ch => ch == '\\' || ch == ':' || ch < ' ') &&
    path.split("/", -1).forall(part => part.nonEmpty && part != "." && part != "..")

  def forKind(kind: SourceKind): ModuleIdPathBased = ModuleIdPathBased(s"main.${kind.extension}")

  /** A new module's id among `taken`: `<stem>.<extension of kind>`, unique ignoring case ([[unique]]), when a name can be
    * derived (`stem`, e.g. the class the module defines: `SecondMain` gives `SecondMain.java`, as a layout names a
    * class's file); else a fresh UUID.
    */
  def named(stem: Option[String], kind: SourceKind, taken: Iterable[ModuleId]): ModuleId =
    stem.map(name => s"$name.${kind.extension}").filter(valid).fold[ModuleId](ModuleIdUuidBased(UUID.randomUUID()))(path =>
      ModuleIdPathBased(unique(taken.collect { case ModuleIdPathBased(found) => found }.toVector :+ path).last))

  /** What renaming a module's class `from` to `to` does to the module's id `id` among the program's ids `taken`
    * ([[renamed]]).
    */
  enum Renaming {
    /** The id stays: a path of the student's own choosing. */
    case Kept
    /** The module takes the path derived from the new name. */
    case Renamed(id: ModuleIdPathBased)
    /** The derived path is another module's (ignoring case): the id stays, which a notice names. */
    case Clashing(path: String)
  }

  /** How a module's id follows a rename of its class `from` to `to` (written in `kind`): a path derived from the class
    * (its file named `from`, as [[named]] names it) and a UUID take the path derived from `to` in the same directory; so
    * does a Java module whose class is `public` (`publicClass`), as Java names a public class's file after it. Other
    * paths stay. A derived path another module of `taken` holds (ignoring case) is refused ([[Renaming.Clashing]]).
    */
  def renamed(id: ModuleId, from: String, to: String, kind: SourceKind, publicClass: Boolean, taken: Iterable[ModuleId]): Renaming = {
    val (directory, file) = id match {
      case found: ModuleIdPathBased => (found.directory, Some(found.fileStem))
      case _: ModuleIdUuidBased => ("", None)
    }
    val follows = file.forall(name => name == from || (publicClass && kind == SourceKind.JavaCompilationUnit && name != to))
    val path = s"$directory$to.${kind.extension}"
    if from == to && file.contains(to) || !follows || !valid(path) then Renaming.Kept
    else if taken.exists(other => other != id && other.fileName(kind).equalsIgnoreCase(path)) then Renaming.Clashing(path)
    else Renaming.Renamed(ModuleIdPathBased(path))
  }

  /** `path` split before its file's extension: the path without it, and the extension with its dot (empty without one). */
  private[project] def withoutExtension(path: String): (String, String) = path.lastIndexOf('.') match {
    case dot if dot > path.lastIndexOf('/') => path.splitAt(dot)
    case _ => (path, "")
  }

  /** File names unique ignoring case (archives are unpacked on case-insensitive file systems): later duplicates get
    * `_2`, `_3`, … before their extension.
    */
  def unique(paths: Vector[String]): Vector[String] = paths.foldLeft(Vector.empty[String]) { (done, path) =>
    val taken = done.map(_.toLowerCase(Locale.ROOT)).toSet
    val (stem, extension) = withoutExtension(path)
    done :+ (Iterator.single(path) ++ Iterator.from(2).map(number => s"${stem}_$number$extension"))
      .find(candidate => !taken(candidate.toLowerCase(Locale.ROOT))).get
  }
}

/** One module of a program: its text is all it holds (the text is the program's central form). Alone it is no state
  * yet: converting reads it ([[it.evadid.vm.conversion.ProgrammingStateConverter.convert]]); a text-based state holds
  * its Java and Python source modules
  * ([[it.evadid.vm.state.ProgrammingStateTextBased]]).
  */
final case class TextBasedProgramModule(id: ModuleId, format: ModuleFormat, text: String)
  extends ConvertibleToProgrammingState.RawText {
  override def raw: RawProgram = RawProgram.of(this)

  /** The module split into its atomic modules, each class's text as written: one per top-level class (with the module's
    * package and imports and the comments directly before it, named after the class), and one of its global code (under
    * this id) when it holds more than imports and comments; a module of one atom is itself
    * ([[it.evadid.vm.conversion.AtomarModules]], the one splitter of text as written).
    */
  def atomarModules: Vector[TextBasedProgramModule] = AtomarModules.of(this)
}

/** Layer 0: texts only, of any kind and encoding (imports, archives, several languages): no state yet, converting reads
  * it. Module identity, not language or a guessed role, controls replacement and merging. A program holds at least one
  * module by construction ([[RawProgram.of]]; [[RawProgram.fromModules]] for modules read from outside, where none is
  * a reading error).
  */
final case class RawProgram private(modules: Vector[TextBasedProgramModule], dependencies: Set[BeDependency])
  extends ConvertibleToProgrammingState.RawText {
  require(modules.map(_.id).distinct.size == modules.size, "Module ids must be unique.")

  /** The case class hash, computed once: the states holding a program are hashed by histories and caches whenever
    * they look an answer up, and hashing a text reads all of it (Scala.js keeps no string hashes).
    */
  override lazy val hashCode: Int = MurmurHash3.caseClassHash(this)

  override def raw: RawProgram = this

  def module(id: ModuleId): Option[TextBasedProgramModule] = modules.find(_.id == id)

  def languages: Set[AppLanguage.ProgrammingLanguage] = modules.map(_.format.kind.language).toSet

  def withModule(module: TextBasedProgramModule): RawProgram = {
    val index = modules.indexWhere(_.id == module.id)
    copy(modules = if index < 0 then modules :+ module else modules.updated(index, module))
  }

  def merge(other: RawProgram): Either[ProjectError, RawProgram] =
    other.modules.find(incoming => module(incoming.id).exists(_ != incoming)) match {
      case Some(conflict) => Left(ProjectError(s"Different modules use the same identity: ${conflict.id.name}", Some(conflict.id)))
      case None => Right(copy(modules = modules ++ other.modules.filter(incoming => module(incoming.id).isEmpty),
        dependencies = dependencies ++ other.dependencies))
    }
}

object RawProgram {
  /** `first` and then `rest` as a program depending on `dependencies`. */
  def of(first: TextBasedProgramModule, rest: Vector[TextBasedProgramModule] = Vector.empty,
      dependencies: Set[BeDependency] = Set.empty): RawProgram = new RawProgram(first +: rest, dependencies)

  /** `modules` as a program depending on `dependencies`; none without a module (an empty archive, a BlueJ project
    * without classes), which readers report as an error.
    */
  def fromModules(modules: Vector[TextBasedProgramModule], dependencies: Set[BeDependency] = Set.empty): Option[RawProgram] =
    Option.when(modules.nonEmpty)(new RawProgram(modules, dependencies))

  /** `text` as a program's only module, a source of `kind`, depending on `dependencies`; nothing is read. */
  def single(text: String, kind: SourceKind, dependencies: Set[BeDependency] = Set.empty): RawProgram =
    of(TextBasedProgramModule(ModuleId.forKind(kind), ModuleFormat(kind, ModuleEncoding.Source), text), dependencies = dependencies)
}

/** A storage-boundary error; the optional module identifies the offending archive entry. */
final case class ProjectError(message: String, module: Option[ModuleId] = None, underlying: Option[Throwable] = None)
  extends IllegalArgumentException(message, underlying.orNull)

object ProjectError {
  /** A project holding no module (an empty archive, a BlueJ project without classes): no program to read. Importing
    * names it with its own label ([[it.evadid.vm.conversion.ProgramImport.Unreadable.NoProgram]]).
    */
  val NoProgram: ProjectError = ProjectError("The archive holds no program.")
}

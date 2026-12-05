package it.evadid.vm.conversion.project

import it.evadid.vm.code.defining.BeDependency
import it.evadid.workbook.interactions.programming.state.ConvertibleToProgrammingState
import upickle.default.*

/** A portable, relative archive path, also used to locate diagnostics and edits. */
final case class ModuleId(path: String) {
  require(ModuleId.valid(path), s"Invalid module path: $path")

  /** Whether the module holds the program's unused code: its file name is the unused code's in its language
    * (`UnusedCode.java`, `unused_code.py`; names reserved by [[it.evadid.vm.BeProgram.isUnusedCodeName]]), as a layout
    * writes it ([[ArchiveLayout.unusedCode]]). Reading gives its functions back as the program's `unused_code` functions.
    */
  def holdsUnusedCode: Boolean = {
    val file = path.substring(path.lastIndexOf('/') + 1)
    val stem = if file.contains('.') then file.substring(0, file.lastIndexOf('.')) else file
    it.evadid.vm.BeProgram.isUnusedCodeName(it.evadid.vm.naming.BeEntityName.fromCodeString(stem).universalInterpretation())
  }
}
object ModuleId {
  given ReadWriter[ModuleId] = readwriter[String].bimap(_.path, ModuleId(_))
  private[project] def valid(path: String): Boolean = path.nonEmpty && !path.exists(ch => ch == '\\' || ch == ':' || ch < ' ') &&
    path.split("/", -1).forall(part => part.nonEmpty && part != "." && part != "..")
  def forKind(kind: SourceKind): ModuleId = ModuleId(s"main.${kind.extension}")
}

/** One module of a program: its text is all it holds (the text is the program's central form). Alone it is no state
  * yet: converting reads it ([[it.evadid.vm.conversion.ProgrammingStateConverter.convert]]); a text-based state holds
  * its Java and Python source modules
  * ([[it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased]]).
  */
final case class TextBasedProgramModule(id: ModuleId, format: ModuleFormat, text: String)
    extends ConvertibleToProgrammingState.RawText {
  override def raw: RawProgram = RawProgram(Vector(this))
}

/** Layer 0: texts only, of any kind and encoding (imports, archives, several languages): no state yet, converting reads
  * it. Module identity, not language or a guessed role, controls replacement and merging.
  */
final case class RawProgram(modules: Vector[TextBasedProgramModule], dependencies: Set[BeDependency] = Set.empty)
    extends ConvertibleToProgrammingState.RawText {
  require(modules.map(_.id).distinct.size == modules.size, "Module ids must be unique.")

  /** The case class hash, computed once: the states holding a program are hashed by histories and caches whenever
    * they look an answer up, and hashing a text reads all of it (Scala.js keeps no string hashes).
    */
  override lazy val hashCode: Int = scala.util.hashing.MurmurHash3.productHash(this)

  override def raw: RawProgram = this

  def module(id: ModuleId): Option[TextBasedProgramModule] = modules.find(_.id == id)
  def languages: Set[it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage] = modules.map(_.format.kind.language).toSet

  def withModule(module: TextBasedProgramModule): RawProgram = {
    val index = modules.indexWhere(_.id == module.id)
    copy(modules = if index < 0 then modules :+ module else modules.updated(index, module))
  }

  def merge(other: RawProgram): Either[ProjectError, RawProgram] =
    other.modules.find(incoming => module(incoming.id).exists(_ != incoming)) match {
      case Some(conflict) => Left(ProjectError(s"Different modules use the same path: ${conflict.id.path}", Some(conflict.id)))
      case None => Right(copy(modules = modules ++ other.modules.filter(incoming => module(incoming.id).isEmpty),
        dependencies = dependencies ++ other.dependencies))
    }
}

object RawProgram {
  /** `text` as a program's only module, a source of `kind`, depending on `dependencies`; nothing is read. */
  def single(text: String, kind: SourceKind, dependencies: Set[BeDependency] = Set.empty): RawProgram =
    RawProgram(Vector(TextBasedProgramModule(ModuleId.forKind(kind), ModuleFormat(kind, ModuleEncoding.Source), text)), dependencies)
}

/** A storage-boundary error; the optional module identifies the offending archive entry. */
final case class ProjectError(message: String, module: Option[ModuleId] = None, underlying: Option[Throwable] = None)
    extends IllegalArgumentException(message, underlying.orNull)

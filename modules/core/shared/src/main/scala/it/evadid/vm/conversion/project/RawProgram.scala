package it.evadid.vm.conversion.project

import it.evadid.vm.code.defining.{BeDependency, BeVisibility}
import it.evadid.workbook.interactions.programming.state.{FunctionConfig, VariableConfig}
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

/** Information absent from source, never a syntax tree. Libraries belong to the whole RawProgram. `overloads` holds the
  * names a module writes overloads under, each with the name it overloads (Python's `draw_1` for `draw`,
  * [[it.evadid.vm.conversion.pythoncode.PythonOverloads]]).
  */
final case class ModuleMeta(variables: Map[String, VariableConfig] = Map.empty,
    functions: Map[String, FunctionConfig] = Map.empty, visibilities: Map[String, BeVisibility] = Map.empty,
    overloads: Map[String, String] = Map.empty) derives ReadWriter
object ModuleMeta {
  val empty: ModuleMeta = ModuleMeta()
}

final case class RawModule(id: ModuleId, format: ModuleFormat, text: String, meta: ModuleMeta = ModuleMeta.empty)

/** Layer 0: texts only. Module identity, not language or a guessed role, controls replacement and merging. */
final case class RawProgram(modules: Vector[RawModule], dependencies: Set[BeDependency] = Set.empty) {
  require(modules.map(_.id).distinct.size == modules.size, "Module ids must be unique.")

  /** The case class hash, computed once: the states holding a program are hashed by histories and caches whenever
    * they look an answer up, and hashing a text reads all of it (Scala.js keeps no string hashes).
    */
  override lazy val hashCode: Int = scala.util.hashing.MurmurHash3.productHash(this)

  def module(id: ModuleId): Option[RawModule] = modules.find(_.id == id)
  def languages: Set[it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage] = modules.map(_.format.kind.language).toSet

  def withModule(module: RawModule): RawProgram = {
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
  /** `text` as a program's only module, a source of `kind` with `meta`, depending on `dependencies`; nothing is read. */
  def single(text: String, kind: SourceKind, dependencies: Set[BeDependency] = Set.empty, meta: ModuleMeta = ModuleMeta.empty): RawProgram =
    RawProgram(Vector(RawModule(ModuleId.forKind(kind), ModuleFormat(kind, ModuleEncoding.Source), text, meta)), dependencies)
}

/** A storage-boundary error; the optional module identifies the offending archive entry. */
final case class ProjectError(message: String, module: Option[ModuleId] = None, underlying: Option[Throwable] = None)
    extends IllegalArgumentException(message, underlying.orNull)

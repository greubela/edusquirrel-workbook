package it.evadid.vm.conversion.project

import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.projectexport.ZipArchive
import upickle.default.*

/** Storage only: it never parses, splits, translates or rearranges a module's source. */
private[conversion] object ProjectCodec {
  private val ManifestPath = "project.json"
  private val Version = 1

  private case class Envelope(schema: String, version: Int, kind: SourceKind, text: String,
      meta: ModuleMeta, dependencies: Vector[BeDependency]) derives ReadWriter
  private case class ManifestModule(path: ModuleId, format: ModuleFormat, meta: ModuleMeta) derives ReadWriter
  private case class Manifest(schema: String, version: Int, modules: Vector[ManifestModule],
      dependencies: Vector[BeDependency]) derives ReadWriter

  private def check(condition: Boolean, reason: String): Unit = if !condition then throw ProjectError(reason)
  private def dependencies(values: Set[BeDependency]): Vector[BeDependency] = values.toVector.sortBy(value => write(value))
  private def bounded(bytes: Array[Byte]): Array[Byte] = {
    check(bytes.length <= ZipDirectory.MaxFileBytes, "A project file exceeds 16 MiB.")
    bytes
  }

  def readSingle(bytes: Array[Byte], format: ModuleFormat): RawProgram = {
    val text = ProjectText.decode(bounded(bytes))
    format.encoding match {
      case ModuleEncoding.Source => RawProgram(Vector(RawModule(ModuleId.forKind(format.kind), format, text)))
      case ModuleEncoding.Annotated =>
        val envelope = read[Envelope](text)
        check(envelope.schema == "edusquirrel-module" && envelope.version == Version, "Unknown annotated module schema or version.")
        check(envelope.kind == format.kind, "The annotated module's kind disagrees with its file format.")
        RawProgram(Vector(RawModule(ModuleId.forKind(format.kind), format, envelope.text, envelope.meta)), envelope.dependencies.toSet)
    }
  }

  /** Entries are already decompressed and checksum-checked; the archive's paths supply their identity. */
  def readArchive(files: Vector[(ModuleId, Array[Byte])]): RawProgram = {
    val byPath = files.toMap
    check(byPath.size == files.size, "Duplicate project archive paths.")
    byPath.get(ModuleId(ManifestPath)) match {
      case None =>
        files.foldLeft(RawProgram(Vector.empty)) { case (program, (id, bytes)) =>
          val format = ModuleFormat.forFileName(id.path).getOrElse(throw ProjectError(s"Unknown module extension: ${id.path}", Some(id)))
          val loaded = readSingle(bytes, format)
          program.withModule(loaded.modules.head.copy(id = id)).copy(dependencies = program.dependencies ++ loaded.dependencies)
        }
      case Some(bytes) =>
        val manifest = read[Manifest](ProjectText.decode(bounded(bytes)))
        check(manifest.schema == "edusquirrel-project" && manifest.version == Version, "Unknown project manifest schema or version.")
        val ids = manifest.modules.map(_.path)
        check(ids.distinct.size == ids.size, "Duplicate module paths in project manifest.")
        check(!ids.contains(ModuleId(ManifestPath)), "The project manifest cannot also be a module.")
        check(ids.toSet == byPath.keySet - ModuleId(ManifestPath), "Project manifest entries and archive files disagree.")
        val modules = manifest.modules.map { entry =>
          val loaded = readSingle(byPath(entry.path), entry.format)
          if entry.format.encoding == ModuleEncoding.Annotated then {
            check(loaded.modules.head.meta == entry.meta, s"Annotated metadata disagrees with manifest: ${entry.path.path}")
            check(loaded.dependencies.isEmpty, "Archive module dependencies belong in the project manifest.")
          }
          loaded.modules.head.copy(id = entry.path, meta = entry.meta)
        }
        RawProgram(modules, manifest.dependencies.toSet)
    }
  }

  private def moduleBytes(module: RawModule, format: ModuleFormat, libraries: Set[BeDependency]): Array[Byte] = {
    check(module.format.kind == format.kind, "The storage codec cannot change a module's language or grammar entry point.")
    bounded(ProjectText.encode(format.encoding match {
      case ModuleEncoding.Source => module.text
      case ModuleEncoding.Annotated => write(Envelope("edusquirrel-module", Version, format.kind, module.text, module.meta, dependencies(libraries)))
    }))
  }

  def writeProject(raw: RawProgram, format: ProgrammingProjectFormat): Array[Byte] = format match {
    case ProgrammingProjectFormat.SingleFile(moduleFormat) =>
      check(raw.modules.size == 1, "A single-file project must already contain exactly one module.")
      val module = raw.modules.head
      if moduleFormat.encoding == ModuleEncoding.Source then
        check(module.meta == ModuleMeta.empty && raw.dependencies.isEmpty,
          "Plain source cannot store separate metadata or dependencies; use an annotated module or an archive.")
      moduleBytes(module, moduleFormat, raw.dependencies)
    case ProgrammingProjectFormat.Archive(_) =>
      check(raw.modules.size < ZipDirectory.MaxEntries, "Too many project modules.")
      check(!raw.modules.exists(_.id.path == ManifestPath), "project.json is reserved for the archive manifest.")
      val manifest = Manifest("edusquirrel-project", Version,
        raw.modules.map(module => ManifestModule(module.id, module.format, module.meta)), dependencies(raw.dependencies))
      val files = ZipArchive.Entry(ManifestPath, bounded(ProjectText.encode(write(manifest)))) +:
        raw.modules.map(module => ZipArchive.Entry(module.id.path, moduleBytes(module, module.format, Set.empty)))
      check(files.map(_.content.length.toLong).sum <= ZipDirectory.MaxArchiveBytes, "Expanded project size exceeds 64 MiB.")
      val result = ZipArchive.write(files)
      check(result.length <= ZipDirectory.MaxArchiveBytes, "The project archive exceeds 64 MiB.")
      result
  }
}

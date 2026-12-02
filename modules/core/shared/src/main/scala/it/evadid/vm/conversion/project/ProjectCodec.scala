package it.evadid.vm.conversion.project

import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.projectexport.ZipArchive
import upickle.default.*
import scala.concurrent.{ExecutionContext, Future}
import scala.util.Try
import scala.util.control.NonFatal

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
  private def description(error: Throwable): String = Option(error.getMessage).getOrElse(error.getClass.getSimpleName).take(200)
  private def archivePaths(ids: Vector[ModuleId]): Unit = {
    val paths = ids.map(_.path).toSet
    val conflict = ids.find(id => id.path.indices.exists(index => id.path(index) == '/' && paths(id.path.take(index))))
    check(conflict.isEmpty, s"A project file is also used as a directory: ${conflict.map(_.path).getOrElse("")}")
  }
  private def dependencies(values: Set[BeDependency]): Vector[BeDependency] = values.toVector.sortBy(value => write(value))
  private def bounded(bytes: Array[Byte]): Array[Byte] = {
    check(bytes.length <= ZipDirectory.MaxFileBytes, "A project file exceeds 16 MiB.")
    bytes
  }

  /** Both ordinary files and ZIPs cross the same asynchronous, non-throwing read boundary. */
  def readProject(bytes: Array[Byte], format: ProgrammingProjectFormat)(using ExecutionContext): Future[Either[ProjectError, RawProgram]] = {
    val input = Try {
      check(bytes.length <= ZipDirectory.MaxArchiveBytes, "The project exceeds 64 MiB.")
      bytes.clone()
    }
    Future.fromTry(input).flatMap { copied => format match {
      case ProgrammingProjectFormat.SingleFile(module) => Future(readSingle(copied, module))
      case ProgrammingProjectFormat.Archive(_) =>
        Future(ZipDirectory.read(copied)).flatMap(_.foldLeft(Future.successful(Vector.empty[(ModuleId, Array[Byte])])) { (previous, entry) =>
          previous.flatMap { files =>
            val expanded = if entry.method == 0 then Future.successful(entry.compressed)
              else ProjectInflater.inflate(entry.compressed, entry.size)
            expanded.recoverWith { case NonFatal(error) =>
              Future.failed(ProjectError(s"Cannot decompress ${entry.id.path}: ${description(error)}", Some(entry.id), Some(error)))
            }.map { content =>
              if content.length != entry.size || ZipArchive.crc32(content) != entry.checksum then
                throw ProjectError(s"ZIP size or checksum disagrees for ${entry.id.path}", Some(entry.id))
              files :+ (entry.id -> content)
            }
          }
        }).map(readArchive)
    }}.map[Either[ProjectError, RawProgram]](Right(_)).recover {
      case failure: ProjectError => Left(failure)
      case NonFatal(error) => Left(ProjectError(s"Cannot read project: ${description(error)}",
        underlying = Some(error)))
    }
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
    archivePaths(files.map(_._1))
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
      archivePaths(ModuleId(ManifestPath) +: raw.modules.map(_.id))
      raw.modules.foreach(module => check(ProjectText.encode(module.id.path).length <= 65535, s"ZIP path is too long: ${module.id.path.take(80)}"))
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

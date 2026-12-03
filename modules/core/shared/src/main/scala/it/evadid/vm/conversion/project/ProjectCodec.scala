package it.evadid.vm.conversion.project

import it.evadid.core.util.InfoUtil
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import upickle.default.*
import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}
import scala.util.Try
import scala.util.control.NonFatal

/** Storage only: it never parses, splits, translates or rearranges a module's source. */
private[conversion] object ProjectCodec {
  private val ManifestPath = "project.json"
  private val Version = 1

  /** When archive entries were modified unless the writer is told: a fixed time, so archives are reproducible. */
  val fixedTime: Instant = Instant.parse("2026-01-01T00:00:00Z")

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
      case ProgrammingProjectFormat.Archive(_) => archiveFiles(copied).map(readArchive)
      case ProgrammingProjectFormat.BlueJ(_) => archiveFiles(copied).map(readBlueJ)
    }}.map[Either[ProjectError, RawProgram]](Right(_)).recover {
      case failure: ProjectError => Left(failure)
      case NonFatal(error) => Left(ProjectError(s"Cannot read project: ${description(error)}",
        underlying = Some(error)))
    }
  }

  /** A ZIP's files, decompressed and checksum-checked, by their archive paths. */
  private def archiveFiles(bytes: Array[Byte])(using ExecutionContext): Future[Vector[(ModuleId, Array[Byte])]] =
    Future(ZipDirectory.read(bytes)).flatMap(_.foldLeft(Future.successful(Vector.empty[(ModuleId, Array[Byte])])) { (previous, entry) =>
      previous.flatMap { files =>
        val expanded = if entry.method == 0 then Future.successful(entry.compressed)
          else ProjectInflater.inflate(entry.compressed, entry.size)
        expanded.recoverWith { case NonFatal(error) =>
          Future.failed(ProjectError(s"Cannot decompress ${entry.id.path}: ${description(error)}", Some(entry.id), Some(error)))
        }.map { content =>
          if content.length != entry.size || ZipDirectory.crc32(content) != entry.checksum then
            throw ProjectError(s"ZIP size or checksum disagrees for ${entry.id.path}", Some(entry.id))
          files :+ (entry.id -> content)
        }
      }
    })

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

  private val blueJFiles = Set("package.bluej", "README.TXT")
  private val javaSource = ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source)

  /** A BlueJ project's classes: the files of its one folder (or of the archive's root) read as a manifest-free archive,
    * without BlueJ's `package.bluej` and `README.TXT`. Library classes are ordinary modules here.
    */
  def readBlueJ(files: Vector[(ModuleId, Array[Byte])]): RawProgram = {
    val folders = files.map(_._1.path.takeWhile(_ != '/')).distinct
    val inFolder = if folders.size == 1 && files.forall(_._1.path.contains('/')) then
      files.map((id, bytes) => ModuleId(id.path.substring(id.path.indexOf('/') + 1)) -> bytes) else files
    readArchive(inFolder.filterNot((id, _) => blueJFiles(id.path)))
  }

  private def moduleBytes(module: RawModule, format: ModuleFormat, libraries: Set[BeDependency]): Array[Byte] = {
    check(module.format.kind == format.kind, "The storage codec cannot change a module's language or grammar entry point.")
    bounded(ProjectText.encode(format.encoding match {
      case ModuleEncoding.Source => module.text
      case ModuleEncoding.Annotated => write(Envelope("edusquirrel-module", Version, format.kind, module.text, module.meta, dependencies(libraries)))
    }))
  }

  /** Archives' entries are modified at `modified`. */
  def writeProject(raw: RawProgram, format: ProgrammingProjectFormat, modified: Instant): Array[Byte] = format match {
    case ProgrammingProjectFormat.SingleFile(moduleFormat) =>
      check(raw.modules.size == 1, "A single-file project must already contain exactly one module.")
      val module = raw.modules.head
      if moduleFormat.encoding == ModuleEncoding.Source then
        check(module.meta == ModuleMeta.empty && raw.dependencies.isEmpty,
          "Plain source cannot store separate metadata or dependencies; use an annotated module or an archive.")
      moduleBytes(module, moduleFormat, raw.dependencies)
    case ProgrammingProjectFormat.Archive(_) =>
      check(!raw.modules.exists(_.id.path == ManifestPath), "project.json is reserved for the archive manifest.")
      archivePaths(ModuleId(ManifestPath) +: raw.modules.map(_.id))
      val manifest = Manifest("edusquirrel-project", Version,
        raw.modules.map(module => ManifestModule(module.id, module.format, module.meta)), dependencies(raw.dependencies))
      zipped((ManifestPath -> bounded(ProjectText.encode(write(manifest)))) +:
        raw.modules.map(module => module.id.path -> moduleBytes(module, module.format, Set.empty)), modified)
    case ProgrammingProjectFormat.BlueJ(title) => blueJ(raw, title, modified)
  }

  private def zipped(files: Vector[(String, Array[Byte])], modified: Instant): Array[Byte] = {
    check(files.size <= ZipDirectory.MaxEntries, "Too many project modules.")
    files.foreach((path, _) => check(ProjectText.encode(path).length <= 65535, s"ZIP path is too long: ${path.take(80)}"))
    check(files.map(_._2.length.toLong).sum <= ZipDirectory.MaxArchiveBytes, "Expanded project size exceeds 64 MiB.")
    val result = ZipDirectory.write(files, modified)
    check(result.length <= ZipDirectory.MaxArchiveBytes, "The project archive exceeds 64 MiB.")
    result
  }

  /** The folder `title` names ([[InfoUtil.fileNameSafe]]) with the classes, `package.bluej` (each class a target, in
    * module order) and `README.TXT`, which names the classes of the program's dependencies: BlueJ keeps libraries as
    * their classes only, and no meta information.
    */
  private def blueJ(raw: RawProgram, title: String, modified: Instant): Array[Byte] = {
    raw.modules.foreach(module => check(module.format == javaSource && module.meta == ModuleMeta.empty && module.id.path.endsWith(".java") &&
      !module.id.path.contains('/'), s"A BlueJ project holds Java classes in its folder only, without meta information: ${module.id.path}"))
    val classes = raw.modules.map(_.id.path.stripSuffix(".java"))
    val libraryClasses = raw.dependencies.toVector.map(KnownDependencies.javaClass(_).filter(classes.contains))
    check(libraryClasses.forall(_.nonEmpty), "A BlueJ project keeps libraries only as their classes.")
    val folder = InfoUtil.fileNameSafe(title)
    zipped((s"$folder/" -> Array.emptyByteArray) +:
      (raw.modules.map(module => s"$folder/${module.id.path}" -> moduleBytes(module, javaSource, Set.empty)) ++ Vector(
        s"$folder/package.bluej" -> ProjectText.encode(packageFile(classes)),
        s"$folder/README.TXT" -> ProjectText.encode(readme(title, classes.filter(libraryClasses.flatten.contains))))), modified)
  }

  /** BlueJ's project file: the classes as targets in a grid. */
  private def packageFile(classes: Vector[String]): String = {
    val targets = classes.zipWithIndex.flatMap { (name, index) =>
      val number = index + 1
      Seq(s"target$number.name=$name", s"target$number.type=ClassTarget", s"target$number.showInterface=false",
        s"target$number.x=${70 + (index % 4) * 150}", s"target$number.y=${30 + (index / 4) * 90}",
        s"target$number.width=120", s"target$number.height=50", s"target$number.naviview.expanded=false")
    }
    (Seq("#BlueJ package file", "package.numDependencies=0", s"package.numTargets=${classes.size}",
      "package.editor.width=900", "package.editor.height=600", "package.editor.x=40", "package.editor.y=40",
      "project.charset=UTF-8", "readme.name=@README", "readme.x=10", "readme.y=10") ++ targets).mkString("", "\n", "\n")
  }

  private def readme(title: String, libraries: Vector[String]): String = {
    val libraryNote = if libraries.isEmpty then "" else
      s"\nLIBRARIES: ${libraries.mkString(", ")} provide the workbook's ${if libraries.size == 1 then "library" else "libraries"} " +
        "outside the workbook. Their data and behaviour match the exercise.\n"
    s"""------------------------------------------------------------------------
       |This is the project README file.
       |------------------------------------------------------------------------
       |
       |PROJECT TITLE: ${title.trim}
       |PURPOSE OF PROJECT: Exported from the EduSquirrel workbook to continue working in BlueJ.
       |HOW TO START THIS PROJECT: Compile all classes, then call a class's static main method.
       |$libraryNote""".stripMargin
  }
}

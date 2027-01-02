package it.evadid.vm.conversion.project

import it.evadid.core.util.io.JsonText
import it.evadid.core.util.time.InfoUtil
import it.evadid.core.util.io.zip.{TarGzArchive, ZipArchive, ZipArchiveError}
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
      dependencies: Vector[BeDependency]) derives ReadWriter

  private case class ManifestModule(path: String, format: ModuleFormat) derives ReadWriter

  private case class Manifest(schema: String, version: Int, modules: Vector[ManifestModule],
      dependencies: Vector[BeDependency]) derives ReadWriter

  private def check(condition: Boolean, reason: String): Unit = if !condition then throw ProjectError(reason)

  private def description(error: Throwable): String = Option(error.getMessage).getOrElse(error.getClass.getSimpleName).take(200)

  private def archivePaths(ids: Vector[String]): Unit = {
    val paths = ids.toSet
    val conflict = ids.find(path => path.indices.exists(index => path(index) == '/' && paths(path.take(index))))
    check(conflict.isEmpty, s"A project file is also used as a directory: ${conflict.getOrElse("")}")
  }

  private def dependencies(values: Set[BeDependency]): Vector[BeDependency] = values.toVector.sortBy(value => JsonText.write(value))

  private def bounded(bytes: Array[Byte]): Array[Byte] = {
    check(bytes.length <= ZipArchive.Limits.Projects.maxFileBytes, "A project file exceeds 16 MiB.")
    bytes
  }

  /** Both ordinary files and ZIPs cross the same asynchronous, non-throwing read boundary. */
  def readProject(bytes: Array[Byte], format: ProgrammingProjectFormat)(using ExecutionContext): Future[Either[ProjectError, RawProgram]] = {
    val input = Try {
      check(bytes.length <= ZipArchive.Limits.Projects.maxArchiveBytes, "The project exceeds 64 MiB.")
      bytes.clone()
    }
    Future.fromTry(input).flatMap { copied =>
      format match {
        case ProgrammingProjectFormat.SingleFile(module) => Future(readSingle(copied, module))
        case ProgrammingProjectFormat.Archive(_) => archiveFiles(copied).map(readArchive)
        case ProgrammingProjectFormat.BlueJ(_) | ProgrammingProjectFormat.PythonFolder(_) => archiveFiles(copied).map(readFolder)
      }
    }.map[Either[ProjectError, RawProgram]](Right(_)).recover {
      case failure: ProjectError => Left(failure)
      case NonFatal(error) => Left(ProjectError(s"Cannot read project: ${description(error)}",
        underlying = Some(error)))
    }
  }

  /** A ZIP's or a gzip-compressed tar's ([[TarGzArchive]], told apart by its first bytes) files, decompressed and
    * checksum-checked, by their archive paths.
    */
  private def archiveFiles(bytes: Array[Byte])(using ExecutionContext): Future[Vector[(ModuleIdPathBased, Array[Byte])]] =
    (if TarGzArchive.isGzip(bytes) then TarGzArchive.files(bytes, ZipArchive.Limits.Projects) else ZipArchive.files(bytes, ZipArchive.Limits.Projects)).map(_.map((path, content) => ModuleIdPathBased(path) -> content)).recoverWith {
      case failure: ZipArchiveError =>
        Future.failed(ProjectError(failure.message, failure.path.map(ModuleIdPathBased(_)), failure.underlying))
    }

  def readSingle(bytes: Array[Byte], format: ModuleFormat): RawProgram = {
    val text = ProjectText.decode(bounded(bytes))
    format.encoding match {
      case ModuleEncoding.Source => RawProgram.of(TextBasedProgramModule(ModuleId.forKind(format.kind), format, text))
      case ModuleEncoding.Annotated =>
        val envelope = JsonText.read[Envelope](text)
        check(envelope.schema == "edusquirrel-module" && envelope.version == Version, "Unknown annotated module schema or version.")
        check(envelope.kind == format.kind, "The annotated module's kind disagrees with its file format.")
        RawProgram.of(TextBasedProgramModule(ModuleId.forKind(format.kind), format, envelope.text), dependencies = envelope.dependencies.toSet)
    }
  }

  /** Entries are already decompressed and checksum-checked; the archive's paths supply their identity. An archive
    * without modules fails ([[ProjectError.NoProgram]]).
    */
  def readArchive(files: Vector[(ModuleIdPathBased, Array[Byte])]): RawProgram = {
    val byPath = files.toMap
    check(byPath.size == files.size, "Duplicate project archive paths.")
    archivePaths(files.map(_._1.path))
    byPath.get(ModuleIdPathBased(ManifestPath)) match {
      case None =>
        val loaded = files.map { (id, bytes) =>
          val format = ModuleFormat.forFileName(id.path).getOrElse(throw ProjectError(s"Unknown module extension: ${id.path}", Some(id)))
          id -> readSingle(bytes, format)
        }
        program(loaded.map((id, read) => read.modules.head.copy(id = id)), loaded.flatMap(_._2.dependencies).toSet)
      case Some(bytes) =>
        val manifest = JsonText.read[Manifest](ProjectText.decode(bounded(bytes)))
        check(manifest.schema == "edusquirrel-project" && manifest.version == Version, "Unknown project manifest schema or version.")
        val ids = manifest.modules.map(entry => Try(ModuleIdPathBased(entry.path)).getOrElse(throw ProjectError(s"Invalid module path: ${entry.path}")))
        check(ids.distinct.size == ids.size, "Duplicate module paths in project manifest.")
        check(!ids.contains(ModuleIdPathBased(ManifestPath)), "The project manifest cannot also be a module.")
        check(ids.toSet == byPath.keySet - ModuleIdPathBased(ManifestPath), "Project manifest entries and archive files disagree.")
        val modules = manifest.modules.zip(ids).map { (entry, id) =>
          val loaded = readSingle(byPath(id), entry.format)
          if entry.format.encoding == ModuleEncoding.Annotated then
            check(loaded.dependencies.isEmpty, "Archive module dependencies belong in the project manifest.")
          loaded.modules.head.copy(id = id)
        }
        program(modules, manifest.dependencies.toSet)
    }
  }

  private def program(modules: Vector[TextBasedProgramModule], dependencies: Set[BeDependency]): RawProgram =
    RawProgram.fromModules(modules, dependencies).getOrElse(throw ProjectError.NoProgram)

  private val blueJFiles = Set("package.bluej", "README.TXT")
  private val javaSource = ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source)
  private val pythonSource = ModuleFormat(SourceKind.PythonModule, ModuleEncoding.Source)

  /** A project folder's modules, a BlueJ project's classes or a Python folder's files: the files of the archive's one
    * folder (or of its root) read as a manifest-free archive, without BlueJ's `package.bluej` and `README.TXT`. Libraries'
    * files are ordinary modules here.
    */
  def readFolder(files: Vector[(ModuleIdPathBased, Array[Byte])]): RawProgram = {
    val folders = files.map(_._1.path.takeWhile(_ != '/')).distinct
    val inFolder = if folders.size == 1 && files.forall(_._1.path.contains('/')) then
      files.map((id, bytes) => ModuleIdPathBased(id.path.substring(id.path.indexOf('/') + 1)) -> bytes) else files
    readArchive(inFolder.filterNot((id, _) => blueJFiles(id.path)))
  }

  private def moduleBytes(module: TextBasedProgramModule, format: ModuleFormat, libraries: Set[BeDependency]): Array[Byte] = {
    check(module.format.kind == format.kind, "The storage codec cannot change a module's language or grammar entry point.")
    bounded(ProjectText.encode(format.encoding match {
      case ModuleEncoding.Source => module.text
      case ModuleEncoding.Annotated => JsonText.write(Envelope("edusquirrel-module", Version, format.kind, module.text, dependencies(libraries)))
    }))
  }

  /** Archives' entries are modified at `modified`. */
  def writeProject(raw: RawProgram, format: ProgrammingProjectFormat, modified: Instant): Array[Byte] = format match {
    case ProgrammingProjectFormat.SingleFile(moduleFormat) =>
      check(raw.modules.size == 1, "A single-file project must already contain exactly one module.")
      val module = raw.modules.head
      if moduleFormat.encoding == ModuleEncoding.Source then
        check(raw.dependencies.isEmpty, "Plain source cannot store dependencies; use an annotated module or an archive.")
      moduleBytes(module, moduleFormat, raw.dependencies)
    case ProgrammingProjectFormat.Archive(_) =>
      val paths = raw.modules.map(module => module.id.fileName(module.format.kind))
      check(!paths.contains(ManifestPath), "project.json is reserved for the archive manifest.")
      archivePaths(ManifestPath +: paths)
      val manifest = Manifest("edusquirrel-project", Version,
        raw.modules.zip(paths).map((module, path) => ManifestModule(path, module.format)), dependencies(raw.dependencies))
      zipped((ManifestPath -> bounded(ProjectText.encode(JsonText.write(manifest)))) +:
        raw.modules.zip(paths).map((module, path) => path -> moduleBytes(module, module.format, Set.empty)), modified)
    case ProgrammingProjectFormat.BlueJ(title) => blueJ(raw, title, modified)
    case ProgrammingProjectFormat.PythonFolder(title) =>
      folder(title, raw.modules.map(module => module.id.fileName(SourceKind.PythonModule) -> moduleBytes(module, pythonSource, Set.empty)), modified)
  }

  private def zipped(files: Vector[(String, Array[Byte])], modified: Instant): Array[Byte] = {
    check(files.size <= ZipArchive.Limits.Projects.maxEntries, "Too many project modules.")
    files.foreach((path, _) => check(ProjectText.encode(path).length <= 65535, s"ZIP path is too long: ${path.take(80)}"))
    check(files.map(_._2.length.toLong).sum <= ZipArchive.Limits.Projects.maxArchiveBytes, "Expanded project size exceeds 64 MiB.")
    val result = ZipArchive.write(files, modified).fold(
      failure => throw ProjectError(failure.message, failure.path.map(ModuleIdPathBased(_)), failure.underlying), identity)
    check(result.length <= ZipArchive.Limits.Projects.maxArchiveBytes, "The project archive exceeds 64 MiB.")
    result
  }

  /** The folder `title` names ([[InfoUtil.fileNameSafe]]) with `files`. */
  private def folder(title: String, files: Vector[(String, Array[Byte])], modified: Instant): Array[Byte] = {
    val name = InfoUtil.fileNameSafe(title)
    zipped((s"$name/" -> Array.emptyByteArray) +: files.map((path, bytes) => s"$name/$path" -> bytes), modified)
  }

  /** The [[folder]] with the classes, `package.bluej` (each class a target, in
    * module order) and `README.TXT`, which names the classes of the program's dependencies: BlueJ keeps libraries as
    * their classes only.
    */
  private def blueJ(raw: RawProgram, title: String, modified: Instant): Array[Byte] = {
    val paths = raw.modules.map(_.id.fileName(SourceKind.JavaCompilationUnit))
    raw.modules.zip(paths).foreach((module, path) => check(module.format == javaSource && path.endsWith(".java") &&
      !path.contains('/'), s"A BlueJ project holds Java classes in its folder only: $path"))
    val classes = paths.map(_.stripSuffix(".java"))
    val libraryClasses = raw.dependencies.toVector.map(KnownDependencies.javaClass(_).filter(classes.contains))
    check(libraryClasses.forall(_.nonEmpty), "A BlueJ project keeps libraries only as their classes.")
    folder(title, raw.modules.zip(paths).map((module, path) => path -> moduleBytes(module, javaSource, Set.empty)) ++ Vector(
      "package.bluej" -> ProjectText.encode(packageFile(classes)),
      "README.TXT" -> ProjectText.encode(readme(title, classes.filter(libraryClasses.flatten.contains)))), modified)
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

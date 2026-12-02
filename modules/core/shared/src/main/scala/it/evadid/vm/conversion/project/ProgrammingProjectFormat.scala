package it.evadid.vm.conversion.project

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.naming.BeEntityName
import upickle.default.*

/** A grammar entry point, independent of how its text is packaged. */
enum SourceKind(val language: ProgrammingLanguage, val extension: String, val persistedName: String) {
  case JavaCompilationUnit extends SourceKind(Java, "java", "java-compilation-unit")
  case JavaStatements extends SourceKind(Java, "jsh", "java-statements")
  case PythonModule extends SourceKind(Python, "py", "python-module")
  case SnapProject extends SourceKind(SnapLanguage, "xml", "snap-project")
}
object SourceKind {
  given ReadWriter[SourceKind] = readwriter[String].bimap(_.persistedName,
    name => values.find(_.persistedName == name).getOrElse(throw IllegalArgumentException(s"Unknown source kind: $name")))
}

enum ModuleEncoding(val persistedName: String) {
  case Source extends ModuleEncoding("source")
  case Annotated extends ModuleEncoding("annotated")
}
object ModuleEncoding {
  given ReadWriter[ModuleEncoding] = readwriter[String].bimap(_.persistedName,
    name => values.find(_.persistedName == name).getOrElse(throw IllegalArgumentException(s"Unknown module encoding: $name")))
}

final case class ModuleFormat(kind: SourceKind, encoding: ModuleEncoding) derives ReadWriter {
  def fileExtension: String = encoding match {
    case ModuleEncoding.Source => kind.extension
    case ModuleEncoding.Annotated => if kind == SourceKind.SnapProject then "evasnap" else "eva" + kind.extension
  }
}
object ModuleFormat {
  def forFileName(name: String): Option[ModuleFormat] = {
    val file = name.substring(name.lastIndexOf('/') + 1)
    val extension = file.split('.').lastOption.getOrElse("").toLowerCase(java.util.Locale.ROOT)
    for {
      kind <- SourceKind.values.toSeq
      encoding <- ModuleEncoding.values.toSeq
      format = ModuleFormat(kind, encoding)
      if file.contains('.') && format.fileExtension == extension
    } yield format
  }.headOption
}

enum ModuleSplitting(val persistedName: String) {
  case OneModulePerClass extends ModuleSplitting("one-module-per-class")
  case OneModulePerPart extends ModuleSplitting("one-module-per-part")
}
object ModuleSplitting {
  given ReadWriter[ModuleSplitting] = readwriter[String].bimap(_.persistedName,
    name => values.find(_.persistedName == name).getOrElse(throw IllegalArgumentException(s"Unknown module splitting: $name")))
}

/** Layout is an instruction to a language writer; the storage codec never rearranges or converts modules. */
final case class ArchiveLayout(classes: ModuleFormat, classOverrides: Map[BeEntityName, ModuleFormat],
    globalCode: ModuleFormat, unusedCode: Option[ModuleFormat], splitting: ModuleSplitting) derives ReadWriter
object ArchiveLayout {
  val default: ArchiveLayout = ArchiveLayout(ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source), Map.empty,
    ModuleFormat(SourceKind.JavaStatements, ModuleEncoding.Source), Some(ModuleFormat(SourceKind.JavaStatements, ModuleEncoding.Source)),
    ModuleSplitting.OneModulePerClass)
}

enum ProgrammingProjectFormat derives ReadWriter {
  @upickle.implicits.key("single-file") case SingleFile(module: ModuleFormat)
  @upickle.implicits.key("archive") case Archive(layout: ArchiveLayout)
}
object ProgrammingProjectFormat {
  def forFileName(name: String): Option[ProgrammingProjectFormat] =
    if name.toLowerCase(java.util.Locale.ROOT).endsWith(".zip") then Some(Archive(ArchiveLayout.default))
    else ModuleFormat.forFileName(name).map(SingleFile(_))
}

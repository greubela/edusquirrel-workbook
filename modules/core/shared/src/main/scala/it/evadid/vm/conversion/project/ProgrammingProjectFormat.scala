package it.evadid.vm.conversion.project

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, EvaLanguage, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.naming.BeEntityName
import java.util.Locale
import upickle.default.*
import upickle.implicits.key

/** A grammar entry point, independent of how its text is packaged; Eva's text is the shared tree's state as JSON
  * ([[it.evadid.vm.state.ProgrammingState.serializer]]).
  */
enum SourceKind(val language: ProgrammingLanguage, val extension: String, val persistedName: String) {
  case JavaCompilationUnit extends SourceKind(Java, "java", "java-compilation-unit")
  case JavaStatements extends SourceKind(Java, "jsh", "java-statements")
  case PythonModule extends SourceKind(Python, "py", "python-module")
  case SnapProject extends SourceKind(SnapLanguage, "xml", "snap-project")
  case EvaExpression extends SourceKind(EvaLanguage, "evacode", "eva-expression")
  /** An Arduino sketch: global declarations, functions and `struct`s, started by `setup()` and `loop()`. */
  case ArduinoSketch extends SourceKind(ArduinoC, "ino", "arduino-sketch")

  /** Whether a module of this kind holds module code beside its classes (statements, functions and variables outside
    * any class), which the structure editors edit as an owner of its own
    * ([[it.evadid.vm.conversion.layer.StructurePath.moduleCode]]): a Python module, Java's loose statements (`.jsh`) and an
    * Arduino sketch.
    */
  def holdsModuleCode: Boolean = this == PythonModule || this == JavaStatements || this == ArduinoSketch
}

object SourceKind {
  /** The kind a whole program written as one text of `language` is: a Java compilation unit, a Python module, a Snap
    * project or an Eva expression.
    */
  def ofText(language: ProgrammingLanguage): Option[SourceKind] = values.find(_.language == language)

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
    val extension = file.split('.').lastOption.getOrElse("").toLowerCase(Locale.ROOT)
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

/** Layout is an instruction to a language writer; the storage codec never rearranges or converts modules.
  * `unusedCode` is the format of the module holding the unused code (`UnusedCode.java`, `UnusedCode.jsh`, `unused_code.py`); `None`
  * leaves it out.
  */
final case class ArchiveLayout(classes: ModuleFormat, classOverrides: Map[BeEntityName, ModuleFormat],
    globalCode: ModuleFormat, unusedCode: Option[ModuleFormat], splitting: ModuleSplitting) derives ReadWriter

object ArchiveLayout {
  val default: ArchiveLayout = ArchiveLayout(ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source), Map.empty,
    ModuleFormat(SourceKind.JavaStatements, ModuleEncoding.Source), Some(ModuleFormat(SourceKind.JavaStatements, ModuleEncoding.Source)),
    ModuleSplitting.OneModulePerClass)
}

enum ProgrammingProjectFormat derives ReadWriter {
  @key("single-file") case SingleFile(module: ModuleFormat)
  /** A ZIP of the modules and the `project.json` manifest. */
  @key("archive") case Archive(layout: ArchiveLayout)
  /** A ZIP of one BlueJ project: a folder named after `title` with a Java compilation unit per class (the program's
    * libraries as classes too), `package.bluej` and `README.TXT`; no manifest.
    */
  @key("bluej") case BlueJ(title: String)

  /** The extension of files in this format. */
  def fileExtension: String = this match {
    case SingleFile(module) => module.fileExtension
    case _: Archive | _: BlueJ => "zip"
  }
}

object ProgrammingProjectFormat {
  def forFileName(name: String): Option[ProgrammingProjectFormat] =
    if Seq(".zip", ".tar.gz", ".tgz").exists(name.toLowerCase(Locale.ROOT).endsWith) then Some(Archive(ArchiveLayout.default))
    else ModuleFormat.forFileName(name).map(SingleFile(_))
}

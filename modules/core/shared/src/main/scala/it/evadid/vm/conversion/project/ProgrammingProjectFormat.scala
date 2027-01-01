package it.evadid.vm.conversion.project

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, EvaLanguage, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.naming.BeEntityName
import java.util.Locale
import upickle.default.*
import upickle.implicits.key

/** A grammar entry point, independent of how its text is packaged; Eva's text is the shared tree's state as JSON
  * ([[it.evadid.vm.state.ProgrammingState.serializer]]). A file of a kind ends in its language's file ending unless
  * the kind has an ending of its own (`ownExtension`, Java's loose statements: `.jsh`).
  */
enum SourceKind(val language: ProgrammingLanguage, ownExtension: Option[String] = None, val mediaType: String = "text/plain")
    derives ReadWriter {
  @key("java-compilation-unit") case JavaCompilationUnit extends SourceKind(Java)
  @key("java-statements") case JavaStatements extends SourceKind(Java, Some("jsh"))
  @key("python-module") case PythonModule extends SourceKind(Python, mediaType = "text/x-python")
  @key("snap-project") case SnapProject extends SourceKind(SnapLanguage, mediaType = "application/xml")
  @key("eva-expression") case EvaExpression extends SourceKind(EvaLanguage, mediaType = "application/json")
  /** An Arduino sketch: global declarations, functions and `struct`s, started by `setup()` and `loop()`. */
  @key("arduino-sketch") case ArduinoSketch extends SourceKind(ArduinoC, mediaType = "text/x-arduino")

  /** The file ending of a module of this kind, without the dot. */
  def extension: String = ownExtension.getOrElse(language.fileEnding)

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

  /** Whether the whole-program texts of `language` hold module code ([[SourceKind.holdsModuleCode]] of [[ofText]]):
    * Python's and Arduino C's, not Java's, whose loose statements are a kind of their own.
    */
  def holdsModuleCode(language: ProgrammingLanguage): Boolean = ofText(language).exists(_.holdsModuleCode)
}

enum ModuleEncoding derives ReadWriter {
  @key("source") case Source
  @key("annotated") case Annotated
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

enum ModuleSplitting derives ReadWriter {
  @key("one-module-per-class") case OneModulePerClass
  @key("one-module-per-part") case OneModulePerPart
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
  /** A ZIP of a folder named after `title` with the program's Python modules and the files of the libraries they use; no
    * manifest.
    */
  @key("python-folder") case PythonFolder(title: String)

  /** The extension of files in this format. */
  def fileExtension: String = this match {
    case SingleFile(module) => module.fileExtension
    case _: Archive | _: BlueJ | _: PythonFolder => "zip"
  }

  /** The media type of files in this format: a source file's kind's, an annotated file's plain text. */
  def mediaType: String = this match {
    case SingleFile(ModuleFormat(kind, ModuleEncoding.Source)) => kind.mediaType
    case _: SingleFile => "text/plain"
    case _: Archive | _: BlueJ | _: PythonFolder => "application/zip"
  }
}

object ProgrammingProjectFormat {
  /** One source file of `kind`. */
  def source(kind: SourceKind): ProgrammingProjectFormat = SingleFile(ModuleFormat(kind, ModuleEncoding.Source))

  def forFileName(name: String): Option[ProgrammingProjectFormat] =
    if Seq(".zip", ".tar.gz", ".tgz").exists(name.toLowerCase(Locale.ROOT).endsWith) then Some(Archive(ArchiveLayout.default))
    else ModuleFormat.forFileName(name).map(SingleFile(_))
}

package it.evadid.vm.conversion.dependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.code.defining.{BeDependency, LibraryFile}
import it.evadid.vm.code.defining.LibraryFile.Origin
import it.evadid.vm.conversion.cfamily.CFamilyTokens
import it.evadid.vm.conversion.layer.{SourceToken, TokenKind}
import it.evadid.vm.conversion.project.{ModuleId, SourceKind, TextBasedProgramModule}
import it.evadid.vm.conversion.pythoncode.{PythonBindings, PythonProgramParser, PythonTokens}

/** The files of the known libraries a finished text uses, by the names it writes: the one answer to which imports it
  * needs ([[pythonImports]]) and which files it takes along ([[delivered]]).
  */
private[conversion] object LibraryFilesUsed {
  /** The files of `language` whose class, or whose module with one of its names or in an import, `text` names, in
    * registry order. A name the program defines is its own.
    */
  def in(text: String, language: ProgrammingLanguage): Vector[LibraryFile] = language match {
    case Python =>
      val used = names(text, PythonTokens.scan(text), (before, after) => after.contains(".") || before.exists(Set("import", "from")))
      val classes = names(text, PythonTokens.scan(text), (_, _) => true)
      PythonLibraryModule.all.filter(module => used(module.file.name) || module.classes.exists(classes)) match {
        case Vector() => Vector.empty
        case found =>
          val own = ownNames(text)
          found.collect { case module if used(module.file.name) && !own(module.file.name) || module.classes.exists(name => classes(name) && !own(name)) => module.file }
      }
    case Java =>
      val tokens = CFamilyTokens.scan(text)._1
      val used = names(text, tokens, (_, _) => true) -- names(text, tokens, (before, _) => before.contains("class"))
      KnownDependencies.all.toVector.flatMap(_.filesIn(Java)).distinct.filter(file => used(file.name))
    case _ => Vector.empty
  }

  /** The names a Python program defines, or imports from no library. */
  private def ownNames(text: String): Set[String] = {
    val module = PythonProgramParser.parseModule(ModuleId.forKind(SourceKind.PythonModule), text)
    PythonBindings.anywhere(module) ++ PythonBindings.imported(module, PythonLibraryModule.of(_).isEmpty)
  }

  /** The names `text` writes other than after a dot, where the words or symbols beside them fit. */
  private def names(text: String, tokens: Vector[SourceToken], fits: (Option[String], Option[String]) => Boolean): Set[String] =
    tokens.indices.filter(tokens(_).kind == TokenKind.Word).filter { index =>
      val before = tokens.lift(index - 1).map(_.text(text))
      !before.contains(".") && fits(before, tokens.lift(index + 1).map(_.text(text)))
    }.map(tokens(_).text(text)).toSet

  /** The import statements a Python `text` without them needs for the libraries' names it writes. */
  def pythonImports(text: String): Vector[String] = in(text, Python).flatMap(file => PythonLibraryModule.of(file.name)).map(_.importLine)

  /** The import statements of everything `dependencies` offer a Python program, in registry order. */
  def pythonImports(dependencies: Set[BeDependency]): Vector[String] =
    PythonLibraryModule.all.filter(module => dependencies.exists(_.filesIn(Python).contains(module.file))).map(_.importLine)

  /** The libraries' files a program of `texts` takes along outside the workbook, with their parts and those these files use themselves. */
  def delivered(texts: Seq[String], language: ProgrammingLanguage): Vector[LibraryFile] = {
    def from(texts: Seq[String], found: Vector[LibraryFile]): Vector[LibraryFile] =
      texts.toVector.flatMap(in(_, language)).distinct.filter(file => file.origin == Origin.Delivered && !found.contains(file)) match {
        case Vector() => found
        case more =>
          val files = more.flatMap(_.withParts)
          from(files.map(_.text), found ++ files)
      }

    from(texts, Vector.empty)
  }

  /** The library whose file `module` is, by its language and file name, whatever its text (an older or changed copy is the
    * library too).
    */
  def ofModule(module: TextBasedProgramModule): Option[BeDependency] = module.id.importedAs.flatMap(name =>
    KnownDependencies.all.find(_.delivered(module.format.kind.language).exists(_.withParts.exists(_.name == name))))

  /** The library `file` belongs to. */
  def libraryOf(file: LibraryFile): Option[BeDependency] = KnownDependencies.all.find(_.files.values.exists(_.exists(_.withParts.contains(file))))
}

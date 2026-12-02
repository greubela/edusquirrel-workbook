package it.evadid.vm.editing.text

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.layer.*

import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.*
import it.evadid.workbook.interactions.programming.state.ProgrammingStatePythonStructured

/** Source ranges for Python's module, classes and functions, on the declarations of its syntax tree
  * ([[ProgramDeclarations]]).
  */
object PythonMethodEditing {
  val module: BeEntityName = BeEntityName.fromCodeString("__main__")

  def source(state: ProgrammingStatePythonStructured, owner: BeEntityName): Option[String] =
    if owner == module then Some(state.mainScript) else state.definedClasses.get(owner)

  def updated(state: ProgrammingStatePythonStructured, owner: BeEntityName, code: String): ProgrammingStatePythonStructured =
    if owner == module then state.withSource(state.definedClasses, code)
    else {
      val key = ownerAfter(owner, code)
      state.withSource(scala.collection.immutable.VectorMap.from(state.definedClasses.map { (existing, value) =>
        if existing == owner then key -> code else existing -> value
      }), state.mainScript)
    }

  /** The key of `owner`'s source once it is `code`: a class is stored under the name it declares. */
  def ownerAfter(owner: BeEntityName, code: String): BeEntityName =
    if owner == module then owner
    else ProgrammingStateConverter.source(code, AppLanguage.Python).declarations.topLevelClasses.headOption
      .map(clazz => BeEntityName.fromCodeString(clazz.name)).getOrElse(owner)

  /** The module's functions, or the methods of the classes in a class's source. */
  def functions(code: String, moduleScope: Boolean): Vector[FunctionDeclaration] = {
    val declarations = ProgrammingStateConverter.source(code, AppLanguage.Python).declarations
    if moduleScope then declarations.functions else declarations.topLevelClasses.flatMap(_.functions)
  }

  private val keywords = Set("False", "None", "True", "and", "as", "assert", "async", "await", "break", "class", "continue",
    "def", "del", "elif", "else", "except", "finally", "for", "from", "global", "if", "import", "in", "is", "lambda",
    "nonlocal", "not", "or", "pass", "raise", "return", "try", "while", "with", "yield")

  def validName(name: String): Boolean = name.headOption.exists(c => c.isLetter || c == '_') &&
    name.forall(c => c.isLetterOrDigit || c == '_') && !keywords(name)

  /** Whether the grammar reads all of `code` and its classes, functions and parameters have valid names. */
  def valid(code: String): Boolean = {
    val parsed = ProgrammingStateConverter.source(code, AppLanguage.Python)
    parsed.unreadable.isEmpty && parsed.declarations.classes.forall(owner => validName(owner.name)) &&
      parsed.declarations.allFunctions.forall(function => validName(function.name) &&
        function.parameters.filterNot(_.isMarker).forall(parameter => validName(parameter.name)))
  }

  def insert(code: String, declaration: String, moduleScope: Boolean): String = {
    val body = if moduleScope then declaration else SourceText.indent(declaration)
    // A class holding only `pass` loses it.
    val parsed = ProgrammingStateConverter.source(code, AppLanguage.Python)
    val placeholder = Option.when(!moduleScope)(parsed.declarations.topLevelClasses).collect {
      case Vector(owner) if parsed.onlyTriviaAround(0, code.length, Seq(owner.span)) => owner.members
    }.collect { case Vector(statement: OtherMemberDeclaration) if statement.kind == SourceMemberKind.EmptyBody => statement }
    val inserted = placeholder.fold(code.stripTrailing() + "\n\n" + body + "\n") { statement =>
      val suffix = code.drop(statement.span.end)
      val separator = if suffix.startsWith("\n") || suffix.startsWith("\r") then "" else "\n"
      code.take(SourceText.indentationStart(code, statement.span.start)) + body + separator + suffix
    }
    val main = Option.when(moduleScope)(functions(code, true).find(_.name == "main")).flatten
    main.fold(inserted)(function =>
      code.take(function.span.start) + body + "\n\n" + code.drop(function.span.start))
  }
}

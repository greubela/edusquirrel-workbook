package it.evadid.vm.editing

import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.*
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.pipeline.layer.Phase.Parsed
import it.evadid.vm.pipeline.pythoncode.{PythonClassDef, PythonComment, PythonFunctionDef, PythonPass}
import it.evadid.workbook.interactions.programming.state.ProgrammingStatePythonStructured

/** Source ranges for Python's module, classes and functions, on the declarations of its syntax tree
  * ([[PythonDeclarations]]).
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
    else SourceParsing.parse(code, SourceLanguage.Python).declarations.classes.headOption
      .map(clazz => BeEntityName.fromCodeString(clazz.name)).getOrElse(owner)

  /** The module's functions, or the methods of the classes in a class's source. */
  def functions(code: String, moduleScope: Boolean): Vector[PythonFunctionDeclaration] = {
    val declarations = SourceParsing.parse(code, SourceLanguage.Python).declarations
    if moduleScope then declarations.functions else declarations.classes.flatMap(_.functions)
  }

  private val keywords = Set("False", "None", "True", "and", "as", "assert", "async", "await", "break", "class", "continue",
    "def", "del", "elif", "else", "except", "finally", "for", "from", "global", "if", "import", "in", "is", "lambda",
    "nonlocal", "not", "or", "pass", "raise", "return", "try", "while", "with", "yield")

  def validName(name: String): Boolean = name.headOption.exists(c => c.isLetter || c == '_') &&
    name.forall(c => c.isLetterOrDigit || c == '_') && !keywords(name)

  /** Whether the grammar reads all of `code` and its classes, functions and parameters have valid names. */
  def valid(code: String): Boolean = {
    val parsed = SourceParsing.parse(code, SourceLanguage.Python)
    parsed.unreadable.isEmpty && parsed.syntax.subtree.forall {
      case owner: PythonClassDef[Parsed] @unchecked => validName(owner.name)
      case function: PythonFunctionDef[Parsed] @unchecked => validName(function.name) && function.parameters.forall(parameter => validName(parameter.name))
      case _ => true
    }
  }

  def insert(code: String, declaration: String, moduleScope: Boolean): String = {
    val body = if moduleScope then declaration else SourceText.indent(declaration)
    // A class holding only `pass` loses it.
    val placeholder = Option.when(!moduleScope)(SourceParsing.parse(code, SourceLanguage.Python).syntax.statements).collect {
      case Vector(owner: PythonClassDef[Parsed]) => owner.members.filterNot(_.isInstanceOf[PythonComment[Parsed]])
    }.collect { case Vector(placeholder: PythonPass[Parsed]) => placeholder }
    val base = placeholder.fold(code)(statement => code.take(SourceText.indentationStart(code, statement.span.start)))
    val main = Option.when(moduleScope)(functions(code, true).find(_.name == "main")).flatten
    main.fold(base.stripTrailing() + "\n\n" + body + "\n")(function =>
      code.take(function.span.start) + body + "\n\n" + code.drop(function.span.start))
  }
}

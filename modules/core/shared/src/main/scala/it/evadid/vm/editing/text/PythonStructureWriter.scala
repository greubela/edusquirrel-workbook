package it.evadid.vm.editing.text

import it.evadid.core.datastructures.language.AppLanguage.{ProgrammingLanguage, Python}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{AttributeDeclaration, OtherMemberDeclaration, ParameterDeclaration, SourceMemberKind, SourceText}

/** Python's [[StructureWriter]]: members go at the end of their class (replacing a lone `pass`), module functions before
  * `main`; an emptied class holds `pass`.
  */
object PythonStructureWriter extends StructureWriter {
  override def language: ProgrammingLanguage = Python

  private val keywords = Set("False", "None", "True", "and", "as", "assert", "async", "await", "break", "class", "continue",
    "def", "del", "elif", "else", "except", "finally", "for", "from", "global", "if", "import", "in", "is", "lambda",
    "nonlocal", "not", "or", "pass", "raise", "return", "try", "while", "with", "yield")

  override def validName(name: String): Boolean = name.headOption.exists(c => c.isLetter || c == '_') &&
    name.forall(c => c.isLetterOrDigit || c == '_') && !keywords(name)

  override def typesRequired: Boolean = false

  /** Whether the grammar reads all of `code` and its classes, functions and parameters have valid names. */
  override def readable(code: String): Boolean = {
    val parsed = ProgrammingStateConverter.source(code, Python)
    parsed.unreadable.isEmpty && parsed.declarations.classes.forall(owner => validName(owner.name)) &&
      parsed.declarations.allFunctions.forall(function => validName(function.name) &&
        function.parameters.filterNot(_.isMarker).forall(parameter => validName(parameter.name)))
  }

  override def classSource(name: String): String = s"class $name:\n    pass"

  override def function(name: String, parameters: String, returnType: String, isStatic: Boolean, inModuleCode: Boolean): String = {
    val receiver = if inModuleCode || isStatic then "" else "self" + (if parameters.nonEmpty then ", " else "")
    val returns = returnType match {
      case "" | "None" => ""
      case value => " -> " + value
    }
    val decorator = if isStatic && !inModuleCode then "@staticmethod\n" else ""
    s"${decorator}def $name($receiver$parameters)$returns:\n    pass"
  }

  override def constructor(className: String, parameters: String, assigned: Vector[String]): String = {
    val header = s"def __init__(self${if parameters.nonEmpty then ", " else ""}$parameters):\n"
    header + (if assigned.isEmpty then "    pass" else assigned.map(name => s"    self.$name = $name").mkString("\n"))
  }

  override def assigns(parameter: ParameterDeclaration, attributes: Vector[AttributeDeclaration]): Boolean = parameter.name != "self"

  override def attribute(value: StructureEdits.Attribute, inModuleCode: Boolean): String =
    value.name + Option.when(value.typeText.nonEmpty)(": " + value.typeText).getOrElse("") +
      " = " + Option(value.initializer).filter(_.nonEmpty).getOrElse("None")

  override def inserted(ownerText: String, declaration: String, inModuleCode: Boolean): String = insert(ownerText, declaration, inModuleCode)

  override def placeholder: Option[String] = Some("pass")

  def insert(code: String, declaration: String, moduleScope: Boolean): String = {
    val body = if moduleScope then declaration else SourceText.indent(declaration)
    // A class holding only `pass` loses it.
    val parsed = ProgrammingStateConverter.source(code, Python)
    val placeholder = Option.when(!moduleScope)(parsed.declarations.topLevelClasses).collect {
      case Vector(owner) if parsed.onlyTriviaAround(0, code.length, Seq(owner.span)) => owner.members
    }.collect { case Vector(statement: OtherMemberDeclaration) if statement.kind == SourceMemberKind.EmptyBody => statement }
    val inserted = placeholder.fold(code.stripTrailing() + "\n\n" + body + "\n") { statement =>
      val suffix = code.drop(statement.span.end)
      val separator = if suffix.startsWith("\n") || suffix.startsWith("\r") then "" else "\n"
      code.take(SourceText.indentationStart(code, statement.span.start)) + body + separator + suffix
    }
    val main = Option.when(moduleScope)(PythonMethodEditing.functions(code, true).find(_.name == "main")).flatten
    main.fold(inserted)(function =>
      code.take(function.span.start) + body + "\n\n" + code.drop(function.span.start))
  }
}

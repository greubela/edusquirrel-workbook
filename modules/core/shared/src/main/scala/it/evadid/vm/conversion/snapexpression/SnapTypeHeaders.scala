package it.evadid.vm.conversion.snapexpression

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.BeAssignVariable
import it.evadid.vm.types.BeDataType

/** Types Snap cannot show, kept in Snap's code-mapping headers, which Snap loads and saves unchanged and shows only
  * with its hidden codification setting:
  *
  *  - a custom block's `<header>` holds its function's signature, e.g. `def koch(laenge: float, tiefe: int) -> int:`;
  *  - the scene's `<headers>` holds, under [[VariablesKey]], one `name: type` line per program variable.
  *
  * Types are written in Python's spelling (`int`, `float`, `bool`, `str`). A missing, unknown or damaged entry is
  * ignored, so projects made in Snap read as before: a number slot is a `float`.
  */
object SnapTypeHeaders {
  /** The scene header key of the program variables' types. */
  val VariablesKey = "variables"

  private val spellings: Seq[(BeDataType, String)] =
    Seq(BeDataType.Int -> "int", BeDataType.Numeric -> "float", BeDataType.Boolean -> "bool", BeDataType.String -> "str")

  /** A list of items of a kept type is `list[int]`, `list[list[str]]`, …, as in Python. */
  def spelling(dataType: BeDataType): Option[String] = dataType match {
    case BeDataType.ListType(element) => spelling(element).map(item => s"list[$item]")
    case _ => spellings.collectFirst { case (`dataType`, name) => name }
  }
  def dataType(spelling: String): Option[BeDataType] = spelling.trim match {
    case ListSpelling(item) => dataType(item).map(BeDataType.ListType(_))
    case name => spellings.collectFirst { case (dataType, `name`) => dataType }
  }

  private val ListSpelling = "list\\[(.+)\\]".r

  private val identifier = "[A-Za-z_][A-Za-z0-9_]*"
  /** A type's spelling: a name, possibly with (nested) item types in brackets. */
  private val typeSpelling = "[A-Za-z_][A-Za-z0-9_\\[\\]]*"
  private val Signature = (s"\\s*def\\s+($identifier)\\s*\\((.*)\\)\\s*(?:->\\s*($typeSpelling)\\s*)?:\\s*").r
  private val Typed = (s"\\s*($identifier)\\s*:\\s*($typeSpelling)\\s*").r

  /** A function's signature with the types Snap can keep, or "" when it has none. */
  def functionHeader(definition: BeDefineFunction): String = {
    val parameters = definition.inputs.map(input => (SnapControlFlow.variableName(input), spelling(input.variableType)))
    val result = definition.outputs.flatMap(output => spelling(output.variableType))
    if parameters.forall(_._2.isEmpty) && result.isEmpty then ""
    else {
      val shown = parameters.map((name, typed) => typed.fold(name)(type_ => s"$name: $type_")).mkString(", ")
      s"def ${SnapExpressionSupport.pythonNameOf(definition)}($shown)${result.fold("")(type_ => s" -> $type_")}:"
    }
  }

  /** The parameter and result types a block header names; nothing for a header that is not a signature. */
  def parseFunctionHeader(header: String): (Map[String, BeDataType], Option[BeDataType]) = header match {
    case Signature(_, parameters, result) =>
      val typed = parameters.split(",").toSeq.collect { case Typed(name, type_) => dataType(type_).map(name -> _) }.flatten.toMap
      (typed, Option(result).flatMap(dataType))
    case _ => (Map.empty, None)
  }

  /** `name: type` lines for the program's variables of a type Snap can keep, or "" when there are none. */
  def variablesHeader(program: BeExpression): String =
    variableTypes(program).flatMap((name, dataType) => spelling(dataType).map(type_ => s"$name: $type_")).mkString("\n")

  /** Snap saves line breaks as carriage returns (`&#xD;`), so every line-break convention separates entries. */
  def parseVariablesHeader(header: String): Map[String, BeDataType] =
    header.split("[\r\n]+").toSeq.collect { case Typed(name, type_) => dataType(type_).map(name -> _) }.flatten.toMap

  /** The program's own variables (outside functions), in order, with the type they were declared with. */
  private def variableTypes(program: BeExpression): Seq[(String, BeDataType)] = {
    val statements = program match {
      case BeStartProgram(Some(sequence)) => sequence.body
      case BeStartProgram(None) => Nil
      case sequence: BeSequence => sequence.body
      case other => Seq(other)
    }
    statements.collect {
      case variable: BeDefineVariable => variable
      case BeAssignVariable(target, _) => target
    }.map(variable => SnapControlFlow.variableName(variable) -> variable.variableType).distinctBy(_._1)
  }
}

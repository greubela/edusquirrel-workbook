package it.evadid.vm.conversion.snapexpression

import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeSequence}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.tree.BeExpressionReference
import it.evadid.vm.code.usage.BeAssignVariable
import it.evadid.vm.types.{BeDataType, BeScope}

/** Types Snap cannot show, kept in Snap's code-mapping headers, which Snap loads and saves unchanged and shows only
  * with its hidden codification setting. Every function and every variable has its type in the header of the scope
  * that owns it, in one format:
  *
  *  - a function: its custom block's `<header>` starts with its signature, e.g. `def koch(laenge: float, tiefe: int) -> int:`;
  *  - a variable: one `name: type` line in the header of its scope. A function's own variables (script variables and
  *    loop counters) follow the signature, indented like a Python body; the program's variables, wherever startup
  *    first assigns them (also inside branches, loops and detached scripts), are lines of the scene's `<headers>`
  *    entry [[VariablesKey]]. A program variable that is the program's own (a Python module variable, a Java static
  *    field) rather than a local of `main` starts with `global`, as in Python: `global x: int`, or `global x` without a
  *    type Snap can keep. Snap keeps every program variable as a project variable; this keeps the difference.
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

  /** A name, possibly qualified by its class (`Main.count`, [[SnapStaticMembers]]). */
  private val identifier = "[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)*"
  /** A type's spelling: a name, possibly with (nested) item types in brackets. */
  private val typeSpelling = "[A-Za-z_][A-Za-z0-9_\\[\\]]*"
  private val Signature = (s"\\s*def\\s+($identifier)\\s*\\((.*)\\)\\s*(?:->\\s*($typeSpelling)\\s*)?:\\s*").r
  private val Typed = (s"\\s*($identifier)\\s*:\\s*($typeSpelling)\\s*").r

  /** The types a function's header keeps: its parameters', its result's and its own variables'. */
  final case class FunctionTypes(parameters: Map[String, BeDataType] = Map.empty, result: Option[BeDataType] = None,
      variables: Map[String, BeDataType] = Map.empty)

  /** A function's signature followed by the `name: type` lines of its own variables (`localNames`: the block's script
    * variables and loop counters), or "" when no type can be kept.
    */
  def functionHeader(definition: BeDefineFunction, localNames: Set[String]): String = {
    val parameters = definition.inputs.map(input => (SnapControlFlow.variableName(input), spelling(input.variableType)))
    val result = definition.outputs.flatMap(output => spelling(output.variableType))
    val parameterNames = parameters.map(_._1).toSet
    val variables = typedLines(variableTypes(definition.body.body).filter((name, _) => localNames(name) && !parameterNames(name)), "    ")
    if parameters.forall(_._2.isEmpty) && result.isEmpty && variables.isEmpty then ""
    else {
      val shown = parameters.map((name, typed) => typed.fold(name)(type_ => s"$name: $type_")).mkString(", ")
      (s"def ${SnapExpressionSupport.pythonNameOf(definition)}($shown)${result.fold("")(type_ => s" -> $type_")}:" +: variables)
        .mkString("\n")
    }
  }

  /** The types a block header names; nothing for a header that does not start with a signature. */
  def parseFunctionHeader(header: String): FunctionTypes = header.split("[\r\n]+").toSeq.filter(_.trim.nonEmpty) match {
    case Signature(_, parameters, result) +: variables =>
      FunctionTypes(typed(parameters.split(",").toSeq), Option(result).flatMap(dataType), typed(variables))
    case _ => FunctionTypes(Map.empty, None, Map.empty)
  }

  /** The value a variable of `dataType` starts with before its first assignment, as Snap starts every variable with
    * a value: `False` for `bool`, `""` for `str`, else `0`.
    */
  def defaultLiteral(dataType: BeDataType): String = dataType match {
    case BeDataType.Boolean => "False"
    case BeDataType.String => "\"\""
    case _ => "0"
  }

  /** `name: type` lines for the program's variables of a type Snap can keep, or "" when there are none. */
  def variablesHeader(program: BeExpression, globals: Set[String]): String =
    programVariables(program).flatMap { (name, dataType) =>
      val prefix = if globals(name) then GlobalPrefix else ""
      spelling(dataType).map(type_ => s"$prefix$name: $type_").orElse(Option.when(globals(name))(s"$prefix$name"))
    }.mkString("\n")

  /** The program's variables (those of startup and detached scripts), in order, with their types. */
  def programVariables(program: BeExpression): Seq[(String, BeDataType)] = variableTypes(program match {
    case BeStartProgram(Some(sequence)) => sequence.body
    case BeStartProgram(None) => Nil
    case sequence: BeSequence => sequence.body
    case other => Seq(other)
  })

  /** Snap saves line breaks as carriage returns (`&#xD;`), so every line-break convention separates entries. */
  def parseVariablesHeader(header: String): Map[String, BeDataType] = typed(header.split("[\r\n]+").toSeq.map(withoutGlobal))

  /** The program variables a scene's header names as the program's own (`global …`). */
  def parseGlobals(header: String): Set[String] = header.split("[\r\n]+").toSeq.map(_.trim).collect {
    case line if line.startsWith(GlobalPrefix) => withoutGlobal(line).split(":").head.trim
  }.filter(_.nonEmpty).toSet

  private val GlobalPrefix = "global "
  private def withoutGlobal(line: String): String = line.trim.stripPrefix(GlobalPrefix)

  private def typed(entries: Seq[String]): Map[String, BeDataType] =
    entries.collect { case Typed(name, type_) => dataType(type_).map(name -> _) }.flatten.toMap

  private def typedLines(variables: Seq[(String, BeDataType)], indent: String): Seq[String] =
    variables.flatMap((name, dataType) => spelling(dataType).map(type_ => s"$indent$name: $type_"))

  /** The variables `statements` declare, assign or count with, in order, with their type; nested function and class
    * definitions own theirs, but detached scripts (Snap's loose scripts) belong to the program, as in Snap. A name
    * whose variables have different types (`int step` in one branch, `double step` in another) has no single type.
    */
  private def variableTypes(statements: Seq[BeExpression]): Seq[(String, BeDataType)] = {
    def children(node: BeExpression): Seq[BeExpression] = node.structureInfo.getChildren(false, BeScope.GlobalScope())
      .collect { case BeExpressionReference(_, child) => child }
    def variables(node: BeExpression): Seq[BeDefineVariable] = node match {
      case definition: BeDefineFunction if BeProgram.isUnusedCode(definition) => definition.body.body.flatMap(variables)
      case _: BeDefineFunction | _: BeDefineClass => Nil
      case variable: BeDefineVariable => variable +: variable.initValue.toSeq.flatMap(variables)
      case BeAssignVariable(target, value) => target +: variables(value)
      case loop: BeFor => loop.variable +: children(loop).flatMap(variables)
      case other => children(other).flatMap(variables)
    }
    val typed = statements.flatMap(variables).map(variable => SnapControlFlow.variableName(variable) -> variable.variableType)
    val types = typed.groupMap(_._1)(_._2).view.mapValues(_.distinct).toMap
    typed.distinctBy(_._1).filter((name, _) => types(name).size == 1)
  }
}

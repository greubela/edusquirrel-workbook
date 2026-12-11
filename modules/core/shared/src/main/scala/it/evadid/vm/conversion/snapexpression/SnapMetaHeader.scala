package it.evadid.vm.conversion.snapexpression

import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeSequence}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.BeAssignVariable
import it.evadid.vm.conversion.snapxml.SnapXmlText
import it.evadid.vm.types.BeDataType
import it.evadid.vm.conversion.turtlestitchexpression.{TurtleStitchModelMapper, TurtleStitchProgramModel}
import it.evadid.workbook.interactions.programming.state.{SnapStateMetaInformation, VariablePosition}
import it.evadid.workbook.interactions.programming.state.snap.{SnapScalaModel, SnapTurtleCatalog}

/** Snap's meta information ([[SnapStateMetaInformation]]: the libraries, each variable's type and place, each custom block's types) in
  * a project: one JSON entry of the scene's code-mapping headers, which Snap loads and saves unchanged and shows only
  * with its hidden codification setting. The state keeps the meta information as its attribute; writing XML puts it
  * here ([[withMeta]]), and raw XML is read with what it holds ([[of]]), so a project downloaded, edited in Snap and
  * uploaded again keeps it.
  */
object SnapMetaHeader {
  /** The scene header key of the meta information. */
  val Key = "metaInformation"

  /** Types Snap's meta information keeps: Python's simple types and lists of them. */
  def keeps(dataType: BeDataType): Boolean = dataType match {
    case BeDataType.ListType(element) => keeps(element)
    case _ => Set[BeDataType](BeDataType.Int, BeDataType.Numeric, BeDataType.Boolean, BeDataType.String)(dataType)
  }

  /** The key of a block's types in the meta information: its name, or, for one of several blocks of that name
    * (overloads, which differ in their number of inputs), its name and number of inputs: `draw/1`.
    */
  def functionKey(name: String, arity: Int, overloaded: Boolean): String = if overloaded then s"$name/$arity" else name

  /** The types `meta` keeps for the block `name` of `arity` inputs ([[functionKey]]). */
  def functionTypes(meta: SnapStateMetaInformation, name: String, arity: Int): Option[it.evadid.workbook.interactions.programming.state.FunctionConfig] =
    meta.functions.get(functionKey(name, arity, overloaded = true)).orElse(meta.functions.get(name))

  /** The types `meta` keeps for the custom block `definition`; none where it keeps no entry. */
  private[vm] def blockTypes(meta: SnapStateMetaInformation,
      definition: TurtleStitchProgramModel.CustomBlockDefinition): it.evadid.workbook.interactions.programming.state.FunctionConfig =
    functionTypes(meta, SnapTurtleCatalog.pythonNameFromCustomSpec(definition.spec),
      math.max(definition.inputs.size, SnapTurtleCatalog.arityFromSpec(definition.spec)))
      .getOrElse(it.evadid.workbook.interactions.programming.state.FunctionConfig(Map.empty, None))

  /** The project variables' types `meta` keeps, by Snap name; untyped variables have none. */
  def typedVariables(meta: SnapStateMetaInformation): Map[String, BeDataType] = meta.variables.collect {
    case (name, config) if config.associatedType != BeDataType.AnyType => name -> config.associatedType
  }

  /** The project variables of `project` that are the program's own (or a class's static members) rather than locals of
    * `main`: all those `meta` does not place in a function.
    */
  private[vm] def globalVariables(project: TurtleStitchProgramModel.Project, meta: SnapStateMetaInformation): Set[String] =
    project.variables.map(_.name.trim).filter(_.nonEmpty).filterNot(name =>
      meta.variables.get(name).exists(_.position.isInstanceOf[VariablePosition.LocalOf])).toSet

  /** `meta` with the entries of the variables and blocks `document` (a project edited in Snap's editor) still has; a
    * block's entry is under its name, or its name and number of inputs for overloads.
    * @throws it.evadid.vm.code.errors.ProgrammingConversionException for a document that is no Snap project or fragment
    */
  def kept(document: SnapScalaModel.Document, meta: SnapStateMetaInformation): SnapStateMetaInformation = {
    val project = TurtleStitchModelMapper.toProject(document)
    // The entry function's locals declared without a value are script variables of the green flag script.
    val variables = (project.variables.map(_.name.trim) ++ project.scripts.flatMap(_.blocks).flatMap(_.withNested).flatMap {
      case it.evadid.vm.conversion.snapcode.SnapBlockSyntax.ScriptVariables(names) => names.map(_.trim)
      case _ => Nil
    }).toSet
    val blocks = project.customDefinitions.flatMap { definition =>
      val name = SnapTurtleCatalog.pythonNameFromCustomSpec(definition.spec)
      Seq(name, functionKey(name, math.max(definition.inputs.size, SnapTurtleCatalog.arityFromSpec(definition.spec)), overloaded = true))
    }.toSet
    meta.copy(variables = meta.variables.filter((name, _) => variables(name)), functions = meta.functions.filter((name, _) => blocks(name)))
  }

  /** The entry of `meta`: its libraries (by name), variables and blocks. */
  def write(meta: SnapStateMetaInformation): String = upickle.default.write(meta)

  /** The meta information of `json`; a missing, unknown or damaged entry is none, as in projects made in Snap. */
  def read(json: String): Option[SnapStateMetaInformation] =
    scala.util.Try(upickle.default.read[SnapStateMetaInformation](json)).toOption

  /** The meta information a project's scene header holds. */
  def of(document: SnapScalaModel.Document): Option[SnapStateMetaInformation] =
    document.root.descendants.collectFirst {
      case headers: SnapScalaModel.SnapElement if headers.element.tag == "headers" && headers.element.named(Key).nonEmpty =>
        headers.element.named(Key).head.element.text
    }.flatMap(read)

  /** `document` with `meta`'s libraries, variables and blocks as its scenes' header entry, replacing an earlier one. */
  def withMeta(document: SnapScalaModel.Document, meta: SnapStateMetaInformation): SnapScalaModel.Document = {
    val entry = SnapScalaModel.classify(SnapScalaModel.Element(Key, children = Vector(SnapScalaModel.Text(SnapXmlText.escape(write(meta))))))
    def headers(existing: Vector[SnapScalaModel.Node]) = SnapScalaModel.classify(SnapScalaModel.Element("headers",
      children = existing.filterNot {
        case child: SnapScalaModel.SnapElement => child.element.tag == Key
        case _ => false
      } :+ entry))
    document.transform { node =>
      if node.element.tag != "scene" then node
      else {
        val children = node.element.children
        val updated = if children.exists { case child: SnapScalaModel.SnapElement => child.element.tag == "headers"; case _ => false } then
          children.map {
            case child: SnapScalaModel.SnapElement if child.element.tag == "headers" => headers(child.element.children)
            case other => other
          }
        else headers(Vector.empty) +: children
        SnapScalaModel.classify(node.element.copy(children = updated))
      }
    }
  }

  /** The value a variable of `dataType` starts with before its first assignment, as Snap starts every variable with
    * a value: `False` for `bool`, `""` for `str`, else `0`.
    */
  def defaultLiteral(dataType: BeDataType): String = dataType match {
    case BeDataType.Boolean => "False"
    case BeDataType.String => "\"\""
    case _ => "0"
  }

  /** The program's variables (those of startup and detached scripts), in order, with their types. */
  def programVariables(program: BeExpression): Seq[(String, BeDataType)] = variableTypes(program match {
    case BeStartProgram(Some(sequence)) => sequence.body
    case BeStartProgram(None) => Nil
    case sequence: BeSequence => sequence.body
    case other => Seq(other)
  })

  /** The variables `statements` declare, assign or count with, in order, with their type; nested function and class
    * definitions own theirs, but detached scripts (Snap's loose scripts) belong to the program, as in Snap. A name
    * whose variables have different types (`int step` in one branch, `double step` in another) has no single type.
    */
  def variableTypes(statements: Seq[BeExpression]): Seq[(String, BeDataType)] = {
    def variables(node: BeExpression): Seq[BeDefineVariable] = node match {
      case definition: BeDefineFunction if BeProgram.isUnusedCode(definition) => definition.body.body.flatMap(variables)
      case _: BeDefineFunction | _: BeDefineClass => Nil
      case variable: BeDefineVariable => variable +: variable.initValue.toSeq.flatMap(variables)
      case BeAssignVariable(target, value) => target +: variables(value)
      case loop: BeFor => loop.variable +: loop.children.flatMap(variables)
      case loop: it.evadid.vm.code.controlStructures.BeForEach => loop.variable +: loop.children.flatMap(variables)
      case other => other.children.flatMap(variables)
    }
    val typed = statements.flatMap(variables).map(variable => SnapControlFlow.variableName(variable) -> variable.variableType)
    val types = typed.groupMap(_._1)(_._2).view.mapValues(_.distinct).toMap
    typed.distinctBy(_._1).filter((name, _) => types(name).size == 1)
  }
}

package it.evadid.vm.conversion.snapcode

import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.conversion.snapexpression.{SnapCustomBlockRules, SnapExpressionSupport}
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel.*
import it.evadid.vm.types.BeDataType
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel

/** Support decisions on native Snap nodes, before translation. No neutral program is built to validate syntax. */
private[vm] object SnapUnsupported {
  import SnapBlockSyntax.*

  def withoutIntrinsicHelpers(project: Project): Project = project.copy(scenes = project.scenes.map(scene => scene.copy(
    customBlocks = scene.customBlocks.filterNot(block => SnapIntrinsicBlocks.owns(block.spec)))))

  def selectors(project: Project, document: Option[SnapScalaModel.Document]): List[String] = {
    val semantic = withoutIntrinsicHelpers(project)
    val primitive = semantic.allBlocks.collect {
      case PrimitiveBlock(Some("doStopThis"), _, inputs, _) if inputs != Vector(Literal("this block")) =>
        "stop: only stop this block has a function-return representation"
      case PrimitiveBlock(Some(selector), _, _, _) if !SnapExpressionSupport.AllowedSnapSelectors(selector) => selector
    } ++ semantic.unreadBlocks.map(block => s"'$block' outside a script")
    val definitions = document.toList.flatMap(SnapCustomBlockRules.allDefinitions).flatMap(_.pythonIncompatibility)
    val calls = document.toList.flatMap(SnapCustomBlockRules.obsoleteCalls(_, Nil))
      .map(call => s"'${call.spec}' has no matching block definition")
    (primitive ++ definitions ++ calls).distinct.toList
  }

  private[snapcode] def scriptVariableNames(declarations: Seq[BlockLike]): Either[String, Vector[String]] = {
    val values = declarations.flatMap(_.inputs)
    if !values.forall { case ListLiteral(items) => items.forall { case Literal(name) => name.trim.nonEmpty; case _ => false }; case _ => false } then
      Left("A script variable needs a literal name.")
    else {
      val names = values.collect { case ListLiteral(items) => items.collect { case Literal(name) => name } }.flatten.toVector
      if names.distinct.size != names.size then Left("The same script variable is declared more than once.") else Right(names)
    }
  }

  def validate(project: Project, document: Option[SnapScalaModel.Document]): Unit = {
    def reject(reason: String): Nothing = throw ProgrammingConversionException.unsupported(reason)
    val unsupported = selectors(project, document)
    if unsupported.nonEmpty then reject(s"Unsupported Snap blocks: ${unsupported.mkString(", ")}")
    val semantic = withoutIntrinsicHelpers(project)
    val globalTexts = semantic.variableTypes.collect { case (name, BeDataType.String) => SnapValueTypes.key(name) }.toSet
    def expanded(inputs: Vector[InputValue]): Vector[InputValue] = inputs.flatMap {
      case ListLiteral(items) => expanded(items)
      case other => Vector(other)
    }
    val operators = Set("reportVariadicLessThan", "reportVariadicGreaterThan", "reportVariadicEquals", "reportVariadicLessThanOrEquals",
      "reportVariadicGreaterThanOrEquals", "reportVariadicNotEquals", "reportVariadicAnd", "reportVariadicOr", "reportNot",
      "reportVariadicSum", "reportDifference", "reportVariadicProduct", "reportQuotient", "reportModulus", "reportPower")
    def text(input: InputValue, texts: Set[String]): Boolean = input match {
      case Literal(value) => value.nonEmpty && value.trim.toDoubleOption.isEmpty
      case ColorLiteral(_) => true
      case NestedBlock(PrimitiveBlock(None, Some(name), _, _)) => texts(SnapValueTypes.key(name))
      case NestedBlock(PrimitiveBlock(Some("reportGetVar"), variable, inputs, _)) =>
        variable.orElse(inputs.collectFirst { case Literal(name) => name }).exists(name => texts(SnapValueTypes.key(name)))
      case NestedBlock(PrimitiveBlock(Some("reportJoinWords"), _, _, _)) => true
      case _ => false
    }
    def passive(input: InputValue, texts: Set[String]): Boolean = input match {
      case _: Literal | _: BoolLiteral | _: ColorLiteral | _: ListLiteral => true
      case NestedBlock(PrimitiveBlock(None, Some(_), _, _)) => true
      case NestedBlock(PrimitiveBlock(Some("reportGetVar" | "reportTrue" | "reportFalse" | "reportBoolean"), _, _, _)) => true
      case NestedBlock(block: PrimitiveBlock) if block.selector.contains("reportJoinWords") =>
        expanded(block.inputs).forall(value => text(value, texts) && passive(value, texts))
      case NestedBlock(block: PrimitiveBlock) if block.selector.exists(operators) => expanded(block.inputs).nonEmpty && expanded(block.inputs).forall(passive(_, texts))
      case _ => false
    }
    def script(value: Script, texts: Set[String]): Unit = value.blocks.foreach(block(_, texts))
    def block(value: BlockLike, texts: Set[String]): Unit = value match {
      case Truncation(operand) =>
        if !passive(operand, texts) then reject("A truncation needs a repeatable number.")
        input(operand, texts, false)
      case SignedRemainder(left, right) =>
        if !passive(left, texts) then reject("A signed remainder needs a repeatable dividend.")
        input(left, texts, false); input(right, texts, false)
      case primitive: PrimitiveBlock =>
        val arguments = expanded(primitive.inputs)
        def arity(count: Int): Unit = if arguments.size != count then reject(s"Snap's ${primitive.selector.getOrElse("block")} block needs $count inputs.")
        primitive.selector match {
          case Some("doDeclareVariables") => reject("Script variables can be converted at the start of a custom block.")
          case Some("doStopThis") if primitive.inputs != Vector(Literal("this block")) => reject("Only stop this block can be converted to a function return.")
          case Some("reportMonadic") => primitive.inputs match {
            case Vector(Literal(function), _) if function.trim == "sqrt" => ()
            case _ => reject("Snap's function reporter needs a chosen function; only 'sqrt of' has a translation.")
          }
          case Some("reportTextAttribute") => primitive.inputs match {
            case Vector(Literal(attribute), _) if Set("length", "upper case", "lower case")(attribute.trim) => ()
            case _ => reject("A text attribute needs a supported name and a text.")
          }
          case Some("reportListAttribute") => arguments match {
            case Vector(Literal(attribute), _) if attribute.trim == "length" => ()
            case _ => reject("Of Snap's list attributes only 'length' has a translation.")
          }
          case Some("reportListItem" | "doReplaceInList") =>
            arity(if primitive.selector.contains("doReplaceInList") then 3 else 2)
            arguments.head match {
              case Literal(value) if value.nonEmpty && value.trim.toIntOption.isEmpty => reject(s"Snap's list position '${value.trim}' has no translation; only numbers have.")
              case _ => ()
            }
          case Some("reportRandom") if primitive.inputs.size != 2 => reject("Snap random needs two bounds.")
          case Some("reportReshape" | "doAddToList" | "reportRandom" | "reportLetter" | "reportTextSplit" | "reportListContainsItem" | "reportListIndex" | "doDeleteFromList") => arity(2)
          case Some("doInsertInList") => arity(3)
          case Some("reportRound") => arity(1)
          case None if primitive.variable.isEmpty => reject("A block needs a selector.")
          case _ => ()
        }
        val bodies = primitive.selector.exists(Set("doRepeat", "doFor", "doForEach", "doIf", "doIfElse", "doUntil"))
        primitive.inputs.foreach(input(_, texts, bodies))
      case custom: CustomBlockCall => custom.inputs.foreach(input(_, texts, false))
    }
    def input(value: InputValue, texts: Set[String], body: Boolean): Unit = value match {
      case NestedBlock(PrimitiveBlock(Some(selector), _, _, _)) if Set("doRepeat", "doFor", "doForEach", "doIf", "doIfElse", "doUntil",
          "doSetVar", "doChangeVar", "doDeclareVariables", "doStopThis", "doReport", "doReplaceInList", "doAddToList", "doDeleteFromList", "doInsertInList")(selector) =>
        reject("A command has no value.")
      case NestedBlock(value) => block(value, texts)
      case NestedScript(value) => if body then script(value, texts) else reject("A script is no value.")
      case ListLiteral(values) => values.foreach(input(_, texts, body))
      case _ => ()
    }
    semantic.scripts.foreach(script(_, globalTexts))
    semantic.customDefinitions.foreach { definition =>
      definition.body.headOption.foreach { body =>
        val (declarations, commands) = body.blocks.span { case PrimitiveBlock(Some("doDeclareVariables"), _, _, _) => true; case _ => false }
        val names = scriptVariableNames(declarations).fold(reject, identity)
        val parameters = SnapDefinitionLowering.parameters(definition, semantic.functionTypes(definition))
        val occupied = parameters.map((name, _) => SnapValueTypes.key(name)).toSet
        names.foreach { name =>
          if occupied(SnapValueTypes.key(name)) || SnapValueTypes.key(name) != name then reject(s"The script variable '$name' cannot be represented unambiguously.")
        }
        val typed = parameters ++ semantic.functionTypes(definition).variables.toSeq
        val texts = globalTexts ++ typed.collect { case (name, BeDataType.String) => SnapValueTypes.key(name) }
        commands.foreach(block(_, texts))
      }
    }
  }
}

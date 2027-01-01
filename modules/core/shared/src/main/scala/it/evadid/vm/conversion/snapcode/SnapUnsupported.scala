package it.evadid.vm.conversion.snapcode

import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.state.SnapStateMetaInformation
import it.evadid.vm.conversion.snapcode.TurtleStitchProgramModel.*
import it.evadid.vm.types.BeDataType
import it.evadid.vm.state.snap.SnapScalaModel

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

  private[snapcode] def scriptVariableNames(declarations: Seq[BlockLike]): Either[UnsupportedReason, Vector[String]] = {
    val values = declarations.flatMap(_.inputs)
    if !values.forall { case ListLiteral(items) => items.forall { case Literal(name) => name.trim.nonEmpty; case _ => false }; case _ => false } then
      Left(UnsupportedReason.ScriptVariableName)
    else {
      val names = declarations.toVector.flatMap { case ScriptVariables(names) => names; case _ => Vector.empty }
      if names.distinct.size != names.size then Left(UnsupportedReason.ScriptVariableTwice) else Right(names)
    }
  }

  private val operators = Set("reportVariadicLessThan", "reportVariadicGreaterThan", "reportVariadicEquals", "reportVariadicLessThanOrEquals",
    "reportVariadicGreaterThanOrEquals", "reportVariadicNotEquals", "reportVariadicAnd", "reportVariadicOr", "reportNot",
    "reportVariadicSum", "reportDifference", "reportVariadicProduct", "reportQuotient", "reportModulus", "reportPower")

  /** Commands, which have no value in a slot. */
  private val commands = Set("doRepeat", "doFor", "doForEach", "doIf", "doIfElse", "doUntil", "doSetVar", "doChangeVar", "doDeclareVariables",
    "doStopThis", "doReport", "doReplaceInList", "doAddToList", "doDeleteFromList", "doInsertInList")

  /** The blocks whose scripts are their bodies. */
  private val withBodies = Set("doRepeat", "doFor", "doForEach", "doIf", "doIfElse", "doUntil")

  private def expanded(inputs: Vector[InputValue]): Vector[InputValue] = inputs.flatMap {
    case ListLiteral(items) => expanded(items)
    case other => Vector(other)
  }

  /** Why a project of known blocks ([[selectors]] finds none without a shared form) has no shared form: how it uses
    * them, every reason once, in the order of its blocks (scripts, then block definitions); none when it has one.
    */
  def reasons(project: Project, meta: SnapStateMetaInformation): Vector[UnsupportedReason] = usage(withoutIntrinsicHelpers(project), meta).distinct

  private def usage(semantic: Project, meta: SnapStateMetaInformation): Vector[UnsupportedReason] = {
    val globalTexts = SnapMetaHeader.typedVariables(meta).collect { case (name, BeDataType.String) => SnapValueTypes.key(name) }.toSet

    def text(input: InputValue, texts: Set[String]): Boolean = input match {
      case Literal(value) => value.nonEmpty && value.trim.toDoubleOption.isEmpty
      case ColorLiteral(_) => true
      case NestedBlock(PrimitiveBlock(None, Some(name), _, _)) => texts(SnapValueTypes.key(name))
      case NestedBlock(PrimitiveBlock(Some("reportJoinWords"), _, _, _)) => true
      case _ => false
    }

    def passive(input: InputValue, texts: Set[String]): Boolean = input match {
      case _: Literal | _: BoolLiteral | _: ColorLiteral | _: ListLiteral => true
      case NestedBlock(PrimitiveBlock(None, Some(_), _, _)) => true
      case NestedBlock(PrimitiveBlock(Some("reportTrue" | "reportFalse" | "reportBoolean"), _, _, _)) => true
      case NestedBlock(PrimitiveBlock(Some("reportMonadic"), _, Vector(Literal(function), operand), _)) if function.trim == "neg" =>
        passive(operand, texts)
      case NestedBlock(block: PrimitiveBlock) if block.selector.contains("reportJoinWords") =>
        expanded(block.inputs).forall(value => text(value, texts) && passive(value, texts))
      case NestedBlock(block: PrimitiveBlock) if block.selector.exists(operators) => expanded(block.inputs).nonEmpty && expanded(block.inputs).forall(passive(_, texts))
      case _ => false
    }

    def script(value: Script, texts: Set[String]): Vector[UnsupportedReason] = value.blocks.flatMap(block(_, texts))

    def block(value: BlockLike, texts: Set[String]): Vector[UnsupportedReason] = value match {
      case Truncation(operand) =>
        Option.unless(passive(operand, texts))(UnsupportedReason.TruncationNumber).toVector ++ input(operand, texts, false)
      case FloorDivision(left, right) => input(left, texts, false) ++ input(right, texts, false)
      case SignedRemainder(left, right) =>
        Option.unless(passive(left, texts))(UnsupportedReason.SignedRemainderDividend).toVector ++ input(left, texts, false) ++
          input(right, texts, false)
      case primitive: PrimitiveBlock => own(primitive).toVector ++
        primitive.inputs.flatMap(input(_, texts, primitive.selector.exists(withBodies)))
      case custom: CustomBlockCall => custom.inputs.flatMap(input(_, texts, false))
    }

    def input(value: InputValue, texts: Set[String], body: Boolean): Vector[UnsupportedReason] = value match {
      case NestedBlock(PrimitiveBlock(Some(selector), _, _, _)) if commands(selector) => Vector(UnsupportedReason.CommandValue)
      case NestedBlock(value) => block(value, texts)
      case NestedScript(value) => if body then script(value, texts) else Vector(UnsupportedReason.ScriptValue)
      case ListLiteral(values) => values.flatMap(input(_, texts, body))
      case _ => Vector.empty
    }

    def definition(definition: CustomBlockDefinition): Vector[UnsupportedReason] = definition.body.headOption.toVector.flatMap { body =>
      val (declarations, statements) = SnapDefinitionLowering.leading(body)
      scriptVariableNames(declarations.toSeq).fold(reason => Vector(reason), leading => {
        val names = (leading ++ SnapDefinitionLowering.declaredInPlace(statements)).distinct
        val parameters = SnapDefinitionLowering.parameters(definition, SnapMetaHeader.blockTypes(meta, definition))
        val occupied = parameters.map((name, _) => SnapValueTypes.key(name)).toSet
        val ambiguous = names.filter(name => occupied(SnapValueTypes.key(name)) || SnapValueTypes.key(name) != name)
          .map(name => UnsupportedReason.AmbiguousScriptVariable(name))
        val typed = parameters ++ SnapMetaHeader.blockTypes(meta, definition).variables.toSeq
        val texts = globalTexts ++ typed.collect { case (name, BeDataType.String) => SnapValueTypes.key(name) }
        ambiguous ++ statements.flatMap(block(_, texts))
      })
    }

    semantic.scripts.flatMap(script(_, globalTexts)) ++ semantic.customDefinitions.flatMap(definition)
  }

  /** Why a known block has no shared form by itself: its inputs or its menu choice. */
  private def own(primitive: PrimitiveBlock): Option[UnsupportedReason] = {
    val arguments = expanded(primitive.inputs)

    def arity(count: Int): Option[UnsupportedReason] =
      Option.when(arguments.size != count)(UnsupportedReason.SnapBlockInputs(primitive.selector.getOrElse("block"), count))

    /** A list position, which only a number translates (not `last` or `random`). */
    def position(at: Int): Option[UnsupportedReason] = arguments.lift(at).collect {
      case Literal(value) if value.nonEmpty && value.trim.toIntOption.isEmpty => UnsupportedReason.SnapListPosition(value.trim)
    }

    primitive.selector match {
      case Some("doDeclareVariables") => scriptVariableNames(Seq(primitive)).left.toOption
      case Some("doStopThis") if primitive.inputs != Vector(Literal("this block")) => Some(UnsupportedReason.StopThisBlockOnly)
      case Some("reportMonadic") => primitive.inputs match {
        case Vector(Literal(function), _) if MonadicFunctions(function.trim) => None
        case _ => Some(UnsupportedReason.SnapFunctionReporter(MonadicFunctions.toSeq.sorted.mkString("'", " of', '", " of'")))
      }
      case Some("reportTextAttribute") => primitive.inputs match {
        case Vector(Literal(attribute), _) if Set("length", "upper case", "lower case")(attribute.trim) => None
        case _ => Some(UnsupportedReason.TextAttribute)
      }
      case Some("reportListAttribute") => arguments match {
        case Vector(Literal(attribute), _) if attribute.trim == "length" => None
        case _ => Some(UnsupportedReason.ListAttributeLength)
      }
      case Some("reportListItem" | "doReplaceInList") =>
        arity(if primitive.selector.contains("doReplaceInList") then 3 else 2).orElse(position(0))
      case Some("reportRandom") if primitive.inputs.size != 2 => Some(UnsupportedReason.SnapRandomBounds)
      // The value and one or two sizes: a list of copies or a table.
      case Some("reportReshape") if arguments.size == 3 => None
      case Some("reportReshape" | "doAddToList" | "reportRandom" | "reportLetter" | "reportTextSplit" | "reportListContainsItem" | "reportListIndex") => arity(2)
      case Some("doDeleteFromList") => arity(2).orElse(position(0))
      case Some("doInsertInList") => arity(3).orElse(position(1))
      case Some("reportRound" | "reportUnicode" | "reportUnicodeAsLetter") => arity(1)
      case None if primitive.variable.isEmpty => Some(UnsupportedReason.BlockSelector)
      case _ => None
    }
  }
}

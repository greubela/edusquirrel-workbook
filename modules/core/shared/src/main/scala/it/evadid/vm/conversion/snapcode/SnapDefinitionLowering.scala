package it.evadid.vm.conversion.snapcode

import it.evadid.vm.conversion.snapexpression.SnapMetaHeader
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel.{BlockLike, CustomBlockDefinition, Script}
import it.evadid.vm.conversion.neutral.{NeutralFunctionKind, NeutralParameter, NeutralStatement}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.types.BeDataType
import it.evadid.workbook.interactions.programming.state.FunctionConfig
import it.evadid.workbook.interactions.programming.state.snap.{SnapTurtleCatalog, SnapVocabulary}

/** A custom block definition as a function: its inputs are parameters (typed by their slots or the meta information),
  * a reporter or predicate returns its result, and the script variables it declares first are its locals, which hide
  * project variables of their names. A local takes the type its header names, else the type of its first assignment;
  * a local declared `int` takes only whole numbers.
  */
private[vm] object SnapDefinitionLowering {
  import SnapValueTypes.key

  /** The function name of a block's spec (all its label words). */
  def name(definition: CustomBlockDefinition): String = SnapTurtleCatalog.pythonNameFromCustomSpec(definition.spec)

  /** The number of inputs a block's calls pass. */
  def arity(definition: CustomBlockDefinition): Int = math.max(definition.inputs.size, SnapTurtleCatalog.arityFromSpec(definition.spec))

  /** The names a custom block owns: its inputs and its script variables, which hide project variables of that name. */
  def ownNames(definition: CustomBlockDefinition): Set[String] = {
    val declared = definition.body.headOption.toSeq.flatMap(script => script.blocks.flatMap(_.withNested))
      .flatMap { case SnapBlockSyntax.ScriptVariables(names) => names.map(_.trim); case _ => Nil }
    (declared ++ SnapTurtleCatalog.inputNamesFromSpec(definition.spec)).toSet
  }

  /** A block's leading `script variables` block, which declares its locals, and its commands. */
  def leading(script: Script): (Option[BlockLike], Vector[BlockLike]) = script.blocks match {
    case (first @ SnapBlockSyntax.ScriptVariables(_)) +: commands => (Some(first), commands)
    case commands => (None, commands)
  }

  /** The script variables `blocks` declare where they stand (after the leading block), nested blocks included. */
  def declaredInPlace(blocks: Seq[BlockLike]): Vector[String] =
    blocks.toVector.flatMap(_.withNested).flatMap { case SnapBlockSyntax.ScriptVariables(names) => names; case _ => Vector.empty }.distinct

  /** Parameters named by the spec (typed by their slots), else by the declared inputs (`argN` when unnamed); the meta
    * information's types win.
    */
  def parameters(definition: CustomBlockDefinition, types: FunctionConfig): Seq[(String, BeDataType)] = {
    val specNames = SnapTurtleCatalog.inputNamesFromSpec(definition.spec)
    val declared =
      if specNames.nonEmpty then specNames.zipWithIndex.map((name, index) => name -> slotType(definition.inputs.lift(index).map(_.inputType).getOrElse("%s")))
      else definition.inputs.zipWithIndex.map((input, index) => (if input.name.trim.nonEmpty then input.name.trim else s"arg${index + 1}") -> BeDataType.AnyType)
    declared.map((name, dataType) => name -> types.parameters.getOrElse(key(name), dataType))
  }

  /** What calls of the block need: its name and which of its slots take numbers. */
  def signature(definition: CustomBlockDefinition, types: FunctionConfig): ((String, Int), SnapBlockSignature) =
    (name(definition), arity(definition)) -> SnapBlockSignature(Seq(name(definition)),
      parameters(definition, types).map(_._2 == BeDataType.Numeric))

  /** The type a call of the block reports: a predicate's truth value, a reporter's declared result (else any value). */
  def callResult(definition: CustomBlockDefinition, types: FunctionConfig): Option[BeDataType] = definition.blockType match {
    case SnapVocabulary.BlockType.Reporter => Some(types.result.getOrElse(BeDataType.AnyType))
    case SnapVocabulary.BlockType.Predicate => Some(BeDataType.Boolean)
    case _ => None
  }

  def lowered(definition: CustomBlockDefinition, types: FunctionConfig, blocks: SnapBlockLowering, valueTypes: SnapValueTypes): SnapTypeConstraints.Definition = {
    val parameters = this.parameters(definition, types)
    val scope = valueTypes.withVariables(parameters)
    val (body, locals) = definition.body.headOption.fold((Seq.empty[NeutralStatement], Seq.empty[(String, BeDataType)]))(
      this.body(_, parameters, types.variables, blocks, scope))
    val returnType = definition.blockType match {
      case SnapVocabulary.BlockType.Reporter =>
        // The header keeps the declared result type; without it, the type all reports share.
        types.result.getOrElse(reports(body).map(scope.withVariables(locals).reported).distinct match {
          case Seq(single) => single
          case _ => BeDataType.AnyType
        })
      case SnapVocabulary.BlockType.Predicate => BeDataType.Boolean
      case _ => BeDataType.Unit
    }
    val function = S.FunctionDef(name(definition), parameters.map((name, dataType) => NeutralParameter(name, Some(SnapValueTypes.neutral(dataType)))),
      Some(SnapValueTypes.neutral(returnType)), body, NeutralFunctionKind.Function)
    SnapTypeConstraints.Definition(function, locals, types.variables, scope.withVariables(locals))
  }

  private def slotType(slot: String): BeDataType = slot match {
    case "%n" => BeDataType.Numeric
    case "%b" => BeDataType.Boolean
    case _ => BeDataType.AnyType
  }

  /** The block's body, its script variables declared where they are first bound, and their types. */
  private def body(script: Script, parameters: Seq[(String, BeDataType)], headerTypes: Map[String, BeDataType],
      blocks: SnapBlockLowering, scope: SnapValueTypes): (Seq[NeutralStatement], Seq[(String, BeDataType)]) = {
    val (declarations, commands) = leading(script)
    val leadingNames = SnapUnsupported.scriptVariableNames(declarations.toSeq).fold(
      reason => throw IllegalStateException(s"Unadjusted Snap declaration reached lowering: $reason"), identity)
    // A local declared where it stands is declared there ([[SnapBlockLowering.statements]]), also when the leading block names it.
    val inPlaceNames = declaredInPlace(commands)
    val inPlace = inPlaceNames.toSet
    val names = (leadingNames ++ inPlaceNames).distinct
    val declaredTypes = names.map(name => name -> headerTypes.getOrElse(name, BeDataType.Numeric))
    def read(locals: Seq[(String, BeDataType)]) = blocks.withTypes(scope.withVariables(locals)).statements(commands)
    val first = read(declaredTypes)
    // Each local's first use: a loop that sets it, an assignment that does not read it, or else a use that needs a value.
    val bindings = declaredTypes.map { (name, dataType) =>
      first.find(SnapScopes.mentions(_, key(name))) match {
        case _ if inPlace(name) => (name, dataType, false)
        case Some(loop: S.For) if key(loop.variable) == key(name) && !SnapScopes.reads(loop.start, key(name)) && !SnapScopes.reads(loop.endInclusive, key(name)) =>
          (name, dataType, false)
        case Some(loop: S.ForEach) if key(loop.variable) == key(name) && !SnapScopes.reads(loop.collection, key(name)) => (name, dataType, false)
        case Some(S.Assign(target, _, value, _)) if key(target) == key(name) && !SnapScopes.reads(value, key(name)) =>
          val localScope = scope.withVariables(declaredTypes)
          val assignedTypes = first.flatMap(_.subtree.collect {
            case S.Assign(target, _, assigned, _) if key(target) == key(name) => localScope.reported(assigned)
          }).distinct
          val inferred = if assignedTypes.nonEmpty && assignedTypes.forall(Set(BeDataType.Int, BeDataType.Numeric)) then
            (if assignedTypes.contains(BeDataType.Numeric) then BeDataType.Numeric else BeDataType.Int)
          else localScope.reported(value)
          (name, if headerTypes.contains(name) then dataType else inferred, false)
        case _ => (name, dataType, true)
      }
    }
    val locals = bindings.map((name, dataType, _) => name -> dataType)
    val typedBody = if locals == declaredTypes then first else read(locals)
    val initialized = bindings.collect { case (name, dataType, true) =>
      S.Declare(name, SnapValueTypes.neutral(dataType), Some(E.Literal(SnapMetaHeader.defaultLiteral(dataType)))) }
    // A local without a starting value is declared by its first binding; loops over other names count with project
    // variables or with counters of their own.
    val boundFirst = bindings.collect { case (name, _, false) if !inPlace(name) => key(name) }.toSet
    (initialized ++ SnapScopes.typed(typedBody, boundFirst, scope.withVariables(locals).variable), locals)
  }

  /** The values this body reports, also from nested branches and loops. */
  private def reports(body: Seq[NeutralStatement]): Seq[it.evadid.vm.conversion.neutral.NeutralExpression] = body.flatMap(_.subtree).collect {
    case S.Return(Some(value), _) => value
  }
}

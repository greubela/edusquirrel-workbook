package it.evadid.vm.conversion.snapcode

import it.evadid.vm.conversion.binding.TypeEvidence
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel.{BlockLike, CustomBlockDefinition, Script}
import it.evadid.vm.conversion.neutral.{NeutralFunctionKind, NeutralParameter, NeutralStatement, NeutralType}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.types.BeDataType
import it.evadid.vm.state.FunctionConfig
import it.evadid.vm.state.snap.{SnapBlockCatalog, SnapVocabulary}

/** A custom block definition as a function: its inputs are parameters (typed by their slots or the meta information),
  * a reporter or predicate returns its result, and the script variables it declares first are its locals, which hide
  * project variables of their names. A local takes the type its header names, else the inference types it; a local
  * declared `int` takes only whole numbers.
  */
private[vm] object SnapDefinitionLowering {

  import SnapValueTypes.key

  /** The function name of a block's spec (all its label words). */
  def name(definition: CustomBlockDefinition): String = SnapBlockCatalog.pythonNameFromCustomSpec(definition.spec)

  /** The number of inputs a block's calls pass. */
  def arity(definition: CustomBlockDefinition): Int = math.max(definition.inputs.size, SnapBlockCatalog.arityFromSpec(definition.spec))

  /** The names a custom block owns: its inputs and its script variables, which hide project variables of that name. */
  def ownNames(definition: CustomBlockDefinition): Set[String] = {
    val declared = definition.body.headOption.toSeq.flatMap(script => SnapBlockSyntax.ScriptVariables.in(script.blocks)).map(_.trim)
    (declared ++ SnapBlockCatalog.inputNamesFromSpec(definition.spec)).toSet
  }

  /** A block's leading `script variables` block, which declares its locals, and its commands. */
  def leading(script: Script): (Option[BlockLike], Vector[BlockLike]) = script.blocks match {
    case (first@SnapBlockSyntax.ScriptVariables(_)) +: commands => (Some(first), commands)
    case commands => (None, commands)
  }

  /** The script variables `blocks` declare where they stand (after the leading block), nested blocks included. */
  def declaredInPlace(blocks: Seq[BlockLike]): Vector[String] =
    SnapBlockSyntax.ScriptVariables.in(blocks).distinct

  /** Parameters named by the spec (typed by their slots), else by the declared inputs (`argN` when unnamed); the meta
    * information's types win.
    */
  def parameters(definition: CustomBlockDefinition, types: FunctionConfig): Seq[(String, BeDataType)] = {
    val specNames = SnapBlockCatalog.inputNamesFromSpec(definition.spec)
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

  /** The custom block `definition` as a function, its assignments that break a type constraint unsupported
    * ([[SnapTypeConstraints]]). What the source does not type (inputs of any type, a reporter's result) is left to the
    * inference.
    */
  def lowered(definition: CustomBlockDefinition, types: FunctionConfig, blocks: SnapBlockLowering, valueTypes: SnapValueTypes): S.FunctionDef = {
    val parameters = this.parameters(definition, types)
    val (declarations, commands) = definition.body.headOption.fold((None, Vector.empty[BlockLike]))(leading)
    val names = (SnapUnsupported.scriptVariableNames(declarations.toSeq).fold(
      reason => throw IllegalStateException(s"Unadjusted Snap declaration reached lowering: $reason"), identity) ++ declaredInPlace(commands)).distinct
    // Locals hide project variables of their names: those the header does not type are untyped.
    val locals = names.map(name => name -> types.variables.getOrElse(name, BeDataType.AnyType))
    val scope = valueTypes.withVariables(parameters).withVariables(locals)
    val returnType = definition.blockType match {
      case SnapVocabulary.BlockType.Reporter => types.result.map(TypeEvidence.neutral)
      case SnapVocabulary.BlockType.Predicate => Some(NeutralType.Boolean)
      case _ => Some(NeutralType.Unit)
    }
    val function = S.FunctionDef(name(definition), parameters.map((name, dataType) =>
      NeutralParameter(name, Option.when(dataType != BeDataType.AnyType)(TypeEvidence.neutral(dataType)))),
      returnType, body(commands, declaredInPlace(commands).toSet, locals, blocks, scope), NeutralFunctionKind.Function)
    SnapTypeConstraints.checked(function, locals.collect { case (name, BeDataType.Int) => key(name) }.toSet, scope)
  }

  private def slotType(slot: String): BeDataType = slot match {
    case "%n" => BeDataType.Numeric
    case "%b" => BeDataType.Boolean
    case _ => BeDataType.AnyType
  }

  /** The block's `commands` (read with the types `scope` declares), its script variables (`locals`) declared where they
    * are first bound: those declared `inPlace` where they stand ([[SnapBlockLowering.statements]]), also when the
    * leading block names them; each other one by its first use ([[SnapScopes.setFirst]]), or else at the top, starting
    * with its type's default value.
    */
  private def body(commands: Seq[BlockLike], inPlace: Set[String], locals: Seq[(String, BeDataType)], blocks: SnapBlockLowering,
      scope: SnapValueTypes): Seq[NeutralStatement] = {
    val read = blocks.withTypes(scope).statements(commands)
    val (boundFirst, started) = locals.map(_._1).filterNot(inPlace).partition(name => SnapScopes.setFirst(read, key(name)))
    val initialized = started.map(name => S.Declare(name, scope.declared(name).map(TypeEvidence.neutral), Some(E.TypeDefault)))
    // Loops over other names count with project variables or with counters of their own.
    initialized ++ SnapScopes.typed(read, boundFirst.map(key).toSet, scope.declared)
  }
}

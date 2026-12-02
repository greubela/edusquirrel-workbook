package it.evadid.vm.pipeline.snapcode

import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.conversion.snapexpression.SnapMetaHeader
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel.{CustomBlockDefinition, ListLiteral, Literal, PrimitiveBlock, Script}
import it.evadid.vm.pipeline.neutral.{NeutralFunctionKind, NeutralParameter, NeutralStatement}
import it.evadid.vm.pipeline.neutral.NeutralExpression as E
import it.evadid.vm.pipeline.neutral.NeutralStatement as S
import it.evadid.vm.types.BeDataType
import it.evadid.workbook.interactions.programming.state.FunctionConfig
import it.evadid.workbook.interactions.programming.state.snap.{SnapTurtleCatalog, SnapVocabulary}

/** A custom block definition as a function: its inputs are parameters (typed by their slots or the meta information),
  * a reporter or predicate returns its result, and the script variables it declares first are its locals, which hide
  * project variables of their names. A local takes the type its header names, else the type of its first assignment;
  * a local declared `int` takes only whole numbers.
  */
object SnapDefinitionLowering {
  import SnapValueTypes.key

  /** The function name of a block's spec (all its label words). */
  def name(definition: CustomBlockDefinition): String = SnapTurtleCatalog.pythonNameFromCustomSpec(definition.spec)

  /** The number of inputs a block's calls pass. */
  def arity(definition: CustomBlockDefinition): Int = math.max(definition.inputs.size, SnapTurtleCatalog.arityFromSpec(definition.spec))

  /** The names a custom block owns: its inputs and its script variables, which hide project variables of that name. */
  def ownNames(definition: CustomBlockDefinition): Set[String] = {
    val declared = definition.body.headOption.toSeq.flatMap(_.blocks.takeWhile {
      case PrimitiveBlock(selector, _, _, _) => selector.contains("doDeclareVariables")
      case _ => false
    }).flatMap(_.inputs.collect { case ListLiteral(items) => items.collect { case Literal(name) => name.trim } }.flatten)
    (declared ++ SnapTurtleCatalog.inputNamesFromSpec(definition.spec)).toSet
  }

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

  def lowered(definition: CustomBlockDefinition, types: FunctionConfig, blocks: SnapBlockLowering, valueTypes: SnapValueTypes): S.FunctionDef = {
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
    S.FunctionDef(name(definition), parameters.map((name, dataType) => NeutralParameter(name, Some(SnapValueTypes.neutral(dataType)))),
      Some(SnapValueTypes.neutral(returnType)), body, NeutralFunctionKind.Function)
  }

  private def slotType(slot: String): BeDataType = slot match {
    case "%n" => BeDataType.Numeric
    case "%b" => BeDataType.Boolean
    case _ => BeDataType.AnyType
  }

  /** The block's body, its script variables declared where they are first bound, and their types. */
  private def body(script: Script, parameters: Seq[(String, BeDataType)], headerTypes: Map[String, BeDataType],
      blocks: SnapBlockLowering, scope: SnapValueTypes): (Seq[NeutralStatement], Seq[(String, BeDataType)]) = {
    val (declarations, commands) = script.blocks.span {
      case PrimitiveBlock(selector, _, _, _) => selector.contains("doDeclareVariables")
      case _ => false
    }
    val names = declarations.flatMap(_.inputs match {
      case Vector(ListLiteral(items)) => items.map {
        case Literal(name) if name.trim.nonEmpty => name
        case _ => throw ProgrammingConversionException.unsupported("A script variable needs a literal name.")
      }
      case _ => throw ProgrammingConversionException.unsupported("A script variable needs a literal name.")
    })
    if names.distinct.size != names.size then throw ProgrammingConversionException.unsupported("The same script variable is declared more than once.")
    val occupied = parameters.map((name, _) => key(name)).toSet
    names.foreach { name =>
      if occupied(key(name)) || key(name) != name then
        throw ProgrammingConversionException.unsupported(s"The script variable '$name' cannot be represented unambiguously.")
    }
    val declaredTypes = names.map(name => name -> headerTypes.getOrElse(name, BeDataType.Numeric))
    def read(locals: Seq[(String, BeDataType)]) = blocks.withTypes(scope.withVariables(locals)).statements(commands)
    val first = read(declaredTypes)
    // Each local's first use: a loop that sets it, an assignment that does not read it, or else a use that needs a value.
    val bindings = declaredTypes.map { (name, dataType) =>
      first.find(SnapScopes.mentions(_, key(name))) match {
        case Some(loop: S.For) if key(loop.variable) == key(name) && !SnapScopes.reads(loop.start, key(name)) && !SnapScopes.reads(loop.endInclusive, key(name)) =>
          (name, dataType, false)
        case Some(loop: S.ForEach) if key(loop.variable) == key(name) && !SnapScopes.reads(loop.collection, key(name)) => (name, dataType, false)
        case Some(S.Assign(target, _, value)) if key(target) == key(name) && !SnapScopes.reads(value, key(name)) =>
          val localScope = scope.withVariables(declaredTypes)
          val assignedTypes = first.flatMap(_.subtree.collect {
            case S.Assign(target, _, assigned) if key(target) == key(name) => localScope.reported(assigned)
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
    check(typedBody, locals, headerTypes, scope.withVariables(locals))
    val initialized = bindings.collect { case (name, dataType, true) =>
      S.Declare(name, SnapValueTypes.neutral(dataType), Some(E.Literal(SnapMetaHeader.defaultLiteral(dataType)))) }
    // A local without a starting value is declared by its first binding; loops over other names count with project
    // variables or with counters of their own.
    val boundFirst = bindings.collect { case (name, _, false) => key(name) }.toSet
    (initialized ++ SnapScopes.typed(typedBody, boundFirst, scope.withVariables(locals).variable), locals)
  }

  /** A declared `int` takes only whole numbers: values Snap computes as whole, or loop counters with whole bounds; an
    * inferred type must fit every assignment.
    */
  private def check(body: Seq[NeutralStatement], locals: Seq[(String, BeDataType)], headerTypes: Map[String, BeDataType], scope: SnapValueTypes): Unit = {
    val localKeys = locals.map((name, _) => key(name)).toSet
    val declaredIntegers = locals.collect { case (name, _) if headerTypes.get(name).contains(BeDataType.Int) => key(name) }.toSet
    val nodes = body.flatMap(_.subtree)
    val counters = if declaredIntegers.isEmpty then Set.empty[String] else {
      val assigned = nodes.collect { case S.Assign(target, _, _) => key(target) }.toSet
      nodes.foldLeft(Set.empty[String]) {
        case (known, loop: S.For) if !assigned(key(loop.variable)) && scope.isWholeNumber(loop.start, known) && scope.isWholeNumber(loop.endInclusive, known) =>
          known + key(loop.variable)
        case (known, _) => known
      }
    }
    nodes.foreach {
      case S.Assign(target, _, value) if declaredIntegers(key(target)) && !scope.isWholeNumber(value, counters) =>
        throw ProgrammingConversionException.unsupported(s"The script variable '${key(target)}' needs a whole-number value.")
      case S.Assign(target, _, value) if localKeys(key(target)) && !headerTypes.contains(target) &&
          (scope.variable(target) == BeDataType.AnyType || !scope.variable(target).canTakeValuesFrom(scope.reported(value)).possibleWithoutSyntaxErrors) =>
        throw ProgrammingConversionException.unsupported(s"The script variable '${key(target)}' has no single supported type.")
      case _ => ()
    }
  }

  /** The values this body reports, also from nested branches and loops. */
  private def reports(body: Seq[NeutralStatement]): Seq[it.evadid.vm.pipeline.neutral.NeutralExpression] = body.flatMap(_.subtree).collect {
    case S.Return(Some(value)) => value
  }
}

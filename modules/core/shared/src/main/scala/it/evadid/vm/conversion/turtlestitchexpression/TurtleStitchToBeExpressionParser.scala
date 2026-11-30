package it.evadid.vm.conversion.turtlestitchexpression

import it.evadid.vm.conversion.snapexpression.SnapMetaHeader
import it.evadid.vm.conversion.snapexpression.SnapControlFlow
import it.evadid.vm.conversion.snapexpression.SnapExpressionSupport
import it.evadid.vm.conversion.snapexpression.SnapInputCodec
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel.{BlockLike, BoolLiteral, ColorLiteral, CustomBlockCall, CustomBlockDefinition, InputValue, ListLiteral, Literal, NestedBlock, NestedScript, PrimitiveBlock, Project, Script}
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.vm.code.abstractions.{BeControlStructure, BeExpression}
import it.evadid.vm.code.controlStructures.*
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.vm.modules.{ListFunctionality, TextFunctionality}
import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.{BeAssignVariable, BeFunctionCall, BeUseValue}
import it.evadid.vm.conversion.parsed.DefaultDefinitions
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeUseValueReference, StringLiteral}
import it.evadid.workbook.interactions.programming.state.snap.*

object TurtleStitchToBeExpressionParser {
  final case class ParseWithLayout(expression: BeExpression, canvasLayout: SnapCanvasLayout)

  /** A stage of the one Snap → BeExpression converter ([[it.evadid.vm.conversion.snapexpression.SnapToExpression]]), not
    * a converter of its own.
    */
  private[conversion] def parseProjectWithLayout(project: Project): ParseWithLayout = Reader().parseProjectWithLayout(project)

  /**
   * The project without predefined module blocks' definitions and data variables: their calls bind to the
   * module functions instead (see [[SnapModuleBlocks]]).
   */
  def withoutModuleLibraries(project: Project): Project = {
    def definitions(blocks: Vector[CustomBlockDefinition]) =
      blocks.filter(block => SnapModuleBlocks.bySpec(block.spec).isEmpty && SnapLibraryBlocks.bySpec(block.spec).isEmpty)
    def variables(values: Vector[TurtleStitchProgramModel.Variable]) = values.filterNot(variable => SnapModuleBlocks.isDataVariable(variable.name))
    project.copy(scenes = project.scenes.map(scene => scene.copy(customBlocks = definitions(scene.customBlocks),
      variables = variables(scene.variables), stage = scene.stage.copy(variables = variables(scene.stage.variables)))))
  }


  /** The names a custom block owns: its inputs and its script variables, which hide project variables of that name. */
  def ownNames(defn: CustomBlockDefinition): Set[String] = {
    val declared = defn.body.headOption.toSeq.flatMap(_.blocks.takeWhile {
      case PrimitiveBlock(selector, _, _, _) => selector.contains("doDeclareVariables")
      case _ => false
    }).flatMap(_.inputs.collect { case ListLiteral(items) => items.collect { case Literal(name) => name.trim } }.flatten)
    (declared ++ SnapTurtleCatalog.inputNamesFromSpec(defn.spec)).toSet
  }

  private final class Reader {
  private val OperatorSymbols = Set(
    "+", "-", "*", "/", "//", "%", "fmod", "quotient", "**",
    "==", "!=", "<", "<=", ">", ">=",
    "and", "or", "not", "is", "is not", "&", "|", "^", "<<", ">>", "~"
  )

  private case class Signature(name: String, arity: Int, isOperator: Boolean, isCustom: Boolean = false)
  private case class PhaseOneResult(
      orderedDefinitions: List[BeDefineFunction],
      definitionBySignature: Map[Signature, BeDefineFunction],
      userDefinitions: List[BeDefineFunction]
  )
  private case class ScriptParse(statements: List[BeExpression], layout: SnapCanvasScript)

  private var currentVars = new SnapControlFlow.VariableInterner

  private def withVars[T](interner: SnapControlFlow.VariableInterner)(body: => T): T = {
    val previous = currentVars
    currentVars = interner
    try body
    finally currentVars = previous
  }

  /** Failures propagate: a program that cannot be read is never replaced by an empty one. */
  def parseProjectWithLayout(loaded: Project): ParseWithLayout = {
    val project = withoutModuleLibraries(loaded)
    val interner = SnapControlFlow.VariableInterner.fromNames(project.variables.map(_.name.trim).filter(_.nonEmpty), project.variableTypes)
    withVars(interner) {
      val phaseOne = buildDefinitions(project)
      val scriptParses = parsePhaseTwoScripts(project, phaseOne)
      val statements = phaseOne.userDefinitions ++ scriptParses.flatMap(_.statements)
      val layout = SnapCanvasLayout(scriptParses.map(_.layout).filter(_.callCount > 0))
      ParseWithLayout(BeStartProgram(BeSequence.optionalBody(statements)), layout)
    }
  }

  private def slotDataType(slot: String): BeDataType = slot match {
    case "%n" => BeDataType.Numeric
    case "%b" => BeDataType.Boolean
    case _ => BeDataType.AnyType
  }

  private def variableNameFromReporter(variable: Option[String], inputs: Vector[InputValue]): String =
    variable.filter(_.trim.nonEmpty)
      .orElse(inputs.collectFirst { case Literal(value) if value.trim.nonEmpty => value.trim })
      .getOrElse("x")

  /** A variable reporter is a value, not a command. Snap does not keep it in a script stack. */
  private def commandStatements(statements: List[BeExpression]): List[BeExpression] =
    statements.filterNot(_.isInstanceOf[BeUseValue])

  private def reporterExpressionFromModel(block: BlockLike, phaseOne: PhaseOneResult): BeExpression = {
    val selector = blockSelector(block).getOrElse("reportTrue")
    SnapControlFlow.conditionFromSnapReporter(reporterCallFromModel(selector, block.inputs.toList, phaseOne))
  }

  private def reporterCallFromModel(selector: String, inputs: List[InputValue], phaseOne: PhaseOneResult): BeFunctionCall = {
    val args = expandModelInputsToExpressions(inputs, phaseOne)
    reporterCall(selector, args)
  }

  private def reporterCall(selector: String, args: List[BeExpression]): BeFunctionCall = {
    val params = args.indices.toList.map { idx =>
      BeDefineVariable(BeEntityName.fromCodeString(s"arg$idx"), BeDataType.AnyType)
    }
    val define = BeDefineFunction(
      params.toList,
      None,
      BeExpression.pass,
      BeDefineFunction.functionInfo(BeEntityName.fromUniversalNameInParts(selector))
    )
    BeFunctionCall.fromDefinition(define, params.zip(args).toMap)
  }

  private def expandModelInputsToExpressions(inputs: List[InputValue], phaseOne: PhaseOneResult): List[BeExpression] =
    inputs.flatMap {
      // An empty slot keeps its position: it is 0 in a number slot (see slotLiteral), not a missing argument.
      case Literal(value) => List(slotLiteral(value, numeric = true))
      case BoolLiteral(value) => List(literalValue(booleanRaw(value)))
      case ListLiteral(items) => expandModelInputsToExpressions(items.toList, phaseOne)
      case NestedBlock(block) => parseBlock(block, phaseOne).toList
      case NestedScript(script) => List(parseScriptBody(script, phaseOne))
      case ColorLiteral(value) =>
        List(literalValue(colorLiteralToPython(value)))
    }

  /** A Snap slot literal. Variables are separate reporters (`<block var="x"/>`), so slot text is text:
    * numbers stay numbers, other text is a text literal, and an empty number slot is 0, as in Snap.
    */
  private def slotLiteral(value: String, numeric: Boolean): BeExpression =
    if value.trim.toDoubleOption.nonEmpty then literalValue(value.trim)
    else if value.isEmpty && numeric then literalValue("0")
    else literalValue(StringLiteral.quote(value))

  /** The result of a reporter (of `valueType`) or a predicate (a truth value); commands return nothing. */
  private def reportedResult(blockType: SnapVocabulary.BlockType, valueType: BeDataType): Option[BeDefineVariable] = blockType match {
    case SnapVocabulary.BlockType.Reporter => Some(BeDefineVariable(BeEntityName.fromUniversalNameInParts("result"), valueType))
    case SnapVocabulary.BlockType.Predicate => Some(BeDefineVariable(BeEntityName.fromUniversalNameInParts("result"), BeDataType.Boolean))
    case _ => None
  }

  /** Snap values are untyped: a reporter's result type is the one type all its reports share, if they do. */
  private def reportedType(body: BeSequence): BeDataType = {
    def reports(expression: BeExpression): List[BeExpression] = expression match {
      case BeReturn(Some(value)) => List(value)
      case sequence: BeSequence => sequence.body.toList.flatMap(reports)
      case structure: BeControlStructure => structure.allPossibleBodies.toList.flatMap(reports)
      case _ => Nil
    }
    reports(body).map(snapValueType).distinct match {
      case List(single) => single
      case _ => BeDataType.AnyType
    }
  }

  /** Snap operator calls are read untyped; their result is a number (arithmetic) or a truth value. */
  private def snapValueType(value: BeExpression): BeDataType = value match {
    case call: BeFunctionCall if call.isOperator =>
      val symbol = call.funcDef.functionTypeInfo.displayName.universalInterpretation()
      if Set("+", "-", "*", "/", "//", "%", "fmod", "quotient", "**").contains(symbol) then BeDataType.Numeric
      else if Set("<", "<=", ">", ">=", "==", "!=", "and", "or", "not").contains(symbol) then BeDataType.Boolean
      else BeDataType.AnyType
    case other => other.staticInformationExpression.staticType match {
      case BeDataType.Error | BeDataType.Unit => BeDataType.AnyType
      case known => known
    }
  }

  private def isWholeNumber(value: BeExpression, counters: Set[BeDefineVariable]): Boolean = value match {
    case BeUseValue(BeDataValueLiteral(raw), _) => raw.trim.toIntOption.isDefined
    case BeUseValue(BeUseValueReference(variable), _) => counters(variable) || variable.variableType == BeDataType.Int
    case call: BeFunctionCall if call.funcDef.intrinsic.contains(BeIntrinsic.ToInteger) => true
    case call: BeFunctionCall if call.isOperator =>
      Set("+", "-", "*", "fmod")(call.funcDef.functionTypeInfo.displayName.universalInterpretation()) &&
        call.arguments.nonEmpty && call.arguments.forall(isWholeNumber(_, counters))
    case other => other.staticInformationExpression.staticType == BeDataType.Int
  }

  /** Snap-native body is a direct `<script>` child; `<scripts>` holds extras / legacy bodies. */
  private def buildDefinitions(project: Project): PhaseOneResult = {
    val customDefs = project.customDefinitions.toList.map { defn =>
      defn -> project.functionTypes(defn)
    }
    val signatures = (collectSignatures(project) ++ customDefs.map((defn, _) => customSignature(defn))).distinct
    // Reporters and predicates return a value; their calls, also inside definitions, are expressions.
    val reported = customDefs.flatMap { (defn, types) =>
      reportedResult(defn.blockType, types.result.getOrElse(BeDataType.AnyType)).map(customSignature(defn) -> _)
    }.toMap
    val stubs = signatures.map { signature =>
      val stub = createDefinition(signature)
      if signature.isCustom && SnapModuleBlocks.byName(signature.name, signature.arity).nonEmpty then stub
      else stub.copy(outputs = reported.get(signature))
    }
    val stubMap = signatures.zip(stubs).toMap
    val phaseOneStubs = PhaseOneResult(stubs, stubMap, Nil)
    val userDefinitions = customDefs.flatMap { (defn, types) =>
      stubMap.get(customSignature(defn)).map { stub =>
        val parameters = customParameters(defn, stub).map(parameter =>
          types.parameters.get(SnapControlFlow.variableName(parameter)).fold(parameter)(typed => parameter.copy(variableType = typed)))
        val body = defn.body.headOption.map(parseDefinitionBody(_, parameters, types.variables, phaseOneStubs)).getOrElse(BeSequence.optionalBody(Nil))
        BeDefineFunction(
          parameters,
          // The header keeps the declared result type; without it, the type all reports share.
          reportedResult(defn.blockType, types.result.getOrElse(reportedType(body))),
          body,
          BeDefineFunction.functionInfo(BeEntityName.fromUniversalNameInParts(SnapTurtleCatalog.pythonNameFromCustomSpec(defn.spec)))
        )
      }
    }
    val userBySpec = customDefs.zip(userDefinitions).map((entry, fn) => customSignature(entry._1) -> fn).toMap
    val merged = stubMap ++ userBySpec
    PhaseOneResult(merged.values.toList, merged, userDefinitions)
  }

  private def customSignature(defn: CustomBlockDefinition): Signature = {
    val arity = math.max(defn.inputs.size, SnapTurtleCatalog.arityFromSpec(defn.spec))
    Signature(customSignatureName(defn.spec), arity, false, isCustom = true)
  }

  /** A block's body; its script variables take the types its header names (`headerTypes`), others the type of their
    * first assignment, as Snap variables have no type of their own.
    */
  private def parseDefinitionBody(script: Script, parameters: List[BeDefineVariable], headerTypes: Map[String, BeDataType],
      phaseOne: PhaseOneResult): BeSequence = {
    val (declarations, commands) = script.blocks.span(blockSelector(_).contains("doDeclareVariables"))
    val names = declarations.flatMap(_.inputs match {
      case Vector(ListLiteral(items)) => items.map {
        case Literal(name) if name.trim.nonEmpty => name
        case _ => throw ProgrammingConversionException.unsupported("A script variable needs a literal name.")
      }
      case _ => throw ProgrammingConversionException.unsupported("A script variable needs a literal name.")
    })
    // A script variable hides a project variable of its name, as in Snap; the program checks that the project variable
    // is then no variable of the program (SnapToExpression), which a function's local could not hide.
    val occupied = parameters.map(SnapControlFlow.variableName).toSet
    if names.distinct.size != names.size then
      throw ProgrammingConversionException.unsupported("The same script variable is declared more than once.")
    val locals = names.map { name =>
      val variable = BeDefineVariable(BeEntityName.fromCodeString(name), headerTypes.getOrElse(name, BeDataType.Numeric))
      if occupied(name) || SnapControlFlow.variableName(variable) != name then
        throw ProgrammingConversionException.unsupported(s"The script variable '$name' cannot be represented unambiguously.")
      variable
    }
    def read(bindings: Seq[BeDefineVariable]) = withVars(currentVars.withBindings(parameters ++ bindings)) {
      parseScriptBody(script.copy(blocks = commands), phaseOne)
    }
    val body = read(locals)
    if locals.isEmpty then return body
    def declared(local: BeDefineVariable) = headerTypes.contains(SnapControlFlow.variableName(local))
    val bindings = locals.map { local =>
      def readsLocal(node: BeExpression) = node.subtree.exists {
        case BeUseValue(BeUseValueReference(`local`), _) => true
        case _ => false
      }
      val firstUse = body.body.find(_.subtree.exists {
        case BeAssignVariable(`local`, _) | BeUseValue(BeUseValueReference(`local`), _) => true
        case loop: BeFor => loop.variable == local
        case loop: BeForEach => loop.variable == local
        case _ => false
      })
      firstUse match {
        // A loop sets its counter before any pass reads it, so the counter needs no value of its own.
        case Some(loop: BeFor) if loop.variable == local && !readsLocal(loop.start) && !readsLocal(loop.end) => local
        case Some(loop: BeForEach) if loop.variable == local && !readsLocal(loop.list) => local
        case Some(BeAssignVariable(`local`, value)) if !readsLocal(value) =>
          if declared(local) then local else local.copy(variableType = snapValueType(value))
        case _ => local.copy(initValue = Some(literalValue(SnapMetaHeader.defaultLiteral(local.variableType))))
      }
    }
    val variables = bindings.map(_.copy(initValue = None))
    val typedBody = if variables == locals then body else read(variables)
    val scoped = variables.toSet
    // A declared `int` takes only whole numbers: values Snap computes as whole, or loop counters with whole bounds.
    val declaredIntegers = variables.filter(variable => headerTypes.get(SnapControlFlow.variableName(variable)).contains(BeDataType.Int)).toSet
    val nodes = typedBody.subtree
    val counters = if declaredIntegers.isEmpty then Set.empty[BeDefineVariable] else {
      val assigned = nodes.collect { case BeAssignVariable(target, _) => target }.toSet
      nodes.foldLeft(Set.empty[BeDefineVariable]) {
        case (known, loop: BeFor) if !assigned(loop.variable) && isWholeNumber(loop.start, known) && isWholeNumber(loop.end, known) =>
          known + loop.variable
        case (known, _) => known
      }
    }
    nodes.foreach {
      case BeAssignVariable(target, value) if declaredIntegers.contains(target) && !isWholeNumber(value, counters) =>
        throw ProgrammingConversionException.unsupported(s"The script variable '${SnapControlFlow.variableName(target)}' needs a whole-number value.")
      // A type the header declares holds as an annotation does in Python; an inferred one must fit every assignment.
      case BeAssignVariable(target, value) if scoped(target) && !declared(target) &&
          (target.variableType == BeDataType.AnyType || target.variableType != snapValueType(value)) =>
        throw ProgrammingConversionException.unsupported(s"The script variable '${SnapControlFlow.variableName(target)}' has no single supported type.")
      case _ => ()
    }
    BeSequence.optionalBody((bindings.filter(_.initValue.isDefined) ++ typedBody.body).toList)
  }

  /** Parameters named by the spec, else by the declared inputs (`argN` when unnamed), else the stub's. */
  private def customParameters(defn: CustomBlockDefinition, stub: BeDefineFunction): List[BeDefineVariable] = {
    val specNames = SnapTurtleCatalog.inputNamesFromSpec(defn.spec)
    if specNames.nonEmpty then
      specNames.zipWithIndex.map((name, index) => BeDefineVariable(BeEntityName.fromCodeString(name), slotDataType(defn.inputs.lift(index).map(_.inputType).getOrElse("%s")))).toList
    else if defn.inputs.nonEmpty then
      defn.inputs.toList.zipWithIndex.map { (inp, idx) =>
        val name =
          if inp.name.trim.nonEmpty then inp.name.trim
          else s"arg${idx + 1}"
        BeDefineVariable(BeEntityName.fromCodeString(name), BeDataType.AnyType)
      }
    else stub.inputs
  }

  private def parsePhaseTwoScripts(project: Project, phaseOne: PhaseOneResult): List[ScriptParse] = {
    project.scenes.toList.flatMap { scene =>
      val stage = parseScriptsWithLayout(scene.stage.scripts, phaseOne)
      val sprites = scene.stage.sprites.toList.flatMap(sprite => parseScriptsWithLayout(sprite.scripts, phaseOne))
      stage ++ sprites
    }
  }

  private def parseScriptsWithLayout(scripts: Vector[Script], phaseOne: PhaseOneResult): List[ScriptParse] =
    scripts.toList.map { script =>
      val statements = commandStatements(script.blocks.toList.flatMap(block => parseBlock(block, phaseOne)))
      val x = script.x.map(_.round.toInt).getOrElse(156)
      val y = script.y.map(_.round.toInt).getOrElse(66)
      val hasReceiveGo = script.blocks.headOption.exists(block => blockSelector(block).contains("receiveGo"))
      ScriptParse(
        statements,
        SnapCanvasScript(x, y, SnapExpressionSupport.scriptStatementCount(statements), hasReceiveGo)
      )
    }

  private object SignedRemainder {
    def unapply(block: BlockLike): Option[(InputValue, InputValue)] = {
      def monadic(input: InputValue, name: String) = input match {
        case NestedBlock(PrimitiveBlock(Some("reportMonadic"), _, Vector(Literal(`name`), operand), _)) => Some(operand)
        case _ => None
      }
      block match {
        case PrimitiveBlock(Some("reportVariadicProduct"), _, Vector(ListLiteral(Vector(sign,
              NestedBlock(PrimitiveBlock(Some("reportModulus"), _, Vector(left, right), _))))), _) =>
          for {
            dividend <- monadic(sign, "sign")
            same <- monadic(left, "abs") if same == dividend
            divisor <- monadic(right, "abs")
          } yield dividend -> divisor
        case _ => None
      }
    }
  }

  /** `sign of x × floor of (abs of x)`: the truncation `int(x)` as Snap shows it. */
  private object Truncation {
    def unapply(block: BlockLike): Option[InputValue] = {
      def monadic(input: InputValue, name: String) = input match {
        case NestedBlock(PrimitiveBlock(Some("reportMonadic"), _, Vector(Literal(`name`), operand), _)) => Some(operand)
        case _ => None
      }
      block match {
        case PrimitiveBlock(Some("reportVariadicProduct"), _, Vector(ListLiteral(Vector(sign, floor))), _) =>
          for {
            value <- monadic(sign, "sign")
            magnitude <- monadic(floor, "floor")
            same <- monadic(magnitude, "abs") if same == value
          } yield value
        case _ => None
      }
    }
  }

  private def parseBlock(block: BlockLike, phaseOne: PhaseOneResult): Option[BeExpression] =
    block match
      case Truncation(value) =>
        val operand = parseInputValue(value, None, phaseOne)
        if !SnapControlFlow.passiveOperand(operand) then
          throw it.evadid.vm.code.errors.ProgrammingConversionException.unsupported("A truncation needs a repeatable number.")
        Some(SnapControlFlow.mathCall("int", List(operand)))
      case SignedRemainder(left, right) =>
        val operands = List(left, right).map(parseInputValue(_, None, phaseOne))
        val call = SnapControlFlow.operatorCall("fmod", operands)
        if !SnapControlFlow.passiveOperand(operands.head) then
          throw it.evadid.vm.code.errors.ProgrammingConversionException.unsupported("A signed remainder needs a repeatable dividend.")
        Some(call)
      case PrimitiveBlock(None, Some(name), _, _) =>
        Some(SnapControlFlow.useVariable(currentVars.intern(name)))
      // Blocks a written project defines for built-ins Snap lacks (π, trim, contains) call those built-ins.
      case CustomBlockCall(spec, _, inputs, _, _) if SnapLibraryBlocks.bySpec(spec).nonEmpty =>
        Some(SnapLibraryBlocks.bySpec(spec).get.call(expandModelInputsToExpressions(inputs.toList, phaseOne)))
      case PrimitiveBlock(Some("reportGetVar"), variable, inputs, _) =>
        Some(SnapControlFlow.useVariable(currentVars.intern(variableNameFromReporter(variable, inputs))))
      case _ =>
        blockSelector(block).flatMap {
          case "doRepeat" => Some(parseDoRepeat(block, phaseOne))
          case "doFor" => Some(parseDoFor(block, phaseOne))
          case "doForEach" => Some(parseDoForEach(block, phaseOne))
          case "doIfElse" => Some(parseDoIfElse(block, phaseOne))
          case "doIf" => Some(parseDoIf(block, phaseOne))
          case "doUntil" => Some(parseDoUntil(block, phaseOne))
          case "doSetVar" => Some(parseDoSetVar(block, phaseOne))
          case "doDeclareVariables" => throw ProgrammingConversionException.unsupported(
            "Script variables can be converted at the start of a custom block.")
          case "doChangeVar" => Some(parseDoChangeVar(block, phaseOne))
          case "doStopThis" => block.inputs.toList match {
            case List(Literal("this block")) => Some(BeReturn(None))
            case _ => throw ProgrammingConversionException.unsupported(
              "Only stop this block can be converted to a function return.")
          }
          // `say/think … for … secs` print like `say/think`; the bubble's duration has no counterpart in text output.
          case selector @ ("doSayFor" | "doThinkFor") => block match {
            case primitive: PrimitiveBlock => parseGenericBlock(primitive.copy(
              selector = Some(if selector == "doSayFor" then "bubble" else "doThink"), inputs = primitive.inputs.take(1)), phaseOne)
            case _ => parseGenericBlock(block, phaseOne)
          }
          case "reportMonadic" => block.inputs.toList match {
            case Literal(function) :: value if Set("sqrt", "abs")(function.trim) =>
              Some(SnapControlFlow.mathCall(function.trim, expandModelInputsToExpressions(value, phaseOne)))
            case Literal(function) :: _ => throw ProgrammingConversionException.unsupported(
              s"Snap's '${function.trim} of' has no translation; only 'sqrt of' and 'abs of' have.")
            case _ => throw ProgrammingConversionException.unsupported("Snap's function reporter needs a chosen function.")
          }
          case "reportRandom" => block.inputs.toList match {
            case List(Literal(low), Literal(high)) if low.trim.toDoubleOption.contains(0.0) && high.trim == SnapControlFlow.RandomUpperBound =>
              Some(SnapControlFlow.mathCall("random", Nil))
            // Other bounds draw a whole number between them, both included, as `randint` does.
            case _ => Some(SnapControlFlow.mathCall("randint", expandModelInputsToExpressions(block.inputs.toList, phaseOne)))
          }
          // `(index of v in xs) - 1`, as written for a list's index of a value, is that index.
          case "reportDifference" if (block.inputs.toList match {
                case List(NestedBlock(PrimitiveBlock(Some("reportListIndex"), _, _, _)), Literal(one)) => one.trim == "1"
                case _ => false
              }) =>
            val NestedBlock(index) :: _ = block.inputs.toList: @unchecked
            Some(listBlock("reportListIndex", expandModelInputsToExpressions(index.inputs.toList, phaseOne)) match {
              case call: BeFunctionCall if call.isOperator => call.arguments.head
              case other => other
            })
          case selector if ListBlocks.contains(selector) => Some(listBlock(selector, expandModelInputsToExpressions(block.inputs.toList, phaseOne)))
          case selector if TextBlocks.contains(selector) => Some(textBlock(selector, expandModelInputsToExpressions(block.inputs.toList, phaseOne)))
          case "reportRound" => Some(SnapControlFlow.mathCall("round_half_up", expandModelInputsToExpressions(block.inputs.toList, phaseOne)))
          case selector @ ("reportVariadicMin" | "reportVariadicMax") => expandModelInputsToExpressions(block.inputs.toList, phaseOne) match {
            case values @ List(_, _) => Some(SnapControlFlow.mathCall(if selector == "reportVariadicMin" then "min" else "max", values))
            case _ => throw ProgrammingConversionException.unsupported(s"Snap's ${if selector == "reportVariadicMin" then "min" else "max"} translates only with two inputs.")
          }
          case "reportJoinWords" => Some(SnapControlFlow.textJoin(expandModelInputsToExpressions(block.inputs.toList, phaseOne)))
          case "doReport" => Some(BeReturn(Some(block.inputs.headOption.map(parseInputValue(_, None, phaseOne)).getOrElse(BeExpression.pass))))
          case name if SnapControlFlow.isSnapValueReporter(name) =>
            Some(reporterExpressionFromModel(block, phaseOne))
          case _ => parseGenericBlock(block, phaseOne)
        }

  /** Snap's list blocks, read as the shared list objects; Snap's positions count from 1. */
  private val ListBlocks = Set("reportNewList", "reportReshape", "reportListItem", "doReplaceInList", "doAddToList", "reportListAttribute",
    "reportListContainsItem", "reportListIndex", "doDeleteFromList", "doInsertInList")

  private def listBlock(selector: String, inputs: List[BeExpression]): BeExpression = {
    def index(position: BeExpression) = position match {
      case BeUseValue(BeDataValueLiteral(raw), _) if raw.trim.toIntOption.isEmpty => throw ProgrammingConversionException.unsupported(
        s"Snap's list position '${raw.trim}' has no translation; only numbers have.")
      case other => SnapControlFlow.listIndex(other)
    }
    (selector, inputs) match {
      case ("reportNewList", items) => ListFunctionality.of(items, ListFunctionality.commonType(items))
      case ("reportReshape", List(value, length)) => ListFunctionality.filled(length, value, ListFunctionality.commonType(List(value)))
      case ("reportListItem", List(position, list)) => ListFunctionality.call(BeIntrinsic.ListGet, list, List(index(position)))
      case ("doReplaceInList", List(position, list, value)) => ListFunctionality.call(BeIntrinsic.ListSet, list, List(index(position), value))
      case ("doAddToList", List(value, list)) => ListFunctionality.call(BeIntrinsic.ListAppend, list, List(value))
      case ("reportListAttribute", List(BeUseValue(BeDataValueLiteral(attribute), _), list)) if StringLiteral.content(attribute).trim == "length" =>
        ListFunctionality.call(BeIntrinsic.ListLength, list, Nil)
      case ("reportListAttribute", _) => throw ProgrammingConversionException.unsupported("Of Snap's list attributes only 'length' has a translation.")
      case ("reportListContainsItem", List(list, value)) => ListFunctionality.call(BeIntrinsic.ListContains, list, List(value))
      // Snap's position of a value (0 without one) is the shared index (-1 without one) plus one.
      case ("reportListIndex", List(value, list)) => SnapControlFlow.listPosition(ListFunctionality.call(BeIntrinsic.ListIndexOf, list, List(value)))
      case ("doDeleteFromList", List(position, list)) => ListFunctionality.call(BeIntrinsic.ListRemoveAt, list, List(index(position)))
      case ("doInsertInList", List(value, position, list)) => ListFunctionality.call(BeIntrinsic.ListInsert, list, List(index(position), value))
      case ("reportReshape", _) => throw ProgrammingConversionException.unsupported("Snap's reshape translates only to one dimension.")
      case _ => throw ProgrammingConversionException.unsupported(s"Snap's $selector block needs all its inputs.")
    }
  }

  /** Snap's text reporters, read as the shared text methods; Snap's letter positions count from 1. */
  private val TextBlocks = Set("reportTextAttribute", "reportStringSize", "reportLetter", "reportTextSplit")

  private def textBlock(selector: String, inputs: List[BeExpression]): BeExpression = (selector, inputs) match {
    case ("reportStringSize", List(text)) => TextFunctionality.call(BeIntrinsic.TextLength, text, Nil)
    case ("reportTextSplit", List(text, separator)) => TextFunctionality.call(BeIntrinsic.TextSplit, text, List(separator))
    case ("reportLetter", List(position, text)) => TextFunctionality.call(BeIntrinsic.TextLetter, text, List(SnapControlFlow.listIndex(position)))
    case ("reportTextAttribute", List(BeUseValue(BeDataValueLiteral(attribute), _), text)) =>
      StringLiteral.content(attribute).trim match {
        case "length" => TextFunctionality.call(BeIntrinsic.TextLength, text, Nil)
        case "upper case" => TextFunctionality.call(BeIntrinsic.TextUpperCase, text, Nil)
        case "lower case" => TextFunctionality.call(BeIntrinsic.TextLowerCase, text, Nil)
        case other => throw ProgrammingConversionException.unsupported(s"Snap's text attribute '$other' has no translation.")
      }
    case _ => throw ProgrammingConversionException.unsupported(s"Snap's $selector block needs all its inputs.")
  }

  private def blockSelector(block: BlockLike): Option[String] = block match
    case PrimitiveBlock(selector, _, _, _) => selector
    case CustomBlockCall(spec, _, _, _, _) => Some(spec)

  private def parseDoRepeat(block: BlockLike, phaseOne: PhaseOneResult): BeExpression = {
    val inputs = block.inputs.toList
    // The count is a number or a reporter; an empty slot repeats zero times, as in Snap.
    val amount = valueFromModelInputs(inputs.take(1), phaseOne).getOrElse(literalValue("0"))
    BeRepeatNr(amount, firstScriptBody(inputs, phaseOne))
  }

  /** `for each item in list`: a loop over the list's items. */
  private def parseDoForEach(block: BlockLike, phaseOne: PhaseOneResult): BeExpression = {
    val inputs = block.inputs.toList
    val name = literalNameFromModelInputs(inputs).getOrElse("item")
    val list = dropNameModelInput(inputs).headOption.map(parseInputValue(_, None, phaseOne))
      .getOrElse(throw ProgrammingConversionException.unsupported("Snap's for each needs a list."))
    BeForEach(currentVars.intern(name), list, firstScriptBody(inputs, phaseOne))
  }

  private def parseDoFor(block: BlockLike, phaseOne: PhaseOneResult): BeExpression = {
    val inputs = block.inputs.toList
    val name = literalNameFromModelInputs(inputs).getOrElse("i")
    val rest = dropNameModelInput(inputs)
    val start = valueFromModelInputs(rest, phaseOne).getOrElse(literalValue("1"))
    val endInputs = rest match
      case _ :: tail => tail
      case Nil => Nil
    val end = valueFromModelInputs(endInputs, phaseOne).getOrElse(literalValue("1"))
    val body = firstScriptBody(inputs, phaseOne)
    BeFor(currentVars.intern(name), start, end, body)
  }

  /** The one-way loop that Snap's writer guards (`if start <= end` around `for` over the same bounds, as Snap's `for`
    * also counts down), read back as that loop rather than as a branch; otherwise every pass would add a guard.
    */
  private def guardedLoop(condition: BeExpression, body: BeSequence): Option[BeFor] = (condition, body.body) match {
    case (comparison: BeFunctionCall, List(loop @ BeFor(_, start, end, _, BeFor.Direction.Either)))
        if comparison.isOperator && comparison.arguments == List(start, end) =>
      SnapControlFlow.operatorSymbol(comparison) match {
        case "<=" => Some(loop.copy(direction = BeFor.Direction.Up))
        case ">=" => Some(loop.copy(direction = BeFor.Direction.Down))
        case _ => None
      }
    case _ => None
  }

  private def parseDoIfElse(block: BlockLike, phaseOne: PhaseOneResult): BeExpression = {
    val inputs = block.inputs.toList
    val condition = conditionFromModelInputs(inputs, phaseOne)
    val scripts = inputs.collect { case NestedScript(script) => script }
    val thenBody = scriptBody(scripts.headOption, phaseOne)
    val elseBody = scriptBody(scripts.drop(1).headOption, phaseOne)
    BeIfElse(BeSequence.conditionalBody(List(condition)), thenBody, elseBody)
  }

  private def parseDoIf(block: BlockLike, phaseOne: PhaseOneResult): BeExpression = {
    val inputs = block.inputs.toList
    val condition = conditionFromModelInputs(inputs, phaseOne)
    val body = firstScriptBody(inputs, phaseOne)
    guardedLoop(condition, body).getOrElse(BeIfElse(BeSequence.conditionalBody(List(condition)), body, BeSequence.optionalBody(Nil)))
  }

  private def parseDoUntil(block: BlockLike, phaseOne: PhaseOneResult): BeExpression = {
    val inputs = block.inputs.toList
    val condition = SnapControlFlow.invertCondition(conditionFromModelInputs(inputs, phaseOne))
    BeWhile(BeSequence.conditionalBody(List(condition)), firstScriptBody(inputs, phaseOne))
  }

  private def parseDoSetVar(block: BlockLike, phaseOne: PhaseOneResult): BeExpression = {
    val (name, valueInputs) = assignmentNameAndRestModel(block.inputs.toList)
    val value = valueFromModelInputs(valueInputs, phaseOne).getOrElse(literalValue("0"))
    SnapControlFlow.assignVariable(currentVars.intern(name), value)
  }

  private def parseDoChangeVar(block: BlockLike, phaseOne: PhaseOneResult): BeExpression = {
    val (name, amountInputs) = assignmentNameAndRestModel(block.inputs.toList)
    val amount = valueFromModelInputs(amountInputs, phaseOne).getOrElse(literalValue("1"))
    SnapControlFlow.changeVariable(currentVars.intern(name), amount)
  }

  /** The first slot of set/change is the variable, either `<l>name</l>` or `<block var="name"/>`. */
  private def assignmentNameAndRestModel(inputs: List[InputValue]): (String, List[InputValue]) =
    inputs match
      case Literal(value) :: rest if value.trim.nonEmpty => (value.trim, rest)
      case NestedBlock(block) :: rest =>
        reporterVariableName(block) match
          case Some(name) => (name, rest)
          case None => (literalNameFromModelInputs(inputs).getOrElse("x"), dropNameModelInput(inputs))
      case other => (literalNameFromModelInputs(other).getOrElse("x"), dropNameModelInput(other))

  private def reporterVariableName(block: BlockLike): Option[String] = block match
    case PrimitiveBlock(None, Some(name), _, _) if name.nonEmpty => Some(name)
    case PrimitiveBlock(Some("reportGetVar"), variable, inputs, _) => Some(variableNameFromReporter(variable, inputs))
    case _ => None

  private def literalNameFromModelInputs(inputs: List[InputValue]): Option[String] =
    inputs.collectFirst { case Literal(value) if value.trim.nonEmpty => value.trim }

  private def dropNameModelInput(inputs: List[InputValue]): List[InputValue] =
    inputs match
      case Literal(_) :: rest => rest
      case other => other

  private def valueFromModelInputs(inputs: List[InputValue], phaseOne: PhaseOneResult): Option[BeExpression] =
    inputs.headOption.map {
      case Literal(value) => slotLiteral(value, numeric = false)
      case BoolLiteral(value) => literalValue(booleanRaw(value))
      case NestedBlock(nested) => parseBlock(nested, phaseOne).getOrElse(literalValue("0"))
      case ListLiteral(items) => valueFromModelInputs(items.toList, phaseOne).getOrElse(literalValue("0"))
      case other => parseInputValue(other, None, phaseOne)
    }

  /** The condition slot: a predicate, a boolean literal, or empty, which Snap treats as false. */
  private def conditionFromModelInputs(inputs: List[InputValue], phaseOne: PhaseOneResult): BeExpression = inputs.headOption match {
    case Some(NestedBlock(nested)) => parseBlock(nested, phaseOne).getOrElse(literalValue("False"))
    case Some(BoolLiteral(value)) => literalValue(booleanRaw(value))
    case _ => literalValue("False")
  }

  private def parseScriptBody(script: Script, phaseOne: PhaseOneResult): BeSequence =
    BeSequence.optionalBody(commandStatements(script.blocks.toList.flatMap(block => parseBlock(block, phaseOne))))

  private def parseGenericBlock(block: BlockLike, phaseOne: PhaseOneResult): Option[BeExpression] = {
    val signature = signatureOf(block)
    val definition = phaseOne.definitionBySignature.get(signature)
    definition.map { defn =>
      val params = defn.inputs
      val values = block.inputs.toList
      // A primitive's slot kinds come from the catalog: an empty number slot (`forward ()`) is 0, as in Snap.
      val kinds = block match {
        case PrimitiveBlock(Some(selector), _, _, _) => SnapTurtleCatalog.inputKindsForSelector(selector)
        case _ => Nil
      }
      val mapped = params.zipAll(values, null, Literal(""))
        .filter(_._1 != null)
        .zipWithIndex
        .map { case ((parameter, input), index) =>
          parameter -> (input match {
            case Literal(value) if kinds.lift(index).contains(SnapTurtleCatalog.SnapInputKind.Numeric) =>
              slotLiteral(value, numeric = true)
            case other => parseInputValue(other, Some(parameter), phaseOne)
          })
        }.toMap
      BeFunctionCall.fromDefinition(defn, mapped)
    }
  }

  private def literalValue(raw: String): BeUseValue = BeUseValue(BeDataValueLiteral(raw), None)

  /** The first nested script among `inputs` as a body; a missing one is empty. */
  private def firstScriptBody(inputs: List[InputValue], phaseOne: PhaseOneResult): BeSequence =
    scriptBody(inputs.collectFirst { case NestedScript(script) => script }, phaseOne)

  private def scriptBody(script: Option[Script], phaseOne: PhaseOneResult): BeSequence =
    script.map(parseScriptBody(_, phaseOne)).getOrElse(BeSequence.optionalBody(Nil))

  /** Snap booleans as the shared tree spells literals (`True`/`False`, as in the other front ends). */
  private def booleanRaw(value: Boolean): String = if value then "True" else "False"

  private def parseInputValue(input: InputValue, context: Option[BeDefineVariable], phaseOne: PhaseOneResult): BeExpression = input match {
    case Literal(value) => slotLiteral(value, numeric = context.exists(_.variableType == BeDataType.Numeric))
    case BoolLiteral(value) => BeUseValue(BeDataValueLiteral(booleanRaw(value)), context)
    case ColorLiteral(value) => BeUseValue(BeDataValueLiteral(colorLiteralToPython(value)), context)
    case ListLiteral(items) =>
      val flattened = items.map {
        case Literal(v) => v
        case BoolLiteral(v) => booleanRaw(v)
        case _ => "item"
      }.mkString("[", ",", "]")
      BeUseValue(BeDataValueLiteral(flattened), context)
    case NestedScript(script) => parseScriptBody(script, phaseOne)
    case NestedBlock(block) => parseBlock(block, phaseOne).getOrElse(BeExpression.pass)
  }

  private def collectSignatures(project: Project): List[Signature] = project.allBlocks.toList.map(signatureOf).distinct


  /** A block plus every block nested in its slots, scripts and lists. */
  private def signatureOf(block: BlockLike): Signature = block match {
    // Timed bubbles use the same one-input definition as their untimed form.
    case PrimitiveBlock(Some("doSayFor"), _, _, _) => Signature("bubble", 1, false)
    case PrimitiveBlock(Some("doThinkFor"), _, _, _) => Signature("doThink", 1, false)
    case PrimitiveBlock(selector, variable, inputs, _) =>
      val name = selector.orElse(variable).getOrElse("block")
      Signature(name, inputs.size.max(0), OperatorSymbols.contains(name))
    case CustomBlockCall(spec, _, inputs, _, _) =>
      Signature(customSignatureName(spec), inputs.size.max(0), false, isCustom = true)
  }

  private def customSignatureName(spec: String): String =
    SnapTurtleCatalog.pythonNameFromCustomSpec(spec)

  private def colorLiteralToPython(value: TurtleStitchProgramModel.Rgba): String = {
    val raw = s"${value.r},${value.g},${value.b},${value.a}"
    SnapInputCodec.pythonQuotedColorFromRaw(raw).getOrElse(StringLiteral.quote(raw))
  }

  private def createDefinition(signature: Signature): BeDefineFunction = {
    val params = (1 to signature.arity).toList.map { idx =>
      BeDefineVariable(BeEntityName.fromCodeString(s"arg$idx"), BeDataType.AnyType)
    }
    val displayName = SnapTurtleCatalog.canonicalPythonName(signature.name)
    val entityName = if signature.isCustom then BeEntityName.fromUniversalNameInParts(displayName)
      else TurtleCommand.resolveCanonicalNames(displayName)
        .getOrElse(BeEntityName.fromUniversalNameInParts(displayName))

    if (signature.isOperator)
      BeDefineFunction(params, None, BeExpression.pass, BeDefineFunction.operatorInfo(signature.name, if signature.arity <= 1 then 0 else 1))
    else if !signature.isCustom then
      TurtleCommand.resolveTurtleMethod(displayName)
        .map(_.copy(inputs = params))
        // Library blocks bind to the same built-in definitions as Python and Java calls.
        .orElse(DefaultDefinitions.builtinFunctionDefinitions.collectFirst {
          case (`displayName`, builtin) if builtin.inputs.size == params.size => builtin
        })
        .getOrElse(BeDefineFunction(params, None, BeExpression.pass, BeDefineFunction.functionInfo(entityName)))
    else
      // Predefined module blocks call the module's function, as `NumberList.get` does in Python and Java.
      SnapModuleBlocks.byName(signature.name, signature.arity).map(_.definition)
        .getOrElse(BeDefineFunction(params, None, BeExpression.pass, BeDefineFunction.functionInfo(entityName)))
  }
}

}

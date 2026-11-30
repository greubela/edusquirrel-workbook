package it.evadid.vm.conversion.snapexpression

import it.evadid.core.datastructures.language.AppLanguage.SnapLanguage
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeSequence}
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.{BeAssignVariable, BeFunctionCall, BeUseValue}
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchToBeExpressionParser
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.snap.SnapTurtleCatalog
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}

/** Snap execution metadata becomes ordinary startup and uncalled functions in the shared tree. */
object SnapToExpression {
  /** Raw XML's project, read with the meta information its scene header holds ([[SnapMetaHeader]]). */
  def convert(document: it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel.Document): TurtleStitchToBeExpressionParser.ParseWithLayout = {
    val project = it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchModelMapper.toProject(document)
    convert(project, SnapExpressionSupport.unsupportedSnapSelectors(document, project))
  }

  /** A Snap state's project, read with the state's `meta` information rather than its header's. */
  def convert(document: it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel.Document,
      meta: it.evadid.workbook.interactions.programming.state.SnapStateMetaInformation): TurtleStitchToBeExpressionParser.ParseWithLayout = {
    val project = it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchModelMapper.toProject(document).copy(meta = meta)
    convert(project, SnapExpressionSupport.unsupportedSnapSelectors(document, project))
  }

  def convert(project: TurtleStitchProgramModel.Project, unsupported: List[String]): TurtleStitchToBeExpressionParser.ParseWithLayout =
    if unsupported.nonEmpty then
      throw it.evadid.vm.code.errors.ProgrammingConversionException.unsupported(s"Unsupported Snap blocks: ${unsupported.mkString(", ")}")
    else {
      // Each pass types the variables whose values are typed now; a value read from a variable still untyped waits.
      def typed(project: TurtleStitchProgramModel.Project, passes: Int): TurtleStitchToBeExpressionParser.ParseWithLayout = {
        val parsed = fromProject(project)
        val inferred = assignedTypes(parsed.expression, project)
        if inferred.isEmpty || passes == 0 then parsed
        else typed(project.copy(meta = project.meta.copy(variables = project.meta.variables ++ inferred.map((name, dataType) =>
          name -> it.evadid.workbook.interactions.programming.state.VariableConfig(BeEntityName.fromCodeString(name), dataType,
            project.meta.variables.get(name).map(_.position).getOrElse(it.evadid.workbook.interactions.programming.state.VariablePosition.Program))))),
          passes - 1)
      }
      val parsed = typed(project, 4)
      parsed.copy(expression = SnapStaticMembers.restored(parsed.expression, project.meta.visibilities))
    }

  /** Types of the project variables the meta information does not type, from the values the program assigns them (its
    * saved values included): numbers make a float, as in Snap; only truth values a bool, only text a str, only lists of one item type such a list. A variable
    * given values of different types stays untyped.
    */
  private def assignedTypes(expression: BeExpression, project: TurtleStitchProgramModel.Project): Map[String, BeDataType] = {
    def key(name: BeEntityName) = name.universalInterpretation()
    val untyped = project.variables.map(_.name.trim).filterNot(project.variableTypes.contains).map(name => key(BeEntityName.fromCodeString(name))).toSet
    // A value that reads an untyped variable has no type yet; a later pass, with that variable typed, gives it one.
    def waits(value: BeExpression) = value.subtree.exists {
      case BeUseValue(it.evadid.vm.types.BeUseValueReference(used), _) => untyped(key(used.name))
      case _ => false
    }
    val numbers = Set[BeDataType](BeDataType.Int, BeDataType.Numeric)
    // Arithmetic on numbers is a number, whatever type the operator declares.
    def valueType(value: BeExpression): BeDataType = value match {
      case call: BeFunctionCall if call.isOperator && Set("+", "-", "*", "/", "//", "%", "**", "fmod")(
          call.funcDef.functionTypeInfo.displayName.universalInterpretation()) && call.arguments.nonEmpty &&
          call.arguments.forall(argument => numbers(valueType(argument))) => BeDataType.Numeric
      case other => other.staticInformationExpression.staticType
    }
    val assigned = expression.subtree.collect {
      case BeAssignVariable(target, value) if !waits(value) => key(target.name) -> valueType(value)
      case loop: BeFor => key(loop.variable.name) -> BeDataType.Numeric
      case loop: BeForEach => key(loop.variable.name) -> it.evadid.vm.modules.ListFunctionality.elementOf(loop.list)
    }.toSeq.groupMap(_._1)(_._2)
    project.variables.map(_.name.trim).filter(name => name.nonEmpty && !project.variableTypes.contains(name)).distinct.flatMap { name =>
      assigned.get(key(BeEntityName.fromCodeString(name))).map(_.distinct).collect {
        case types if types.forall(numbers) => name -> BeDataType.Numeric
        case Seq(single) if single == BeDataType.Boolean || single == BeDataType.String => name -> single
        // A variable that only ever holds lists of one item type (Snap's `list`, a text's split) is such a list.
        case Seq(list: BeDataType.ListType) => name -> list
      }
    }.toMap
  }

  private def fromProject(loaded: TurtleStitchProgramModel.Project): TurtleStitchToBeExpressionParser.ParseWithLayout = {
    val project = TurtleStitchToBeExpressionParser.withoutModuleLibraries(loaded)
    val parsed = TurtleStitchToBeExpressionParser.parseProjectWithLayout(project)
    val top = SnapExpressionSupport.topLevelStatements(parsed.expression)
    val definitions = top.collect { case definition: BeDefineFunction => definition }
    val statements = SnapExpressionSupport.scriptStatements(top)
    val (active, detached, _) = parsed.canvasLayout.scripts.foldLeft(
      (List.empty[BeExpression], List.empty[List[BeExpression]], statements)) { case ((active, detached, remaining), script) =>
      val (body, rest) = remaining.splitAt(script.callCount)
      if script.hasReceiveGo then (active ++ body, detached, rest)
      else (active, detached :+ body, rest)
    }
    // Each detached script becomes its own uncalled function, so converting back keeps the scripts apart.
    val unused = detached.filter(_.nonEmpty).zipWithIndex.map { (body, index) => BeDefineFunction(
      inputs = Nil, outputs = None, body = BeSequence.optionalBody(body),
      functionTypeInfo = BeDefineFunction.functionInfo(it.evadid.vm.BeProgram.unusedCodeName(index + 1))) }
    val startup = if parsed.canvasLayout.isEmpty then statements else active
    // The exporter declares variables with defaults even when startup initializes them.
    // Re-importing those declarations must not prepend another redundant assignment, and the
    // initial literal assignments stay ahead of the definitions, as module variables do.
    val (initial, rest) = startup.span {
      case BeAssignVariable(_, BeUseValue(_: BeDataValueLiteral, _)) => true
      case _ => false
    }
    val initialized = initial.collect { case BeAssignVariable(target, _) => target.name.universalInterpretation() }.toSet
    // Project variables (scene, stage and sprites) start with their saved value; block-local ones do not.
    // A list variable gets its list from the program; the number Snap saves for it is no list.
    val types = project.variableTypes
    def isList(variable: TurtleStitchProgramModel.Variable) = types.get(variable.name.trim).exists(_.isInstanceOf[BeDataType.ListType])
    // A variable that only startup uses and that its first statement using it sets (an assignment that does not read
    // it, or a loop's counter) needs no saved value: the saved value is the one the program assigns, which would
    // otherwise be assigned twice, and Java can declare a counter with its loop.
    def key(variable: BeDefineVariable) = variable.name.universalInterpretation()
    def mentions(node: BeExpression, name: String) = node.subtree.exists {
      case BeAssignVariable(target, _) => key(target) == name
      case BeUseValue(it.evadid.vm.types.BeUseValueReference(used), _) => key(used) == name
      case loop: BeFor => key(loop.variable) == name
      case loop: BeForEach => key(loop.variable) == name
      case _ => false
    }
    // A project variable the scene's header marks `global` is the program's variable, as it was before Snap; without
    // that mark (a variable made in Snap), one that a custom block or a detached script uses is the program's variable
    // and any other one is a local of the entry function the green flag script becomes. A block's own inputs, script
    // variables and counters hide project variables of their name, so they are no uses.
    def names(node: BeExpression) = node.subtree.collect {
      case BeAssignVariable(target, _) => key(target)
      case BeUseValue(it.evadid.vm.types.BeUseValueReference(used), _) => key(used)
      case loop: BeFor => key(loop.variable)
      case loop: BeForEach => key(loop.variable)
    }.toSet
    val own = project.customDefinitions.map(defn => SnapTurtleCatalog.pythonNameFromCustomSpec(defn.spec) ->
      TurtleStitchToBeExpressionParser.ownNames(defn).map(name => BeEntityName.fromCodeString(name).universalInterpretation())).toMap
    val shared = definitions.flatMap { definition =>
      val counters = definition.body.subtree.collect { case loop: BeFor => key(loop.variable); case loop: BeForEach => key(loop.variable) }
      names(definition.body) -- own.getOrElse(SnapExpressionSupport.pythonNameOf(definition), Set.empty) -- definition.inputs.map(key) -- counters
    }.toSet ++ unused.flatMap(function => names(function.body)) ++
      project.globalVariables.map(name => BeEntityName.fromCodeString(name).universalInterpretation())
    def setFirst(name: String) = !shared(name) && (initial ++ rest).find(mentions(_, name)).exists {
      case loop: BeFor => key(loop.variable) == name && !mentions(loop.start, name) && !mentions(loop.end, name)
      case loop: BeForEach => key(loop.variable) == name && !mentions(loop.list, name)
      case BeAssignVariable(target, value) => key(target) == name && !mentions(value, name)
      case _ => false
    }
    // A program variable that startup sets before anything (a custom block called earlier included) can read it is
    // declared by that assignment rather than by its saved value: a literal one initializes it where the program
    // declares its variables, a computed one stays in the green flag's place after a declaration with the type.
    val userFunctions = (definitions ++ unused).toSet
    def callsUserFunction(statement: BeExpression) = statement.subtree.exists {
      case call: BeFunctionCall => userFunctions(call.funcDef)
      case _ => false
    }
    val globalSetters: Map[String, BeAssignVariable] = shared.flatMap { name =>
      val index = startup.indexWhere(mentions(_, name))
      Option.when(index >= 0)(startup(index)).collect {
        case assignment @ BeAssignVariable(target, value)
            if key(target) == name && !mentions(value, name) && !startup.take(index).exists(callsUserFunction) => name -> assignment
      }
    }.toMap
    val hoisted: Set[BeExpression] = globalSetters.values.collect { case assignment @ BeAssignVariable(_, BeUseValue(_: BeDataValueLiteral, _)) => assignment }.toSet
    val variables = project.variables.filter { variable =>
      val name = BeEntityName.fromCodeString(variable.name).universalInterpretation()
      variable.name.trim.nonEmpty && !isList(variable) && !initialized(name) && !setFirst(name) && !globalSetters.contains(name)
    }.distinctBy(_.name).map { variable =>
      val literal = variable.value match {
        case Some(TurtleStitchProgramModel.BoolLiteral(value)) => if value then "True" else "False"
        case Some(TurtleStitchProgramModel.Literal(raw)) if raw.toDoubleOption.nonEmpty => raw
        case Some(TurtleStitchProgramModel.Literal(text)) => it.evadid.vm.types.StringLiteral.quote(text)
        case None => SnapMetaHeader.defaultLiteral(types.getOrElse(variable.name.trim, BeDataType.AnyType))
        case Some(other) => throw it.evadid.vm.code.errors.ProgrammingConversionException.unsupported(
          s"The saved value of Snap variable ${variable.name} (${other.getClass.getSimpleName}) has no Python form.")
      }
      // Snap variables are untyped: the meta information or their saved value gives their type (Project.variableTypes).
      val target = BeDefineVariable(BeEntityName.fromCodeString(variable.name), types.getOrElse(variable.name.trim, BeDataType.AnyType))
      BeAssignVariable(target, BeUseValue(BeDataValueLiteral(literal), None))
    }
    def isShared(statement: BeExpression) = statement match {
      case BeAssignVariable(target, _) => shared(key(target))
      case _ => false
    }
    val (savedShared, savedLocal) = variables.toList.partition(isShared)
    // The program variables' leading literal assignments and those that declare them, in startup's order.
    val moduleVariables = startup.filter(statement => hoisted(statement) || initial.contains(statement) && isShared(statement))
    val localValues = savedLocal ++ initial.filterNot(isShared)
    // Program variables without a value before the green flag (lists, computed values) are declared with their type.
    val valued = (savedShared ++ moduleVariables).collect { case BeAssignVariable(target, _) => key(target) }.toSet
    val declarations = startup.flatMap(_.subtree.collect { case BeAssignVariable(target, _) => target })
      .filter(target => shared(key(target)) && !valued(key(target))).distinctBy(key).map(_.copy(initValue = None))
    val sharedValues = savedShared ++ moduleVariables ++ declarations
    val entryBody = localValues ++ rest.filterNot(hoisted)
    // A block named main would be shadowed by the entry function; such a program keeps its green flag at startup.
    val ownMain = definitions.exists(definition => it.evadid.vm.conversion.printing.EntryFunction.isMainName(definition.functionTypeInfo.displayName))
    val entry = if entryBody.isEmpty then Nil
      else if ownMain then entryBody
      else {
        val main = BeDefineFunction(Nil, None, BeSequence.optionalBody(entryBody), BeDefineFunction.functionInfo(BeEntityName.fromCodeString("main")))
        List(main, it.evadid.vm.code.usage.BeFunctionCall.fromDefinition(main, Map.empty))
      }
    parsed.copy(expression = BeStartProgram(BeSequence.optionalBody(sharedValues ++ definitions ++ unused ++ entry)))
  }
}

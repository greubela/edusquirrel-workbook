package it.evadid.vm.conversion.snapexpression

import it.evadid.core.datastructures.language.AppLanguage.SnapLanguage
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeSequence}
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
  def convert(document: it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel.Document): TurtleStitchToBeExpressionParser.ParseWithLayout = {
    val project = it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchModelMapper.toProject(document)
    convert(project, SnapExpressionSupport.unsupportedSnapSelectors(document, project))
  }

  def convert(project: TurtleStitchProgramModel.Project, unsupported: List[String]): TurtleStitchToBeExpressionParser.ParseWithLayout =
    if unsupported.nonEmpty then
      throw it.evadid.vm.code.errors.ProgrammingConversionException.unsupported(s"Unsupported Snap blocks: ${unsupported.mkString(", ")}")
    else fromProject(project)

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
      case _ => false
    }
    // A project variable that a custom block or a detached script uses is the program's variable; any other one is a
    // local of the entry function the green flag script becomes. A block's own inputs, script variables and counters
    // hide project variables of their name, so they are no uses.
    def names(node: BeExpression) = node.subtree.collect {
      case BeAssignVariable(target, _) => key(target)
      case BeUseValue(it.evadid.vm.types.BeUseValueReference(used), _) => key(used)
      case loop: BeFor => key(loop.variable)
    }.toSet
    val own = project.customDefinitions.map(defn => SnapTurtleCatalog.pythonNameFromCustomSpec(defn.spec) ->
      TurtleStitchToBeExpressionParser.ownNames(defn).map(name => BeEntityName.fromCodeString(name).universalInterpretation())).toMap
    val shared = definitions.flatMap { definition =>
      val counters = definition.body.subtree.collect { case loop: BeFor => key(loop.variable) }
      names(definition.body) -- own.getOrElse(SnapExpressionSupport.pythonNameOf(definition), Set.empty) -- definition.inputs.map(key) -- counters
    }.toSet ++ unused.flatMap(function => names(function.body))
    own.values.flatten.find(shared).foreach { name =>
      throw it.evadid.vm.code.errors.ProgrammingConversionException.unsupported(
        s"The script variable '$name' hides a project variable that other scripts use, which has no shared form.")
    }
    def setFirst(name: String) = !shared(name) && (initial ++ rest).find(mentions(_, name)).exists {
      case loop: BeFor => key(loop.variable) == name && !mentions(loop.start, name) && !mentions(loop.end, name)
      case BeAssignVariable(target, value) => key(target) == name && !mentions(value, name)
      case _ => false
    }
    val variables = project.variables.filter { variable =>
      val name = BeEntityName.fromCodeString(variable.name).universalInterpretation()
      variable.name.trim.nonEmpty && !isList(variable) && !initialized(name) && !setFirst(name)
    }.distinctBy(_.name).map { variable =>
      val literal = variable.value match {
        case Some(TurtleStitchProgramModel.BoolLiteral(value)) => if value then "True" else "False"
        case Some(TurtleStitchProgramModel.Literal(raw)) if raw.toDoubleOption.nonEmpty => raw
        case Some(TurtleStitchProgramModel.Literal(text)) => it.evadid.vm.types.StringLiteral.quote(text)
        case None => SnapTypeHeaders.defaultLiteral(types.getOrElse(variable.name.trim, BeDataType.AnyType))
        case Some(other) => throw it.evadid.vm.code.errors.ProgrammingConversionException.unsupported(
          s"The saved value of Snap variable ${variable.name} (${other.getClass.getSimpleName}) has no Python form.")
      }
      // Snap variables are untyped, like those its scripts assign, unless the type header names their type.
      val target = BeDefineVariable(BeEntityName.fromCodeString(variable.name), types.getOrElse(variable.name.trim, BeDataType.AnyType))
      BeAssignVariable(target, BeUseValue(BeDataValueLiteral(literal), None))
    }
    def isShared(statement: BeExpression) = statement match {
      case BeAssignVariable(target, _) => shared(key(target))
      case _ => false
    }
    val (sharedValues, localValues) = (variables.toList ++ initial).partition(isShared)
    val entryBody = localValues ++ rest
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

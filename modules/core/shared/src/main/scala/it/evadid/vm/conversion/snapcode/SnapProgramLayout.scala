package it.evadid.vm.conversion.snapcode

import it.evadid.vm.BeProgram
import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.conversion.printing.EntryFunction
import it.evadid.vm.conversion.snapexpression.SnapMetaHeader
import it.evadid.workbook.interactions.programming.state.SnapStateMetaInformation
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.neutral.{NeutralFunctionKind, NeutralProgram, NeutralStatement}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.types.{BeDataType, StringLiteral}

/** Snap's scripts and blocks as a program with an entry function: the green flag script becomes `main`, which startup
  * calls last; each detached script an uncalled function `unused_code`, `unused_code_2`, …, so converting back keeps
  * the scripts apart.
  *
  * A project variable the scene's header marks `global` is the program's variable; without that mark (a variable made in
  * Snap), one that a custom block or a detached script uses is the program's variable and any other one is a local of
  * `main`. Project variables start with their saved value, unless the program sets them first: a program variable that
  * startup sets before anything can read it is declared by that assignment, a literal one where the program declares
  * its variables. A block's own inputs, script variables and counters hide project variables of their name.
  */
private[vm] object SnapProgramLayout {
  import SnapValueTypes.key

  /** A lowered custom block, with the names it owns (its inputs and script variables) by key and the lines of its
    * definition's comment.
    */
  final case class Definition(function: S.FunctionDef, own: Set[String], comments: Seq[NeutralStatement] = Nil)

  /** A lowered script: its commands, each after its block's comment lines, whether the green flag starts it, and the
    * lines of its hat's comment, which belong to the entry function.
    */
  final case class Script(statements: Seq[NeutralStatement], hasReceiveGo: Boolean, hatComments: Seq[NeutralStatement] = Nil)

  def apply(project: TurtleStitchProgramModel.Project, meta: SnapStateMetaInformation, definitions: Seq[Definition],
      scripts: Seq[Script]): NeutralProgram = {
    val functions = definitions.map(_.function)
    val (active, detached) = scripts.partition(_.hasReceiveGo)
    // Startup's commands without their comments, which stay before their command wherever it is placed.
    val (startup, commentsBefore) = withoutComments(active.flatMap(_.statements))
    def commented(statements: Seq[(NeutralStatement, Int)]) = statements.flatMap((statement, index) => commentsBefore.getOrElse(index, Nil) :+ statement)
    val unused = detached.map(_.statements).filter(_.nonEmpty).zipWithIndex.map { (body, index) =>
      S.FunctionDef(BeProgram.unusedCodeName(index + 1).universalInterpretation(), Nil, None, body, NeutralFunctionKind.Function)
    }
    // The exporter declares variables with defaults even when startup initializes them: the initial literal
    // assignments stay ahead of the definitions, as module variables do, and need no saved value.
    val initialCount = startup.takeWhile {
      case S.Assign(_, _, _: E.Literal, _) => true
      case _ => false
    }.size
    val initialized = startup.take(initialCount).collect { case assignment: S.Assign => key(assignment.name) }.toSet
    val types = SnapMetaHeader.typedVariables(meta)
    def typeOf(name: String) = types.getOrElse(name.trim, BeDataType.AnyType)
    val typeByKey = types.map((name, dataType) => key(name) -> dataType)
    def keyedType(name: String) = typeByKey.getOrElse(key(name), BeDataType.AnyType)
    val shared = definitions.flatMap(definition => SnapScopes.names(definition.function) -- definition.own --
      definition.function.parameters.map(parameter => key(parameter.name)) -- SnapScopes.counters(definition.function.body)).toSet ++
      unused.flatMap(SnapScopes.names) ++ SnapMetaHeader.globalVariables(project, meta).map(key)
    // A variable that only startup uses and that its first statement using it sets (an assignment that does not read
    // it, or a loop's counter) needs no saved value: the saved value would be assigned twice.
    def setFirst(name: String) = !shared(name) && startup.find(SnapScopes.mentions(_, name)).exists {
      case loop: S.For => key(loop.variable) == name && !SnapScopes.reads(loop.start, name) && !SnapScopes.reads(loop.endInclusive, name)
      case loop: S.ForEach => key(loop.variable) == name && !SnapScopes.reads(loop.collection, name)
      case S.Assign(target, _, value, _) => key(target) == name && !SnapScopes.mentions(value, name)
      case _ => false
    }
    // A program variable that startup sets before anything (a custom block called earlier included) can read it is
    // declared by that assignment. SnapWritingPatterns.ProgramVariablesStartWithValue mirrors this: it gives a value to
    // the program variables declared without one that this would not declare without one again.
    val userFunctions = (functions ++ unused).map(_.name).toSet
    def callsUserFunction(statement: NeutralStatement) = SnapScopes.calls(statement).exists(userFunctions)
    val globalSetters: Map[String, Int] = shared.flatMap { name =>
      val index = startup.indexWhere(SnapScopes.mentions(_, name))
      Option.when(index >= 0)(startup(index)).collect {
        case S.Assign(target, _, value, _) if key(target) == name && !SnapScopes.mentions(value, name) &&
            !startup.take(index).exists(callsUserFunction) => name -> index
      }
    }.toMap
    val hoisted = globalSetters.values.filter(index => startup(index) match {
      case S.Assign(_, _, _: E.Literal, _) => true
      case _ => false
    }).toSet
    def isList(variable: TurtleStitchProgramModel.Variable) = typeOf(variable.name).isInstanceOf[BeDataType.ListType]
    // Project variables start with their saved value; a list variable gets its list from the program.
    val saved = project.variables.filter { variable =>
      val name = key(variable.name)
      variable.name.trim.nonEmpty && !isList(variable) && !initialized(name) && !setFirst(name) && !globalSetters.contains(name)
    }.distinctBy(_.name).map { variable =>
      val literal = variable.value match {
        case Some(TurtleStitchProgramModel.BoolLiteral(value)) => if value then "True" else "False"
        case Some(TurtleStitchProgramModel.Literal(raw)) if raw.toDoubleOption.nonEmpty => raw
        case Some(TurtleStitchProgramModel.Literal(text)) => StringLiteral.quote(text)
        case None => SnapMetaHeader.defaultLiteral(typeOf(variable.name))
        case Some(other) => throw ProgrammingConversionException.unsupported(
          s"The saved value of Snap variable ${variable.name} (${other.getClass.getSimpleName}) has no Python form.")
      }
      S.Assign(variable.name, None, E.Literal(literal))
    }
    def isShared(statement: NeutralStatement) = statement match {
      case S.Assign(target, _, _, _) => shared(key(target))
      case _ => false
    }
    val (savedShared, savedLocal) = saved.toList.partition(isShared)
    // The program variables' leading literal assignments and those that declare them, in startup's order.
    val moduleVariables = commented(startup.zipWithIndex.filter((statement, index) => hoisted(index) || index < initialCount && isShared(statement)))
    val localValues = savedLocal ++ commented(startup.zipWithIndex.take(initialCount).filterNot((statement, _) => isShared(statement)))
    // Program variables without a value before the green flag (lists, computed values) are declared with their type.
    val valued = (savedShared ++ moduleVariables).collect { case S.Assign(target, _, _, _) => key(target) }.toSet
    val declarations = startup.flatMap(_.subtree.collect { case S.Assign(target, _, _, _) => target })
      .filter(target => shared(key(target)) && !valued(key(target))).distinctBy(key)
      .map(target => S.Declare(target, SnapValueTypes.neutral(typeOf(target)), None))
    val programVariables = SnapScopes.typed(savedShared ++ moduleVariables ++ declarations, _ => true, keyedType)
    val entryBody = localValues ++ commented(startup.zipWithIndex.drop(initialCount).filterNot((_, index) => hoisted(index))) ++
      commentsBefore.getOrElse(startup.size, Nil)
    // Functions use the program's variables; a block named main would be shadowed by the entry function, so such a
    // program keeps its green flag at startup.
    def withGlobals(function: S.FunctionDef, own: Set[String]) = {
      val globals = (SnapScopes.names(function) -- own -- function.parameters.map(parameter => key(parameter.name))).filter(shared).toSeq.sorted
      function.copy(body = (if globals.isEmpty then Nil else Seq(S.Global(originalNames(function, globals)))) ++ function.body)
    }
    val ownMain = functions.exists(function => EntryFunction.isMainName(BeEntityName.fromUniversalNameInParts(function.name)))
    val entryStatements = SnapScopes.typed(entryBody, name => !shared(name), keyedType)
    val entry =
      if entryBody.isEmpty then Nil
      else if ownMain then entryStatements
      else {
        val main = withGlobals(S.FunctionDef("main", Nil, None, entryStatements, NeutralFunctionKind.Function), Set.empty)
        active.flatMap(_.hatComments) ++ Seq(main, S.Evaluate(E.Call(Seq("main"), Nil)))
      }
    NeutralProgram(programVariables ++ definitions.flatMap(definition => definition.comments :+ withGlobals(definition.function, definition.own)) ++
      unused.map(function => withGlobals(function.copy(body = SnapScopes.typed(function.body, _ => false, keyedType)), Set.empty)) ++ entry)
  }

  /** `statements` without their comment statements, and the comments before each command by its index among them
    * (those after the last one by the number of commands).
    */
  private def withoutComments(statements: Seq[NeutralStatement]): (Seq[NeutralStatement], Map[Int, Seq[NeutralStatement]]) = {
    val (commands, before, pending) = statements.foldLeft((Vector.empty[NeutralStatement], Map.empty[Int, Seq[NeutralStatement]], Vector.empty[NeutralStatement])) {
      case ((commands, before, pending), comment: S.Comment) => (commands, before, pending :+ comment)
      case ((commands, before, pending), command) =>
        (commands :+ command, if pending.isEmpty then before else before + (commands.size -> pending), Vector.empty)
    }
    (commands, if pending.isEmpty then before else before + (commands.size -> pending))
  }

  /** The names (as written) of the variables with these keys that `function` uses. */
  private def originalNames(function: S.FunctionDef, keys: Seq[String]): Seq[String] = {
    val written = function.subtree.collect {
      case S.Assign(name, _, _, _) => name
      case E.Name(name) => name
      case loop: S.For => loop.variable
      case loop: S.ForEach => loop.variable
    }.distinctBy(key).map(name => key(name) -> name).toMap
    keys.flatMap(written.get)
  }
}

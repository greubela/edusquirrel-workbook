package it.evadid.vm.conversion.pythonexpression

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.BeProgram
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.parsed.SymbolTable
import it.evadid.vm.conversion.dependencies.{KnownDependencies, ProgrammingEnvironment}
import it.evadid.vm.parsing.source.{PythonSourceStructured, PythonSyntax, SyntaxFailure}
import it.evadid.vm.conversion.parsed.{ParsedExpression, ParsedFunctionKind, ParsedParameter, ParsedProgram, ParsedProgramBuilder, ParsedStatement, ParsedType}
import it.evadid.vm.parsing.source.SourceLiterals
import it.evadid.vm.conversion.parsed.ParsedExpression as E
import it.evadid.vm.conversion.parsed.ParsedStatement as S
import it.evadid.vm.parsing.generic.abstractions.GenericAST
import it.evadid.vm.parsing.python.clean.model.PyAST.*
import it.evadid.vm.parsing.python.clean.model.PythonType
import it.evadid.vm.parsing.python.clean.model.PythonType.*

/** Python front end: fastparse syntax tree → [[ParsedProgram]] → shared expression tree.
  *
  * A `def main(): …` entry point called at the end is the main sequence, see [[PythonEntryPoint]].
  */
object PythonToExpression {
  /** The definitions the builder bound, for analyses that need them. */
  final case class Details(definedClasses: List[BeDefineClass], definedFunctions: List[BeDefineFunction],
      definedVariables: List[BeDefineVariable], currentlyKnownStructures: SymbolTable.CurrentlyKnownStructures, codeExpression: BeSequence,
      sourceFunctions: Map[it.evadid.vm.parsing.source.SourceSpan, BeDefineFunction],
      sourceOrigins: Map[it.evadid.vm.parsing.source.SourceIdentity[it.evadid.vm.code.abstractions.BeExpression], it.evadid.vm.parsing.source.SourceSpan])

  /** The language-neutral program of the step-2 syntax tree; an unreadable source stays one unparsable statement. */
  def neutral(structured: PythonSourceStructured, syntax: Either[SyntaxFailure, PythonSyntax]): ParsedProgram =
    syntax.fold(failure => ParsedProgram(Seq(S.Unsupported(structured.source.trim, failure.message, true,
      Some(it.evadid.vm.parsing.source.SourceLines(structured.source).span(failure.offset,
        (failure.offset + 1).min(structured.source.length)))))), tree => withVisibility(new PythonAstToParsed(tree).apply()))

  /** Python spells a class member's visibility in its name: `__name` is private and `_name` protected; dunder names such as
    * `__init__` are names. The program holds the member's name without the prefix ([[BeVisibility]]).
    */
  def memberVisibility(name: String): Option[(String, BeVisibility)] =
    if name.startsWith("__") && !name.endsWith("__") && name.length > 2 then Some(name.drop(2) -> BeVisibility.Private)
    else if name.startsWith("_") && !name.startsWith("__") && name.length > 1 then Some(name.drop(1) -> BeVisibility.Protected)
    else None

  /** The program with its classes' prefixed members renamed to their visibility; other names stay as written. */
  private def withVisibility(program: ParsedProgram): ParsedProgram = {
    val members = program.statements.collect { case owner: S.ClassDef => owner.fields.map(_.name) ++ owner.methods.map(_.name) }.flatten.toSet
    program.withMembers { case name if members(name) && memberVisibility(name).nonEmpty => memberVisibility(name).get }
  }

  /** Step 3 for Python ([[it.evadid.vm.parsing.source.SourceParsing]]): the program of the step-2 syntax tree, binding
    * library calls to the libraries `environment` provides. An unreadable source stays one unparsable statement.
    */
  def convert(neutral: ParsedProgram, environment: ProgrammingEnvironment): (BeProgram, Details) = {
    val built = ParsedProgramBuilder(Python, environment).build(neutral)
    val start = it.evadid.vm.conversion.printing.EntryFunction.withoutEmpty(BeStartProgram(built.expression))
    val live = start.subtree.collect { case function: BeDefineFunction =>
      it.evadid.vm.parsing.source.SourceIdentity(function) }.toSet
    (BeProgram(start), Details(built.context.definedClasses, built.context.definedFunctions, built.context.definedVariables,
      built.context.structures, start.startSequence.getOrElse(built.expression),
      built.sourceFunctions.filter((_, definition) => live(it.evadid.vm.parsing.source.SourceIdentity(definition))), built.sourceOrigins))
  }

 }

private final class PythonAstToParsed(syntax: PythonSyntax) {
  /** Functions the program defines, which shadow built-ins such as `pow`. */
  private lazy val definedFunctions: Set[String] = syntax.program.traversePreOrderWithListener {
    case function: PyFunctionDef => Some(function.name)
    case _ => None
  }.flatten
  private def origin(node: it.evadid.vm.parsing.python.clean.model.PyAST) = syntax.sourceMap.rangeOf(node)
  /** The source of `span`, kept for a construct without a shared form ([[SourceText.relative]]). */
  private def text(span: it.evadid.vm.parsing.source.SourceSpan): String =
    it.evadid.vm.parsing.source.SourceText.relative(syntax.structured.source, span)

  /** Definitions inside a function or method: Python's closures, which have no shared form. A definition in a block
    * at module level (`if`, `for`) is a module function, as Python has no block scope.
    */
  private lazy val nestedInFunction: Set[it.evadid.vm.parsing.source.SourceIdentity[it.evadid.vm.parsing.python.clean.model.PyAST]] = {
    def inside(node: it.evadid.vm.parsing.python.clean.model.PyAST, inFunction: Boolean): Seq[it.evadid.vm.parsing.python.clean.model.PyAST] = node match {
      case definition @ (_: PyFunctionDef | _: PyClassDef) =>
        (if inFunction then Seq(definition) else Nil) ++
          definition.getChildren().collect { case child: it.evadid.vm.parsing.python.clean.model.PyAST => child }.flatMap(inside(_, inFunction = definition.isInstanceOf[PyFunctionDef] || inFunction))
      case other => other.getChildren().collect { case child: it.evadid.vm.parsing.python.clean.model.PyAST => child }.flatMap(inside(_, inFunction))
    }
    inside(syntax.program, inFunction = false).map(it.evadid.vm.parsing.source.SourceIdentity(_)).toSet
  }
  private def isTopLevel(statement: PyStatement): Boolean = !nestedInFunction(it.evadid.vm.parsing.source.SourceIdentity(statement))

  /** Python's built-in functions, which only the shared ones of their arity translate. */
  private val builtins: Set[String] = Set("abs", "aiter", "all", "anext", "any", "ascii", "bin", "bool", "breakpoint", "bytearray", "bytes",
    "callable", "chr", "classmethod", "compile", "complex", "delattr", "dict", "dir", "divmod", "enumerate", "eval", "exec", "filter",
    "float", "format", "frozenset", "getattr", "globals", "hasattr", "hash", "help", "hex", "id", "input", "int", "isinstance",
    "issubclass", "iter", "len", "list", "locals", "map", "max", "memoryview", "min", "next", "object", "oct", "open", "ord", "pow",
    "print", "property", "range", "repr", "reversed", "round", "set", "setattr", "slice", "sorted", "staticmethod", "str", "sum",
    "super", "tuple", "type", "vars", "zip")
  private val sharedBuiltins: Map[String, Int] = Map("str" -> 1, "int" -> 1, "float" -> 1, "bool" -> 1, "abs" -> 1, "max" -> 2, "min" -> 2, "len" -> 1)
  /** Standard modules; only the functions read before have a shared form. */
  private val standardModules: Set[String] = Set("math", "random", "sys", "os", "time", "string", "itertools", "functools", "collections",
    "statistics", "datetime", "json", "re", "copy", "operator", "typing")

  /** Why a call of `path` with `arity` arguments has no shared form, if it is one of Python's own functions. */
  private def unsharedCall(path: Seq[String], arity: Int): Option[String] = path match {
    case Seq("print") => None
    case Seq(name) if builtins(name) && !definedFunctions(name) && !sharedBuiltins.get(name).contains(arity) =>
      Some(s"The built-in function $name with $arity argument${if arity == 1 then "" else "s"} has no shared form.")
    case Seq(module, name) if standardModules(module) => Some(s"$module.$name has no shared form.")
    case _ => None
  }

  def apply(): ParsedProgram = {
    val statements = syntax.program.statements.map(_.statement).flatMap(withoutMainGuard)
    given ProgramNames = ProgramNames(statements.flatMap(usedNames).toSet, assignedNames(statements),
      statements.collect { case definition: PyClassDef => definition.name }.toSet)
    ParsedProgram(withClassInitializers(this.statements(statements)))
  }

  /** Assignments `Owner.name = value` right after `class Owner`, to class attributes declared without a value, are
    * their initializers, as the printer writes values that call the class's methods (Java runs them in field order,
    * after all methods exist).
    */
  private def withClassInitializers(statements: Seq[ParsedStatement]): Seq[ParsedStatement] = statements match {
    case (owner: S.ClassDef) +: rest =>
      def open(field: S.Field) = field.isStatic && field.initial.isEmpty
      val (values, after) = rest.foldLeft((Vector.empty[(String, ParsedExpression)], Vector.empty[ParsedStatement])) {
        case ((values, Seq()), S.AssignMember(E.Name(name), member, value)) if name == owner.name &&
            !values.exists(_._1 == member) && owner.fields.exists(field => field.name == member && open(field)) =>
          (values :+ (member -> value), Vector.empty)
        case ((values, after), statement) => (values, after :+ statement)
      }
      val initialized = values.toMap
      owner.copy(fields = owner.fields.map(field => initialized.get(field.name).filter(_ => open(field))
        .fold(field)(value => field.copy(initial = Some(value))))) +: withClassInitializers(after)
    case statement +: rest => statement +: withClassInitializers(rest)
    case _ => Nil
  }

  /** `if __name__ == "__main__":` holds whenever the program runs, so its body runs as module
    * statements; a final `main()` in it is then the usual entry point ([[PythonEntryPoint]]).
    */
  private def withoutMainGuard(statement: PyStatement): Seq[PyStatement] = statement match {
    case PyIfStatement(PyOperationBinary(PyTarget("__name__", Nil, None, _), "==", PythonLiteral(raw, PYTHON_STRING)), thenBlock, elseBlock)
        if Set("\"__main__\"", "'__main__'")(raw) && elseBlock.statements.isEmpty => thenBlock.statements
    case other => Seq(other)
  }

  /** Imports that only resolve annotations emitted by the Python printer. */
  private def isBridgeImport(statement: PythonImportStatement): Boolean = statement match {
    case PyImportFromStatement("typing", targets, false) => targets.forall(target => Set("Any", "ClassVar")(target.identifier))
    case PyImportFromStatement("datetime", List(PyTarget("date", Nil, None, _)), false) => true
    case _ => false
  }

  private def statements(values: Seq[PyStatement])(using ProgramNames): Seq[ParsedStatement] = values.flatMap(statement)

  /** A statement without a shared form keeps its source, as written, in its place. */
  private def statement(value: PyStatement)(using ProgramNames): Seq[ParsedStatement] =
    statementValue(value).map {
      case function: S.FunctionDef => function.copy(origin = origin(value))
      // An unreadable line keeps its text as read, indentation beyond its block's included.
      case unsupported: S.Unsupported if value.isInstanceOf[PyUnparsableStatement] => unsupported.copy(origin = unsupported.origin.orElse(origin(value)))
      case unsupported: S.Unsupported => origin(value).fold(unsupported)(span =>
        unsupported.copy(source = text(span), origin = unsupported.origin.orElse(Some(span))))
      case other => other
    }

  /** Why a statement has no shared form, in the words of Python's syntax. */
  private def unsupportedStatement(value: PyStatement): String = value match {
    case _: PyWhileStatement => "while ... else is not supported."
    case other => other.getClass.getSimpleName.stripPrefix("Py").stripSuffix("$").stripSuffix("Statement") match {
      case "Break" => "break is not supported."
      case "Continue" => "continue is not supported."
      case "Raise" => "raise is not supported."
      case "Global" | "Nonlocal" => "nonlocal is not supported."
      case "Del" => "del statements are not supported."
      case "Assert" => "assert statements are not supported."
      case _ => "This Python statement is not supported."
    }
  }

  private def statementValue(value: PyStatement)(using ProgramNames): Seq[ParsedStatement] = value match {
    case PyEmptyStatement => Nil
    case PyPassStatement => Seq(S.Pass)
    case PyCommentStatement(text) => Seq(S.Comment(text))
    case PyUnparsableStatement(source) if source.trim.startsWith("global ") => Seq(S.Global(globalNames(source)))
    case PyUnparsableStatement(source) => Seq(S.Unsupported(source.stripTrailing, unreadable(source.trim), unparsable = true))
    case PyUnsupportedStatement(source, reason) => Seq(S.Unsupported(source, reason, unparsable = false))
    case statement: PythonImportStatement if isBridgeImport(statement) => Nil
    case PyPlainImportStatement(module) if KnownDependencies.providedByPythonModule(module).nonEmpty => Nil
    case PyImportFromStatement(module, _, _) if KnownDependencies.providedByPythonModule(module).nonEmpty => Nil
    case other: PythonImportStatement => Seq(S.Unsupported(s"import ${other.name}", "Imports are not supported", unparsable = false))
    case PyReturnStatement(expression) => Seq(S.Return(expression.map(this.expression)))
    case PyIfStatement(condition, thenBlock, elseBlock) =>
      Seq(S.If(expression(condition), block(thenBlock), block(elseBlock)))
    case PyWhileStatement(condition, body, None) => Seq(S.While(expression(condition), block(body)))
    case loop: PyForStatement => forLoop(loop)
    case _: PyFunctionDef | _: PyClassDef if !isTopLevel(value) =>
      Seq(S.Unsupported("", "Functions and classes defined inside a function or block are not supported.", unparsable = false))
    case definition: PyFunctionDef =>
      if definition.decorators.nonEmpty || definition.isAsync then Seq(S.Unsupported(definition.source, "Decorators are not supported outside classes", unparsable = false, role = it.evadid.vm.code.errors.BeSourcePlaceholder.Role.MemberDeclaration))
      else if hasDefaultValues(definition) then Seq(defaultValuesUnsupported(definition))
      else {
        val parsedParameters = parameters(definition.parameters)
        Seq(S.FunctionDef(definition.name, parsedParameters, definition.returnType.map(parsedType),
          hiddenModuleVariable(definition, parsedParameters).toSeq ++ block(definition.block), ParsedFunctionKind.Function))
      }
    case definition: PyClassDef => docstring(definition.block.statements) ++ Seq(classDef(definition))
    case statement: PyTryStatement => Seq(S.Unsupported(statement.source, "try/except statements are currently unsupported", unparsable = false))
    case PySimpleAssignment(_, Some(value)) if turtleObject(value).nonEmpty => Seq(turtleObjectUnsupported(value))
    case value: PyExpression if turtleObject(value).nonEmpty => Seq(turtleObjectUnsupported(value))
    case PySimpleAssignment(target, Some(value)) => Seq(assign(target, expression(value)))
    case PySimpleAssignment(target, None) if target.locationString.isEmpty =>
      Seq(S.Declare(target.identifier, target.typeHint.map(parsedType).getOrElse(ParsedType.AnyValue)))
    case PyAugAssignment(target, operator, value) =>
      Seq(assign(target.copy(typeHint = None), E.Binary(operator.stripSuffix("="), targetExpression(target), expression(value))))
    // A text alone, such as a docstring, documents the code; Java has no such statement, so it is a comment.
    case PythonLiteral(raw, PYTHON_STRING) => comments(raw)
    case expression @ (_: PyFunctionCall | _: PyCallExpression) => Seq(S.Evaluate(this.expression(expression)))
    case PyUnsupportedExpression(_, reason) => Seq(S.Unsupported("", reason, unparsable = false))
    case _: PyExpression => Seq(S.Unsupported("", "A value that is not used has no shared form; only calls stand alone.", unparsable = false))
    case other => Seq(S.Unsupported("", unsupportedStatement(other), unparsable = false))
  }

  /** The lines of a text alone in its own statement, as comments. */
  private def comments(raw: String): Seq[ParsedStatement] =
    SourceLiterals.python(raw).fold(Seq.empty[ParsedStatement])(value =>
      value.linesIterator.map(_.trim).toSeq.dropWhile(_.isEmpty).reverse.dropWhile(_.isEmpty).reverse.map(S.Comment(_)))

  /** A class's docstring, its first statement, as comments before it. */
  private def docstring(members: Seq[PyStatement]): Seq[ParsedStatement] =
    members.filterNot(member => member == PyEmptyStatement || member.isInstanceOf[PyCommentStatement]).headOption match {
      case Some(PythonLiteral(raw, PYTHON_STRING)) => comments(raw)
      case _ => Nil
    }

  private def unreadable(source: String): String =
    Seq("if" -> "If statements must end with ':'", "while" -> "While statements must end with ':'", "for" -> "For statements must use range(...)",
        "else" -> "Else statements must end with ':'")
      .collectFirst { case (keyword, message) if source == keyword || source.startsWith(keyword + " ") || source.startsWith(keyword + "(") => message }
      .getOrElse("Python source cannot be read")

  private def block(value: PyExecutionBlock)(using ProgramNames): Seq[ParsedStatement] = statements(value.statements)

  private def targetExpression(target: PyTarget): ParsedExpression =
    if target.locationString.isEmpty then path(Seq(target.identifier))
    else E.Member(path(target.locationString), target.identifier)

  private def path(names: Seq[String]): ParsedExpression =
    names.tail.foldLeft[ParsedExpression](if names.head == "self" then E.Self else E.Name(names.head))(E.Member(_, _))

  private def assign(target: PyTarget, value: ParsedExpression): ParsedStatement =
    if target.sliceExpr.nonEmpty then {
      val list = targetExpression(target.copy(sliceExpr = None, typeHint = None))
      S.AssignIndex(list, fromEnd(E.Index(list, expression(target.sliceExpr.get))).index, value)
    }
    else if target.locationString.isEmpty then S.Assign(target.identifier, target.typeHint.map(parsedType), value)
    else S.AssignMember(path(target.locationString), target.identifier, value)

  /** Python counts a negative index from the end: `xs[-1]` is `xs[len(xs) - 1]`, the form the shared lists, Java
    * and Snap share. A computed negative index keeps the shared meaning, as does one on a receiver that would have to
    * be computed twice.
    */
  private def fromEnd(index: E.Index): E.Index = {
    def repeatable(value: ParsedExpression): Boolean = value match {
      case E.Name(_) | E.Self => true
      case E.Member(receiver, _) => repeatable(receiver)
      case _ => false
    }
    E.wholeNumber(index.index) match {
      case Some(position) if position < 0 && repeatable(index.receiver) =>
        index.copy(index = E.Binary("-", E.Call(Seq("len"), Seq(index.receiver)), E.Literal((-position).toString)))
      case _ => index
    }
  }

  private def parameters(values: Seq[PyAssignment]): Seq[ParsedParameter] = values.collect {
    case PySimpleAssignment(target, _) => ParsedParameter(target.identifier, target.typeHint.map(parsedType))
  }

  /** Java and Snap have no default parameter values, so dropping them would change calls that omit them. */
  private def hasDefaultValues(definition: PyFunctionDef): Boolean =
    definition.parameters.exists { case PySimpleAssignment(_, Some(_)) => true; case _ => false }

  private def defaultValuesUnsupported(definition: PyFunctionDef): ParsedStatement =
    S.Unsupported(s"def ${definition.name}(", s"Default parameter values in ${definition.name} are not supported; pass every value in the call", unparsable = false,
      role = it.evadid.vm.code.errors.BeSourcePlaceholder.Role.MemberDeclaration)

  /** `turtle.Turtle()` and `turtle.Screen()` create objects the shared turtle commands cannot address. */
  private def turtleObject(value: PyExpression)(using program: ProgramNames): Option[String] = {
    val callee = value match {
      case PyFunctionCall(target, _) => Some(target.locationString :+ target.identifier)
      case PyCallExpression(target, _) => names(target)
      case _ => None
    }
    callee.filter {
      case Seq("turtle", "Turtle" | "Screen") => true
      case Seq(name @ ("Turtle" | "Screen")) => !program.classes(name)
      case _ => false
    }.map(_.mkString("."))
  }

  private def turtleObjectUnsupported(value: PyExpression)(using ProgramNames): ParsedStatement = {
    val callee = value match {
      case PyFunctionCall(target, _) => target
      case PyCallExpression(target, _) => target
      case _ => value
    }
    S.Unsupported(s"${turtleObject(value).get}(",
      "Turtle objects are not supported; use import turtle and call turtle.forward(...) and the other commands directly",
      unparsable = false, origin = origin(callee))
  }

  /** Names the program reads outside the `for` loops that count with them. A loop counter outside this
    * set is read at most inside its own loops, so a loop whose body does not read it can be a fixed
    * repetition even though Python keeps the counter after it.
    */
  private final case class ProgramNames(names: Set[String], moduleAssigned: Set[String] = Set.empty, classes: Set[String] = Set.empty)

  private def counterName(loop: PyForStatement): Option[String] = loop.elementExpression match {
    case PyTarget(name, Nil, None, _) => Some(name)
    case _ => None
  }

  private def usedNames(node: GenericAST): Set[String] = node match {
    case loop: PyForStatement => loop.getChildren().filterNot(_ eq loop.elementExpression).flatMap(usedNames).toSet -- counterName(loop)
    case target: PyTarget => target.getChildren().flatMap(usedNames).toSet + target.locationString.headOption.getOrElse(target.identifier)
    case other => other.getChildren().flatMap(usedNames).toSet
  }

  /** Names assigned or declared by statements, including in nested blocks but not in nested definitions. */
  private def assignedNames(values: Seq[PyStatement]): Set[String] = values.flatMap {
    case PySimpleAssignment(PyTarget(name, Nil, None, _), _) => Set(name)
    case PyAugAssignment(PyTarget(name, Nil, None, _), _, _) => Set(name)
    case loop: PyForStatement => Set(loop.elementExpression).collect { case PyTarget(name, Nil, None, _) => name } ++ assignedNames(loop.bodyBlock.statements)
    case PyIfStatement(_, thenBlock, elseBlock) => assignedNames(thenBlock.statements) ++ assignedNames(elseBlock.statements)
    case PyWhileStatement(_, body, _) => assignedNames(body.statements)
    case _ => Set.empty
  }.toSet

  private def globalNames(source: String): Seq[String] = source.trim.stripPrefix("global").split(",").map(_.trim).filter(_.nonEmpty).toSeq

  private def declaredGlobals(values: Seq[PyStatement]): Set[String] = values.flatMap {
    case PyUnparsableStatement(source) if source.trim.startsWith("global ") => globalNames(source)
    case loop: PyForStatement => declaredGlobals(loop.bodyBlock.statements)
    case PyIfStatement(_, thenBlock, elseBlock) => declaredGlobals(thenBlock.statements) ++ declaredGlobals(elseBlock.statements)
    case PyWhileStatement(_, body, _) => declaredGlobals(body.statements)
    case _ => Nil
  }.toSet

  /** In the shared tree a function assigns module variables, as in Java and Snap. A Python function
    * that assigns a module variable's name without `global` has a local of the same name instead,
    * which the tree cannot hold apart, so it is reported rather than converted differently.
    */
  private def hiddenModuleVariable(definition: PyFunctionDef, parameters: Seq[ParsedParameter])(using names: ProgramNames): Option[ParsedStatement] = {
    val statements = definition.block.statements
    val hidden = (assignedNames(statements) -- declaredGlobals(statements) -- parameters.map(_.name)).intersect(names.moduleAssigned)
    hidden.toSeq.sorted.headOption.map(name => S.Unsupported(s"def ${definition.name}(",
      s"In ${definition.name}, assigning $name makes it a local variable that hides the module variable $name. " +
        s"Declare global $name to change the module variable, or rename the local variable", unparsable = false, origin = origin(definition),
      role = it.evadid.vm.code.errors.BeSourcePlaceholder.Role.MemberDeclaration))
  }

  /** `for counter in range(…)` with whole-number steps, see [[ParsedStatement.countingLoop]]. */
  private def forLoop(loop: PyForStatement)(using used: ProgramNames): Seq[ParsedStatement] = (loop.elementExpression, loop.inExpression) match {
    case _ if loop.elseBlock.nonEmpty || loop.isAsync => Seq(S.Unsupported("for ... else", "for/else and async for are not supported", unparsable = false))
    case (PyTarget(name, Nil, None, _), PyFunctionCall(PyTarget("range", Nil, None, _), arguments)) if arguments.size >= 1 && arguments.size <= 3 =>
      val (start, stop) = if arguments.size == 1 then (E.Literal("0"), expression(arguments.head)) else (expression(arguments.head), expression(arguments(1)))
      val body = block(loop.bodyBlock)
      // range(...) is evaluated once in Python, while the counting loops of Java compare against the bound on each pass.
      val changedBound = arguments.flatMap(usedNames).distinct.sorted.find(assigns(loop.bodyBlock, _))
      val counterObserved = used.names(name) || usedNames(loop.bodyBlock)(name)
      arguments.lift(2).fold(Some(1))(step => E.wholeNumber(expression(step))) match {
        // Python rebinding its counter never changes how often range(...) iterates. Only a translation that keeps the
        // counter (an observed one) would; an unobserved counter, e.g. `_` reused by nested loops, becomes a repeat.
        case _ if counterObserved && assigns(loop.bodyBlock, name) =>
          Seq(S.Unsupported(s"for $name in range(...)", s"Assigning the loop counter $name inside its loop is not supported", unparsable = false))
        case _ if changedBound.nonEmpty =>
          Seq(S.Unsupported(s"for $name in range(", s"Assigning ${changedBound.get} inside the loop that uses it in range(...) is not supported; " +
            "store the bound in another variable before the loop", unparsable = false))
        case Some(step) if step != 0 =>
          S.countingLoop(name, start, stop, step, body, counterObserved = counterObserved)
        case _ => Seq(S.Unsupported("for ... in range(...)", "The step of range(...) must be a nonzero whole number", unparsable = false))
      }
    // Any other iterable is a loop over a list's items; the builder rejects what is not a list.
    case (PyTarget(name, Nil, None, _), iterable) => Seq(S.ForEach(name, expression(iterable), block(loop.bodyBlock)))
    case _ => Seq(S.Unsupported("for ...", "For statements must use range(...) or loop over a list", unparsable = false))
  }

  /** Whether `node` rebinds `name`; assigning one of its items (`liste[i] = …`) does not. */
  private def assigns(node: GenericAST, name: String): Boolean = node match {
    case PySimpleAssignment(PyTarget(`name`, Nil, None, _), _) => true
    case PyAugAssignment(PyTarget(`name`, Nil, None, _), _, _) => true
    case loop: PyForStatement if loop.elementExpression == PyTarget(name) => true
    case other => other.getChildren().exists(assigns(_, name))
  }

  // Classes: inheritance, decorators other than @staticmethod and other class-body statements are unsupported.

  private def classDef(definition: PyClassDef)(using ProgramNames): ParsedStatement = {
    def unsupported(reason: String) = S.Unsupported(definition.source, reason, unparsable = false, role = it.evadid.vm.code.errors.BeSourcePlaceholder.Role.TypeDeclaration)
    val members = definition.block.statements.filter {
      case PyEmptyStatement | PyPassStatement | _: PyCommentStatement | PythonLiteral(_, PYTHON_STRING) => false
      case _ => true
    }
    def special(method: PyFunctionDef) = method.name.startsWith("__") && method.name.endsWith("__") && method.name != "__init__"
    val methods = members.collect { case method: PyFunctionDef => method }
    val classFields = members.collect { case assignment: PySimpleAssignment if assignment.target.locationString.isEmpty => assignment }
    if definition.parameters.nonEmpty then unsupported("Inheritance")
    else if members.size != methods.size + classFields.size || methods.exists(method => method.decorators.exists(_ != "staticmethod") || method.isAsync) then
      unsupported(members.collectFirst { case PyUnsupportedStatement(_, reason) => reason }.getOrElse("Class-body statements or decorators"))
    else if methods.exists(special) then unsupported(s"The special method ${methods.find(special).get.name} is not supported.")
    else if methods.exists(hasDefaultValues) then defaultValuesUnsupported(methods.find(hasDefaultValues).get)
    else if methods.exists(lacksSelf) then
      unsupported(s"Method '${definition.name}.${methods.find(lacksSelf).get.name}' requires an explicit self parameter.")
    else {
      val parsedMethods = methods.map { method =>
        val kind = if method.decorators.contains("staticmethod") then ParsedFunctionKind.StaticMethod
          else if method.name == "__init__" then ParsedFunctionKind.Constructor else ParsedFunctionKind.Method
        val all = parameters(method.parameters)
        val explicit = if kind == ParsedFunctionKind.StaticMethod then all else all.tail
        S.FunctionDef(method.name, explicit, method.returnType.map(parsedType), block(method.block), kind, origin(method))
      }
      val instanceFields = methods.zip(parsedMethods).flatMap { (method, parsed) => selfAssignments(method.block.statements).map { assignment =>
        S.Field(assignment.target.identifier, assignment.target.typeHint.map(parsedType), None,
          assignment.value.map(value => expression(value) -> parsed.parameters))
      } }
      // A class attribute is the class's own (static) variable, read as `Owner.name`, when it is annotated `ClassVar[T]`
      // or the program uses it as `Owner.name` and no method uses it through `self`; otherwise it is an instance field's
      // default.
      def usedThroughSelf(name: String) = s"""\\bself\\s*\\.\\s*${java.util.regex.Pattern.quote(name)}\\b""".r.findFirstIn(definition.source).nonEmpty
      def usedThroughClass(name: String) = s"""\\b${java.util.regex.Pattern.quote(definition.name)}\\s*\\.\\s*${java.util.regex.Pattern.quote(name)}\\b"""
        .r.findFirstIn(syntax.structured.source).nonEmpty
      // In the class body an earlier class attribute is read by its plain name, as the class does not exist yet.
      val defaults = classFields.foldLeft(Vector.empty[S.Field]) { (done, field) =>
        val earlier = done.filter(_.isStatic).map(_.name).toSet
        val value = field.value.map(expression).map(E.renamed(_) { case name if earlier(name) => E.Member(E.Name(definition.name), name) })
        val isStatic = field.target.typeHint.exists(_.isInstanceOf[PYTHON_CLASS_VAR[?]]) ||
          usedThroughClass(field.target.identifier) && !usedThroughSelf(field.target.identifier)
        done :+ S.Field(field.target.identifier, field.target.typeHint.map(parsedType), value, isStatic = isStatic)
      }
      S.ClassDef(definition.name, defaults ++ instanceFields, parsedMethods, definition.source)
    }
  }

  /** A method that is not static and has no `self` parameter, which Python passes the object to. */
  private def lacksSelf(method: PyFunctionDef): Boolean =
    !method.decorators.contains("staticmethod") && !parameters(method.parameters).headOption.exists(_.name == "self")

  private def selfAssignments(values: Seq[PyStatement]): Seq[PySimpleAssignment] = values.flatMap {
    case assignment @ PySimpleAssignment(PyTarget(_, List("self"), None, _), _) => Seq(assignment)
    case PyIfStatement(_, thenBlock, elseBlock) => selfAssignments(thenBlock.statements) ++ selfAssignments(elseBlock.statements)
    case PyWhileStatement(_, body, _) => selfAssignments(body.statements)
    case loop: PyForStatement => selfAssignments(loop.bodyBlock.statements)
    case _ => Nil
  }

  // Expressions

  /** An expression without a shared form keeps its source, as written; one of a part keeps that part's. */
  private def expression(value: PyExpression): ParsedExpression = expressionValue(value) match {
    case unsupported: E.Unsupported if unsupported.origin.isEmpty =>
      origin(value).fold(unsupported)(span => unsupported.copy(source = text(span), origin = Some(span)))
    case index: E.Index => fromEnd(index.copy(origin = index.origin.orElse(origin(value))))
    case other => other
  }

  private def expressionValue(value: PyExpression): ParsedExpression = value match {
    case PythonLiteral(_, PYTHON_NONE) => E.NoneValue
    case PythonLiteral(raw, _: PYTHON_SET[?]) => E.Unsupported(raw, reason = "Sets are not supported.")
    case PythonLiteral(raw, _: PYTHON_DICT[?, ?]) => E.Unsupported(raw, reason = "Dictionaries are not supported.")
    case PythonLiteral(raw, _: (PYTHON_LIST[?] | PYTHON_ARRAY[?])) => E.Unsupported(raw, reason = "Tuples are not supported.")
    case PythonLiteral(raw, PYTHON_STRING) => SourceLiterals.python(raw).fold[ParsedExpression](
      E.Unsupported("", reason = "This text literal is not supported."))(text => E.Literal(SourceLiterals.quoted(text)))
    case PythonLiteral(raw, PYTHON_BOOL) => E.Literal(raw)
    case PythonLiteral(raw, _) => E.Literal(SourceLiterals.number(raw).getOrElse(raw))
    case PyListDisplay(items) => E.ListOf(items.map(expression))
    // `[value] * length` repeats one item; longer lists repeated have no shared form.
    case PyOperationBinary(PyListDisplay(List(item)), "*", length) => E.ListFilled(expression(length), expression(item))
    case PyOperationBinary(length, "*", PyListDisplay(List(item))) => E.ListFilled(expression(length), expression(item))
    case target: PyTarget if target.sliceExpr.nonEmpty => E.Index(targetExpression(target.copy(sliceExpr = None)), expression(target.sliceExpr.get))
    // `math.pi` is the shared π.
    case constant if names(constant).contains(Seq("math", "pi")) => E.Call(Seq("pi"), Nil)
    case target: PyTarget => targetExpression(target)
    case PyOperationUnary(operator, operand) => E.Unary(operator, expression(operand))
    // Comparing with None is identity, Java's `== null`: `x == None` is `x is None`.
    case PyOperationBinary(left, operator @ ("==" | "!="), right) if Seq(left, right).exists {
        case PythonLiteral(_, PYTHON_NONE) => true
        case _ => false
      } => E.Binary(if operator == "==" then "is" else "is not", expression(left), expression(right))
    case PyOperationBinary(left, operator, right) => E.Binary(operator, expression(left), expression(right))
    case PyFunctionCall(target, arguments) => call(target.locationString :+ target.identifier, arguments)
    case PyCallExpression(callee, arguments) if arguments.exists(_.isInstanceOf[PyKeywordArgument]) =>
      names(callee).fold(E.Unsupported("", reason = "Calls of computed functions are not supported."))(call(_, arguments))
    case PyCallExpression(callee, arguments) =>
      names(callee) match {
        case Some(qualified) => call(qualified, arguments)
        case None => callee match {
          case PyAttributeAccess(receiver, name) => E.MethodCall(expression(receiver), name, arguments.map(expression))
          case _ => E.Unsupported("", reason = "Calls of computed functions are not supported.")
        }
      }
    case PyAttributeAccess(receiver, name) => E.Member(expression(receiver), name)
    case PyRawExpression(source) => E.Unsupported(source, reason = "This Python expression is not supported.")
    case PyUnsupportedExpression(source, reason) => E.Unsupported(source, reason = reason)
    case NamedExpression(_, _) => E.Unsupported("", reason = "Assignment expressions (:=) are not supported.")
    case PySubscript(receiver, List(index)) => E.Index(expression(receiver), expression(index))
    case PySubscript(_, _) => E.Unsupported("", reason = "Indexing with several values is not supported.")
    case _ => E.Unsupported("", reason = "This Python expression is not supported.")
  }

  /** A call of a dotted name. `print(..., file=sys.stderr)` prints to the error stream; other keyword
    * arguments have no shared meaning and stay explicit placeholders.
    */
  private def call(path: Seq[String], arguments: Seq[PyExpression]): ParsedExpression = {
    val (keywords, positional) = arguments.partitionMap {
      case PyKeywordArgument(name, value) => Left(name -> value)
      case value => Right(value)
    }
    keywords match {
      // `pow(a, b)` is `a ** b`; `math.sqrt` and `random.random` are the shared `sqrt` and `random`.
      case Seq() if path == Seq("ieee_divide") && positional.size == 2 && !definedFunctions("ieee_divide") &&
          syntax.structured.functions.exists(function => function.name == "ieee_divide" && function.owner.isEmpty &&
            syntax.structured.masked.substring(function.span.start, function.span.start + function.header.length).isBlank) =>
        E.Binary("quotient", expression(positional.head), expression(positional(1)))
      case Seq() if path == Seq("math", "fmod") && positional.size == 2 =>
        E.Binary("fmod", expression(positional.head), expression(positional(1)))
      case Seq() if (path == Seq("pow") && !definedFunctions("pow") || path == Seq("math", "pow")) && positional.size == 2 =>
        E.Binary("**", expression(positional.head), expression(positional(1)))
      case Seq() if path == Seq("math", "sqrt") || path == Seq("random", "random") || path == Seq("random", "randint") =>
        E.Call(path.tail, positional.map(expression))
      // The Python printer spells the shared rounding (halves up) as `math.floor(x + 0.5)`.
      case Seq() if path == Seq("math", "floor") && (positional match {
            case Seq(PyOperationBinary(_, "+", PythonLiteral(half, _))) => half.trim == "0.5"
            case _ => false
          }) =>
        val Seq(PyOperationBinary(value, _, _)) = positional: @unchecked
        E.Call(Seq("round_half_up"), Seq(expression(value)))
      case Seq() if unsharedCall(path, positional.size).nonEmpty => E.Unsupported("", reason = unsharedCall(path, positional.size).get)
      case Seq() => E.Call(path, positional.map(expression))
      case Seq(("file", stream)) if path == Seq("print") && names(stream).contains(Seq("sys", "stderr")) =>
        E.Call(Seq("print_to_err"), positional.map(expression))
      case _ => E.Unsupported("", reason = "Keyword arguments are not supported, except print(..., file=sys.stderr).")
    }
  }

  /** A dotted name such as `turtle.forward` or `self.walker.walk`. */
  private def names(value: PyExpression): Option[Seq[String]] = value match {
    case PyTarget(identifier, location, None, _) => Some(location :+ identifier)
    case PyAttributeAccess(receiver, name) => names(receiver).map(_ :+ name)
    case _ => None
  }

  private def parsedType(value: PythonType[?]): ParsedType = value match {
    case _: (PYTHON_INTEGER.type | PYTHON_INTEGER_HEX.type | PYTHON_INTEGER_OCT.type | PYTHON_INTEGER_BIN.type) => ParsedType.Integer
    case PYTHON_FLOAT => ParsedType.Numeric
    case PYTHON_BOOL => ParsedType.Boolean
    case PYTHON_STRING => ParsedType.Text
    case PYTHON_NONE => ParsedType.Unit
    case PYTHON_UNION_TYPE(a, b) => ParsedType.Union(Seq(parsedType(a), parsedType(b)))
    case PYTHON_LIST(element) => ParsedType.ListOf(parsedType(element))
    case PYTHON_CLASS_VAR(element) => parsedType(element)
    case named: PYTHON_UNPARSABLE_TYPE => named.str.toLowerCase match {
      case "number" | "double" => ParsedType.Numeric
      case "boolean" => ParsedType.Boolean
      case "string" => ParsedType.Text
      case "date" | "datetime" => ParsedType.Date
      case "void" | "unit" => ParsedType.Unit
      case "any" => ParsedType.AnyValue
      case _ => ParsedType.Named(named.str)
    }
    case _ => ParsedType.AnyValue
  }
}

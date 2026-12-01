package it.evadid.vm.pipeline.pythoncode

import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.pipeline.ast.Program
import it.evadid.vm.pipeline.neutral.{NeutralExpression, NeutralFunctionKind, NeutralOperator, NeutralParameter, NeutralProgram, NeutralStatement, NeutralType}
import it.evadid.vm.pipeline.neutral.NeutralExpression as E
import it.evadid.vm.pipeline.neutral.NeutralStatement as S
import it.evadid.vm.pipeline.pythoncode.PythonProgramFacts.*

/** Python's lowering: its syntax tree becomes the language-neutral [[NeutralProgram]]. Module code is global code;
  * `if __name__ == "__main__":` holds whenever the program runs, so its body runs as module statements. `source` is the
  * text the tree was read from; unsupported constructs and classes keep its (normalized) text. `libraryFunctions` are the
  * module-level functions among its verbatim library definitions ([[PythonLibraryCode]]).
  */
object PythonToNeutral {
  def apply(source: String, program: Program[PythonModule], libraryFunctions: Set[String]): NeutralProgram =
    new PythonToNeutral(source, program, libraryFunctions).program
}

private final class PythonToNeutral(source: String, pythonProgram: Program[PythonModule], libraryFunctions: Set[String]) {
  private val normalized = PythonSourceText(source)
  private def text(node: PythonAstElement): String = normalized.between(node.span)
  private def parsedType(hint: PythonTypeHint): NeutralType = PythonTypeLowering.lowered(hint)

  private lazy val programFunctions: Set[String] = pythonProgram.globalCode.flatMap(definedFunctions).toSet

  lazy val program: NeutralProgram = {
    val statements = pythonProgram.globalCode.flatMap(_.statements).flatMap(withoutMainGuard)
    given ProgramNames = ProgramNames(statements.flatMap(usedNames).toSet, assignedNames(statements),
      statements.collect { case definition: PythonClassDef => definition.name }.toSet)
    NeutralProgram(withClassInitializers(this.statements(statements)))
  }

  /** Assignments `Owner.name = value` right after `class Owner`, to class attributes declared without a value, are
    * their initializers, as the printer writes values that call the class's methods (Java runs them in field order,
    * after all methods exist).
    */
  private def withClassInitializers(statements: Seq[NeutralStatement]): Seq[NeutralStatement] = statements match {
    case (owner: S.ClassDef) +: rest =>
      def open(field: S.Field) = field.isStatic && field.initial.isEmpty
      val (values, after) = rest.foldLeft((Vector.empty[(String, NeutralExpression)], Vector.empty[NeutralStatement])) {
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

  /** `if __name__ == "__main__":` holds whenever the program runs, so its body runs as module statements; a final
    * `main()` in it is then the usual entry point.
    */
  private def withoutMainGuard(statement: PythonStatement): Seq[PythonStatement] = statement match {
    case PythonIf(_, PythonBinary(_, PythonName(_, "__name__"), PythonBinaryOperator.Equal, PythonLiteral(_, PythonLiteralKind.Text, raw)), thenBlock,
        elseBlock) if Set("\"__main__\"", "'__main__'")(raw) && elseBlock.forall(_.statements.isEmpty) => thenBlock.statements
    case other => Seq(other)
  }

  /** Imports that only resolve annotations emitted by the Python printer. */
  private def isBridgeImport(statement: PythonStatement): Boolean = statement match {
    case PythonImportFrom(_, "typing", names, false) => names.forall(name => Set("Any", "ClassVar")(name.split('.').last))
    case PythonImportFrom(_, "datetime", Vector("date"), false) => true
    case _ => false
  }

  private def statements(values: Seq[PythonStatement])(using ProgramNames): Seq[NeutralStatement] = values.flatMap(statement)

  private def statement(value: PythonStatement)(using ProgramNames): Seq[NeutralStatement] =
    statementValue(value).map {
      case function: S.FunctionDef => function.copy(origin = Some(value.span))
      case unsupported: S.Unsupported => unsupported.copy(origin = unsupported.origin.orElse(Some(value.span)))
      case other => other
    }

  private def unsupported(node: PythonAstElement, reason: String): NeutralStatement = S.Unsupported(text(node), reason, unparsable = false)

  private def statementValue(value: PythonStatement)(using ProgramNames): Seq[NeutralStatement] = value match {
    case PythonPass(_) => Seq(S.Pass)
    case PythonComment(_, comment) => Seq(S.Comment(comment))
    case PythonGlobal(_, names) => Seq(S.Global(names))
    case node: PythonUnparsable => Seq(S.Unsupported(text(node).trim, node.reason, unparsable = true))
    case node: PythonUnsupportedStatement => Seq(unsupported(node, node.reason))
    case statement if isBridgeImport(statement) => Nil
    case PythonImport(_, module) if KnownDependencies.providedByPythonModule(module).nonEmpty => Nil
    case PythonImportFrom(_, module, _, _) if KnownDependencies.providedByPythonModule(module).nonEmpty => Nil
    case PythonImport(_, module) => Seq(S.Unsupported(s"import $module", "Imports are not supported", unparsable = false))
    case PythonImportFrom(_, module, _, _) => Seq(S.Unsupported(s"import $module", "Imports are not supported", unparsable = false))
    case PythonReturn(_, result) => Seq(S.Return(result.map(expression)))
    case PythonIf(_, condition, thenBlock, elseBlock) => Seq(S.If(expression(condition), block(thenBlock), elseBlock.fold(Nil)(block)))
    case PythonWhile(_, condition, body, None) => Seq(S.While(expression(condition), block(body)))
    case loop: PythonWhile => Seq(unsupported(loop, "while/else is not supported."))
    case loop: PythonFor => forLoop(loop)
    case definition: PythonFunctionDef =>
      if definition.decorators.nonEmpty || definition.isAsync then Seq(unsupported(definition, "Decorators are not supported outside classes"))
      else if hasDefaultValues(definition) then Seq(defaultValuesUnsupported(definition))
      else {
        val parsedParameters = parameters(definition.parameters)
        Seq(S.FunctionDef(definition.name, parsedParameters, definition.returnType.map(parsedType),
          hiddenModuleVariable(definition, parsedParameters).toSeq ++ block(definition.body), NeutralFunctionKind.Function))
      }
    case definition: PythonClassDef => Seq(classDef(definition))
    case statement: PythonTry => Seq(unsupported(statement, "try/except statements are currently unsupported"))
    case PythonAssignment(_, _, _, Some(assigned)) if turtleObject(assigned).nonEmpty => Seq(turtleObjectUnsupported(assigned))
    case PythonExpressionStatement(_, evaluated) if turtleObject(evaluated).nonEmpty => Seq(turtleObjectUnsupported(evaluated))
    case PythonAssignment(_, target, hint, Some(assigned)) => Seq(assign(target, hint, expression(assigned)))
    case PythonAssignment(_, PythonName(_, name), hint, None) => Seq(S.Declare(name, hint.map(parsedType).getOrElse(NeutralType.AnyValue)))
    case declaration: PythonAssignment => Seq(unsupported(declaration, "This type annotation is not supported."))
    case PythonAugmentedAssignment(_, target, operator, assigned) =>
      val symbol = operator.symbol + "="
      Seq(NeutralOperator.bySymbol(operator.symbol).fold[NeutralStatement](
        S.Unsupported(s"... $symbol ...", s"The operator $symbol is not supported.", unparsable = false))(
        shared => assign(target, None, E.Binary(shared, expression(target), expression(assigned)))))
    case PythonExpressionStatement(_, evaluated) => Seq(S.Evaluate(expression(evaluated)))
    case node: PythonBreak => Seq(unsupported(node, "break is not supported."))
    case node: PythonContinue => Seq(unsupported(node, "continue is not supported."))
    case node: PythonRaise => Seq(unsupported(node, "raise is not supported."))
  }

  private def block(value: PythonBlock)(using ProgramNames): Seq[NeutralStatement] = statements(value.statements)

  private def assign(target: PythonExpression, hint: Option[PythonTypeHint], value: NeutralExpression): NeutralStatement = target match {
    case PythonSubscript(_, receiver, Vector(index)) =>
      val list = expression(receiver)
      S.AssignIndex(list, fromEnd(E.Index(list, expression(index))).index, value)
    case PythonName(_, name) => S.Assign(name, hint.map(parsedType), value)
    case PythonAttribute(_, receiver, name) => S.AssignMember(expression(receiver), name, value)
    case other => S.Unsupported(text(other), "This assignment target is not supported.", unparsable = false, Some(other.span))
  }

  /** Python counts a negative index from the end: `xs[-1]` is `xs[len(xs) - 1]`, the form the shared lists, Java
    * and Snap share. A computed negative index keeps the shared meaning, as does one on a receiver that would have to
    * be computed twice.
    */
  private def fromEnd(index: E.Index): E.Index = {
    def repeatable(value: NeutralExpression): Boolean = value match {
      case E.Name(_) | E.Self => true
      case E.Member(receiver, _) => repeatable(receiver)
      case _ => false
    }
    E.wholeNumber(index.index) match {
      case Some(position) if position < 0 && repeatable(index.receiver) =>
        index.copy(index = E.Binary(NeutralOperator.Minus, E.Call(Seq("len"), Seq(index.receiver)), E.Literal((-position).toString)))
      case _ => index
    }
  }

  private def parameters(values: Seq[PythonParameter]): Seq[NeutralParameter] =
    values.map(parameter => NeutralParameter(parameter.name, parameter.typeHint.map(parsedType)))

  /** Java and Snap have no default parameter values, so dropping them would change calls that omit them. */
  private def hasDefaultValues(definition: PythonFunctionDef): Boolean = definition.parameters.exists(_.default.nonEmpty)

  private def defaultValuesUnsupported(definition: PythonFunctionDef): NeutralStatement =
    S.Unsupported(s"def ${definition.name}(", s"Default parameter values in ${definition.name} are not supported; pass every value in the call", unparsable = false)

  /** `turtle.Turtle()` and `turtle.Screen()` create objects the shared turtle commands cannot address. */
  private def turtleObject(value: PythonExpression)(using program: ProgramNames): Option[String] = {
    val callee = value match {
      case PythonCall(_, target, _) => names(target)
      case _ => None
    }
    callee.filter {
      case Seq("turtle", "Turtle" | "Screen") => true
      case Seq(name @ ("Turtle" | "Screen")) => !program.classes(name)
      case _ => false
    }.map(_.mkString("."))
  }

  private def turtleObjectUnsupported(value: PythonExpression)(using ProgramNames): NeutralStatement = {
    val callee = value match {
      case PythonCall(_, target, _) => target
      case _ => value
    }
    S.Unsupported(s"${turtleObject(value).get}(",
      "Turtle objects are not supported; use import turtle and call turtle.forward(...) and the other commands directly",
      unparsable = false, origin = Some(callee.span))
  }

  /** In the shared tree a function assigns module variables, as in Java and Snap. A Python function
    * that assigns a module variable's name without `global` has a local of the same name instead,
    * which the tree cannot hold apart, so it is reported rather than converted differently.
    */
  private def hiddenModuleVariable(definition: PythonFunctionDef, parameters: Seq[NeutralParameter])(using names: ProgramNames): Option[NeutralStatement] = {
    val statements = definition.body.statements
    val hidden = (assignedNames(statements) -- declaredGlobals(statements) -- parameters.map(_.name)).intersect(names.moduleAssigned)
    hidden.toSeq.sorted.headOption.map(name => S.Unsupported(s"def ${definition.name}(",
      s"In ${definition.name}, assigning $name makes it a local variable that hides the module variable $name. " +
        s"Declare global $name to change the module variable, or rename the local variable", unparsable = false, origin = Some(definition.span)))
  }

  /** `for counter in range(…)` with whole-number steps, see [[NeutralStatement.countingLoop]]. */
  private def forLoop(loop: PythonFor)(using used: ProgramNames): Seq[NeutralStatement] = (loop.target, loop.iterable) match {
    case _ if loop.elseBlock.nonEmpty || loop.isAsync => Seq(S.Unsupported("for ... else", "for/else and async for are not supported", unparsable = false))
    case (PythonName(_, name), PythonCall(_, PythonName(_, "range"), arguments)) if arguments.size >= 1 && arguments.size <= 3 =>
      val (start, stop) = if arguments.size == 1 then (E.Literal("0"), expression(arguments.head)) else (expression(arguments.head), expression(arguments(1)))
      val body = block(loop.body)
      // range(...) is evaluated once in Python, while the counting loops of Java compare against the bound on each pass.
      val changedBound = arguments.flatMap(usedNames).distinct.sorted.find(assigns(loop.body, _))
      val counterObserved = used.names(name) || usedNames(loop.body)(name)
      arguments.lift(2).fold(Some(1))(step => E.wholeNumber(expression(step))) match {
        // Python rebinding its counter never changes how often range(...) iterates. Only a translation that keeps the
        // counter (an observed one) would; an unobserved counter, e.g. `_` reused by nested loops, becomes a repeat.
        case _ if counterObserved && assigns(loop.body, name) =>
          Seq(S.Unsupported(s"for $name in range(...)", s"Assigning the loop counter $name inside its loop is not supported", unparsable = false))
        case _ if changedBound.nonEmpty =>
          Seq(S.Unsupported(s"for $name in range(", s"Assigning ${changedBound.get} inside the loop that uses it in range(...) is not supported; " +
            "store the bound in another variable before the loop", unparsable = false))
        case Some(step) if step != 0 =>
          S.countingLoop(name, start, stop, step, body, counterObserved = counterObserved)
        case _ => Seq(S.Unsupported("for ... in range(...)", "The step of range(...) must be a nonzero whole number", unparsable = false))
      }
    case _ => Seq(S.Unsupported("for ...", "For statements must use range(...)", unparsable = false))
  }

  // Classes: inheritance, decorators other than @staticmethod and other class-body statements are unsupported.

  /** The name a class-body assignment defines: `count` of `count = 0` (or of `count[0] = 0`). */
  private def fieldName(target: PythonExpression): Option[String] = target match {
    case PythonName(_, name) => Some(name)
    case PythonSubscript(_, PythonName(_, name), _) => Some(name)
    case _ => None
  }

  private def classDef(definition: PythonClassDef)(using ProgramNames): NeutralStatement = {
    val members = definition.members.filter {
      case _: PythonPass | _: PythonComment => false
      case _ => true
    }
    val methods = members.collect { case method: PythonFunctionDef => method }
    val classFields = members.collect { case assignment: PythonAssignment if fieldName(assignment.target).nonEmpty => assignment }
    if definition.bases.nonEmpty then unsupported(definition, "Inheritance")
    else if members.size != methods.size + classFields.size || methods.exists(method => method.decorators.exists(_ != "staticmethod") || method.isAsync) then
      unsupported(definition, members.collectFirst { case PythonUnsupportedStatement(_, reason) => reason }.getOrElse("Class-body statements or decorators"))
    else if methods.exists(hasDefaultValues) then defaultValuesUnsupported(methods.find(hasDefaultValues).get)
    else {
      val parsedMethods = methods.map { method =>
        val kind = if method.decorators.contains("staticmethod") then NeutralFunctionKind.StaticMethod
          else if method.name == "__init__" then NeutralFunctionKind.Constructor else NeutralFunctionKind.Method
        val all = parameters(method.parameters)
        if kind != NeutralFunctionKind.StaticMethod then
          if !all.headOption.exists(_.name == "self") then
            throw ProgrammingConversionException.unsupported(s"Method '${definition.name}.${method.name}' requires an explicit self parameter.")
        val explicit = if kind == NeutralFunctionKind.StaticMethod then all else all.tail
        S.FunctionDef(method.name, explicit, method.returnType.map(parsedType), block(method.body), kind, Some(method.span))
      }
      val instanceFields = methods.zip(parsedMethods).flatMap { (method, parsed) => selfAssignments(method.body.statements).collect {
        case PythonAssignment(_, PythonAttribute(_, _, name), hint, value) =>
          S.Field(name, hint.map(parsedType), None, value.map(value => expression(value) -> parsed.parameters))
      } }
      // A class attribute is the class's own (static) variable, read as `Owner.name`, when it is annotated `ClassVar[T]`
      // or the program uses it as `Owner.name` and no method uses it through `self`; otherwise it is an instance field's
      // default.
      val classText = text(definition)
      def usedThroughSelf(name: String) = s"""\\bself\\s*\\.\\s*${java.util.regex.Pattern.quote(name)}\\b""".r.findFirstIn(classText).nonEmpty
      def usedThroughClass(name: String) = s"""\\b${java.util.regex.Pattern.quote(definition.name)}\\s*\\.\\s*${java.util.regex.Pattern.quote(name)}\\b"""
        .r.findFirstIn(source).nonEmpty
      // In the class body an earlier class attribute is read by its plain name, as the class does not exist yet.
      val defaults = classFields.foldLeft(Vector.empty[S.Field]) { (done, field) =>
        val name = fieldName(field.target).get
        val earlier = done.filter(_.isStatic).map(_.name).toSet
        val value = field.value.map(expression).map(E.renamed(_) { case name if earlier(name) => E.Member(E.Name(definition.name), name) })
        val isStatic = field.typeHint.exists(_.isInstanceOf[PythonTypeHint.ClassVar]) || usedThroughClass(name) && !usedThroughSelf(name)
        done :+ S.Field(name, field.typeHint.map(parsedType), value, isStatic = isStatic)
      }
      S.ClassDef(definition.name, defaults ++ instanceFields, parsedMethods, classText)
    }
  }

  // Expressions

  private def expression(value: PythonExpression): NeutralExpression = expressionValue(value) match {
    case unsupported: E.Unsupported => unsupported.copy(origin = unsupported.origin.orElse(Some(value.span)))
    case index: E.Index => fromEnd(index.copy(origin = index.origin.orElse(Some(value.span))))
    case other => other
  }

  private def unsupportedOperator(operator: PythonBinaryOperator | PythonUnaryOperator): NeutralExpression = {
    val symbol = operator match {
      case binary: PythonBinaryOperator => binary.symbol
      case unary: PythonUnaryOperator => unary.symbol
    }
    E.Unsupported(s"... $symbol ...", reason = s"The operator $symbol is not supported.")
  }

  private def binary(operator: PythonBinaryOperator, left: PythonExpression, right: PythonExpression): NeutralExpression =
    NeutralOperator.bySymbol(operator.symbol).fold(unsupportedOperator(operator))(E.Binary(_, expression(left), expression(right)))

  private def expressionValue(value: PythonExpression): NeutralExpression = value match {
    case PythonLiteral(_, PythonLiteralKind.NoneValue, _) => E.NoneValue
    case PythonLiteral(_, _, raw) => E.Literal(raw)
    case collection @ (_: PythonTuple | _: PythonSet | _: PythonDict) => E.Unsupported(literalText(collection))
    case PythonList(_, items) => E.ListOf(items.map(expression))
    // `[value] * length` repeats one item; longer lists repeated have no shared form.
    case PythonBinary(_, PythonList(_, Vector(item)), PythonBinaryOperator.Times, length) => E.ListFilled(expression(length), expression(item))
    case PythonBinary(_, length, PythonBinaryOperator.Times, PythonList(_, Vector(item))) => E.ListFilled(expression(length), expression(item))
    case PythonName(_, "self") => E.Self
    case PythonName(_, name) => E.Name(name)
    case PythonUnary(_, operator, operand) =>
      NeutralOperator.bySymbol(operator.symbol).fold(unsupportedOperator(operator))(E.Unary(_, expression(operand)))
    case PythonBinary(_, left, operator, right) => binary(operator, left, right)
    case PythonComparison(_, first, comparisons) =>
      val operands = first +: comparisons.map(_._2)
      comparisons.zipWithIndex.map { case ((operator, right), index) => binary(operator, operands(index), right) }
        .reduceLeft((left, right) => E.Binary(NeutralOperator.And, left, right))
    case PythonCall(_, callee, arguments) =>
      names(callee) match {
        case Some(qualified) => call(qualified, arguments)
        case None if arguments.exists(_.isInstanceOf[PythonKeywordArgument]) => E.Unsupported("(...)(...)")
        case None => callee match {
          case PythonAttribute(_, receiver, name) => E.MethodCall(expression(receiver), name, arguments.map(expression))
          case _ => E.Unsupported("(...)(...)")
        }
      }
    case PythonAttribute(_, receiver, name) => E.Member(expression(receiver), name)
    case node: PythonUnsupportedExpression => E.Unsupported(text(node), reason = node.reason)
    case PythonNamedExpression(_, name, _) => E.Unsupported(s"$name := ...")
    case PythonSubscript(_, receiver, Vector(index)) => E.Index(expression(receiver), expression(index))
    case _: PythonSubscript => E.Unsupported("[...]")
    case node: PythonKeywordArgument => E.Unsupported(text(node))
  }

  /** A tuple, set or dict as the unsupported text the shared tree keeps, e.g. `(1, 2)` of `1, 2`. */
  private def literalText(value: PythonExpression): String = value match {
    case PythonLiteral(_, _, raw) => raw
    case PythonList(_, items) => items.map(literalText).mkString("[", ", ", "]")
    case PythonTuple(_, items) => items.map(literalText).mkString("(", ", ", ")")
    case PythonSet(_, items) => items.map(literalText).mkString("{", ", ", "}")
    case PythonDict(_, entries) => entries.map((key, item) => s"${literalText(key)}: ${literalText(item)}").mkString("{", ", ", "}")
    case other => names(other).fold(text(other))(_.mkString("."))
  }

  /** A call of a dotted name. `print(..., file=sys.stderr)` prints to the error stream; other keyword
    * arguments have no shared meaning and stay explicit placeholders.
    */
  private def call(path: Seq[String], arguments: Seq[PythonExpression]): NeutralExpression = {
    val (keywords, positional) = arguments.partitionMap {
      case PythonKeywordArgument(_, name, value) => Left(name -> value)
      case value => Right(value)
    }
    keywords match {
      // Built-in spellings such as `pow(a, b)` and `math.sqrt` stay calls; ReadIntrinsicCalls gives them their meaning.
      case Seq() if path == Seq("ieee_divide") && positional.size == 2 && !programFunctions("ieee_divide") && libraryFunctions("ieee_divide") =>
        E.Binary(NeutralOperator.Quotient, expression(positional.head), expression(positional(1)))
      case Seq() => E.Call(path, positional.map(expression))
      case Seq(("file", stream)) if path == Seq("print") && names(stream).contains(Seq("sys", "stderr")) =>
        E.Call(Seq("print_to_err"), positional.map(expression))
      case _ => E.Unsupported(s"${path.mkString(".")}(${keywords.map((name, _) => s"$name=...").mkString(", ")})")
    }
  }

  /** A dotted name such as `turtle.forward` or `self.walker.walk`. */
  private def names(value: PythonExpression): Option[Seq[String]] = value match {
    case PythonName(_, name) => Some(Seq(name))
    case PythonAttribute(_, receiver, name) => names(receiver).map(_ :+ name)
    case _ => None
  }
}

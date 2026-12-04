package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.conversion.layer.{Origin, Program}
import it.evadid.vm.conversion.layer.Phase.Adjusted
import it.evadid.vm.conversion.neutral.{NeutralCollectionOperation, NeutralExpression, NeutralFunctionKind, NeutralOperator, NeutralParameter, NeutralProgram, NeutralStatement, NeutralType}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.conversion.pythoncode.PythonProgramFacts.*

/** Python's lowering: its Adjusted syntax tree (after Python's normalizing patterns and [[AdjustPythonUnsupported]]) becomes the language-neutral [[NeutralProgram]].
  * Module code is global code. Each node's text is its module's (`texts`, by its origin); unsupported constructs and
  * classes keep their (normalized) text. Imports between the program's own modules are dropped.
  */
private[conversion] object PythonToNeutral {
  def apply(texts: Map[ModuleId, String], program: Program[PythonModule[Adjusted]]): NeutralProgram = new PythonToNeutral(texts, program).program
}

private final class PythonToNeutral(texts: Map[ModuleId, String], pythonProgram: Program[PythonModule[Adjusted]]) {
  private val ownCallables = pythonProgram.subtree.collect {
    case function: PythonFunctionDef[Adjusted] @unchecked => function.name
    case owner: PythonClassDef[Adjusted] @unchecked => owner.name
  }.toSet
  private val normalized = texts.view.mapValues(PythonSourceText(_)).toMap

  /** The text of the module `node` was read from. */
  private def source(node: PythonAstElement[Adjusted]): String = texts(node.origin.module)
  private def text(node: PythonAstElement[Adjusted]): String = normalized(node.origin.module).between(node.span)

  /** The stems of the program's own modules: imports between them are the program's, not dependencies. */
  private val ownModules = texts.keySet.map(_.path.split('/').last.stripSuffix(".py"))
  private def parsedType(hint: PythonTypeHint): NeutralType = PythonTypeLowering.lowered(hint)

  lazy val program: NeutralProgram = {
    val statements = withUnusedCode(pythonProgram.globalCode.flatMap(_.statements), pythonProgram.unusedCode.flatMap(_.statements))
    given ProgramNames = ProgramNames(statements.flatMap(usedNames).toSet, assignedNames(statements),
      statements.collect { case definition: PythonClassDef[Adjusted] => definition.name }.toSet)
    NeutralProgram(withClassInitializers(this.statements(statements)))
  }

  /** The module code with the unused code's statements ([[Program.unusedCode]]) before its start, `def main()` and the
    * call `main()` that end it as the writer writes them, else after it.
    */
  private def withUnusedCode(global: Vector[PythonStatement[Adjusted]], unused: Vector[PythonStatement[Adjusted]]): Vector[PythonStatement[Adjusted]] =
    global.takeRight(2) match {
      case Vector(start: PythonFunctionDef[Adjusted] @unchecked, PythonExpressionStatement(_, PythonCall(_, PythonName(_, "main"), Vector())))
          if start.name == "main" && start.parameters.isEmpty => global.dropRight(2) ++ unused ++ global.takeRight(2)
      case _ => global ++ unused
    }

  /** Assignments `Owner.name = value` right after `class Owner`, to class attributes declared without a value, are
    * their initializers, as the printer writes values that call the class's methods (Java runs them in field order,
    * after all methods exist).
    */
  private def withClassInitializers(statements: Seq[NeutralStatement]): Seq[NeutralStatement] = statements match {
    case (owner: S.ClassDef) +: rest =>
      def open(field: S.Field) = field.isStatic && field.initial.isEmpty
      val (values, after) = rest.foldLeft((Vector.empty[(String, NeutralExpression)], Vector.empty[NeutralStatement])) {
        case ((values, Seq()), S.AssignMember(E.Name(name), member, value, _)) if name == owner.name &&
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

  /** Imports that only resolve annotations emitted by the Python printer. */
  private def isBridgeImport(statement: PythonStatement[Adjusted]): Boolean = statement match {
    case PythonImportFrom(_, "typing", names, false, _, _) => names.forall(name => Set("Any", "ClassVar")(name.split('.').last))
    case PythonImportFrom(_, "datetime", Vector("date"), false, _, _) => true
    case PythonImportFrom(_, module, _, _, 0, _) if ownModules(module) => true
    case PythonImport(_, module, None, Vector()) if ownModules(module) => true
    case _ => false
  }

  private def statements(values: Seq[PythonStatement[Adjusted]])(using ProgramNames): Seq[NeutralStatement] = values.flatMap(statement)

  private def statement(value: PythonStatement[Adjusted])(using ProgramNames): Seq[NeutralStatement] =
    statementValue(value).map {
      case function: S.FunctionDef => function.copy(origin = Some(value.span))
      case unsupported: S.Unsupported => unsupported.copy(source = if unsupported.unparsable then value.span.text(source(value)) else value.span.relativeText(source(value)), origin = unsupported.origin.orElse(Some(value.span)),
        definition = unsupported.definition.orElse(Option.unless(summon[ProgramNames].insideFunction)(value.asDefinition).flatten))
      case loop: S.ForEach => loop.copy(origin = Some(value.span))
      case deletion: S.DeleteIndex => deletion.copy(origin = Some(value.span))
      case other => S.located(other, value.span)
    }

  private def unsupported(node: PythonAstElement[Adjusted], reason: String): NeutralStatement = S.Unsupported(text(node), reason, unparsable = false)

  private def statementValue(value: PythonStatement[Adjusted])(using names: ProgramNames): Seq[NeutralStatement] = value match {
    case PythonPass(_) => Seq(S.Pass)
    case PythonComment(_, comment) => Seq(S.Comment(comment))
    case PythonGlobal(_, names) => Seq(S.Global(names))
    case node: PythonUnparsable[Adjusted] => Seq(S.Unsupported(text(node).trim, node.reason, unparsable = true))
    case node: PythonUnsupportedStatement => Seq(unsupported(node, node.reason))
    case statement if isBridgeImport(statement) => Nil
    case PythonImport(_, module, _, _) if KnownDependencies.providedByPythonModule(module).nonEmpty => Nil
    case PythonImportFrom(_, module, _, _, _, _) if KnownDependencies.providedByPythonModule(module).nonEmpty => Nil
    case PythonImport(_, module, _, _) => Seq(S.Unsupported(s"import $module", "Imports are not supported", unparsable = false))
    case PythonImportFrom(_, module, _, _, _, _) => Seq(S.Unsupported(s"import $module", "Imports are not supported", unparsable = false))
    case PythonReturn(_, result) => Seq(S.Return(result.map(expression)))
    case PythonIf(_, condition, thenBlock, elseBlock) => Seq(S.If(expression(condition), block(thenBlock), elseBlock.fold(Nil)(block)))
    case loop @ PythonWhile(_, condition, body, None) => Seq(S.While(expression(condition), block(body), Some(loop.span)))
    case loop: PythonWhile[Adjusted] => Seq(unsupported(loop, "while/else is not supported."))
    case loop: PythonFor[Adjusted] => forLoop(loop)
    case definition: PythonFunctionDef[Adjusted] =>
      if names.insideFunction then Seq(unsupported(definition, "Nested functions have no shared scope."))
      else if definition.decorators.nonEmpty || definition.isAsync then Seq(unsupported(definition, "Decorators are not supported outside classes"))
      else if hasDefaultValues(definition) then Seq(defaultValuesUnsupported(definition))
      else {
        val parsedParameters = parameters(definition.parameters)
        Seq(S.FunctionDef(definition.name, parsedParameters, definition.returnType.map(parsedType),
          hiddenModuleVariable(definition, parsedParameters).toSeq ++ block(definition.body)(using names.copy(insideFunction = true)), NeutralFunctionKind.Function))
      }
    case definition: PythonClassDef[Adjusted] => Seq(classDef(definition))
    case PythonAssignment(_, _, _, Some(assigned)) if turtleObject(assigned).nonEmpty => Seq(turtleObjectUnsupported(assigned))
    case PythonExpressionStatement(_, evaluated) if turtleObject(evaluated).nonEmpty => Seq(turtleObjectUnsupported(evaluated))
    // `a |= b` changes a set in place, unlike `a = a | b`; which it is, only the binder knows from the type.
    case PythonAssignment(Origin.Replaced(NormalizePython.augmentedAssignment.id, _), PythonName(_, name), None,
        Some(PythonBinary(_, PythonName(_, changed), operator @ (PythonBinaryOperator.BitOr | PythonBinaryOperator.BitAnd |
          PythonBinaryOperator.Minus | PythonBinaryOperator.BitXor), change)))
        if changed == name && !(operator == PythonBinaryOperator.Minus && E.wholeNumber(expression(change)).nonEmpty) =>
      Seq(S.Assign(name, None, E.CollectionOperation(NeutralCollectionOperation.Update(NeutralOperator.bySymbol(operator.symbol).get), E.Name(name),
        Seq(expression(change)))))
    case PythonAssignment(_, target, hint, Some(assigned)) => Seq(assign(target, hint, expression(assigned)))
    case PythonAssignment(_, PythonName(_, name), hint, None) => Seq(S.Declare(name, hint.map(parsedType).getOrElse(NeutralType.AnyValue)))
    case declaration: PythonAssignment[Adjusted] => Seq(unsupported(declaration, "This type annotation is not supported."))
    case PythonExpressionStatement(_, literal: PythonLiteral[Adjusted]) if literal.kind == PythonLiteralKind.Text =>
      Seq(S.Comment(it.evadid.vm.types.StringLiteral.content(literal.raw)))
    case PythonExpressionStatement(_, evaluated) => Seq(S.Evaluate(expression(evaluated)))
    case PythonDelete(_, PythonSubscript(_, receiver, Vector(index))) => Seq(S.DeleteIndex(expression(receiver), expression(index)))
    case node: PythonDelete[Adjusted] => Seq(unsupported(node, "Only del of one entry (del d[k]) is supported."))
  }

  private def block(value: PythonBlock[Adjusted])(using ProgramNames): Seq[NeutralStatement] = statements(value.statements)

  private def assign(target: PythonExpression[Adjusted], hint: Option[PythonTypeHint], value: NeutralExpression): NeutralStatement = target match {
    case PythonSubscript(_, receiver, Vector(index)) =>
      S.AssignIndex(expression(receiver), expression(index), value, fromEnd = true)
    case PythonName(_, name) => S.Assign(name, hint.map(parsedType), value)
    case PythonAttribute(_, receiver, name) => S.AssignMember(expression(receiver), name, value)
    case other => S.Unsupported(text(other), "This assignment target is not supported.", unparsable = false, Some(other.span))
  }

  private def parameters(values: Seq[PythonParameter[Adjusted]]): Seq[NeutralParameter] =
    values.map(parameter => NeutralParameter(parameter.name, parameter.typeHint.map(parsedType)))

  /** Java and Snap have no default parameter values, so dropping them would change calls that omit them. */
  private def hasDefaultValues(definition: PythonFunctionDef[Adjusted]): Boolean = definition.parameters.exists(_.default.nonEmpty)

  private def defaultValuesUnsupported(definition: PythonFunctionDef[Adjusted]): NeutralStatement =
    S.Unsupported(s"def ${definition.name}(", s"Default parameter values in ${definition.name} are not supported; pass every value in the call", unparsable = false)

  /** `turtle.Turtle()` and `turtle.Screen()` create objects the shared turtle commands cannot address. */
  private def turtleObject(value: PythonExpression[Adjusted])(using program: ProgramNames): Option[String] = {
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

  private def turtleObjectUnsupported(value: PythonExpression[Adjusted])(using ProgramNames): NeutralStatement = {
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
  private def hiddenModuleVariable(definition: PythonFunctionDef[Adjusted], parameters: Seq[NeutralParameter])(using names: ProgramNames): Option[NeutralStatement] = {
    val statements = definition.body.statements
    val hidden = (assignedNames(statements) -- declaredGlobals(statements) -- parameters.map(_.name)).intersect(names.moduleAssigned)
    hidden.toSeq.sorted.headOption.map(name => S.Unsupported(s"def ${definition.name}(",
      s"In ${definition.name}, assigning $name makes it a local variable that hides the module variable $name. " +
        s"Declare global $name to change the module variable, or rename the local variable", unparsable = false, origin = Some(definition.span)))
  }

  /** `for counter in range(…)` with whole-number steps, see [[NeutralStatement.countingLoop]]; `for x in c` over another
    * value iterates a collection ([[NeutralStatement.ForEach]]), `for k in d.keys()` the dictionary's keys.
    */
  private def forLoop(loop: PythonFor[Adjusted])(using used: ProgramNames): Seq[NeutralStatement] = (loop.target, loop.iterable) match {
    case _ if loop.iterable match { case PythonLiteral(_, PythonLiteralKind.Text, _) => true; case _ => false } => Seq(unsupported(loop, "Only collections can be iterated."))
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
    case (PythonName(_, name), PythonCall(_, PythonAttribute(_, dict, "keys"), Vector())) => Seq(S.ForEach(name, expression(dict), block(loop.body)))
    case (PythonName(_, name), collection) => Seq(S.ForEach(name, expression(collection), block(loop.body)))
    case _ => Seq(S.Unsupported("for ...", "A loop over a collection needs one variable", unparsable = false))
  }

  // Classes: inheritance, decorators other than @staticmethod and other class-body statements are unsupported.

  /** The name a class-body assignment defines: `count` of `count = 0` (or of `count[0] = 0`). */
  private def fieldName(target: PythonExpression[Adjusted]): Option[String] = target match {
    case PythonName(_, name) => Some(name)
    case PythonSubscript(_, PythonName(_, name), _) => Some(name)
    case _ => None
  }

  private def classDef(definition: PythonClassDef[Adjusted])(using ProgramNames): NeutralStatement = classDefinition(definition) match {
    case unsupported: S.Unsupported => unsupported.copy(source = definition.span.relativeText(source(definition)), definition = definition.asDefinition)
    case other => other
  }

  private def classDefinition(definition: PythonClassDef[Adjusted])(using ProgramNames): NeutralStatement = {
    val members = definition.members.filter {
      case _: PythonPass[Adjusted] | _: PythonComment[Adjusted] => false
      case PythonExpressionStatement(_, _: PythonLiteral[Adjusted]) => false
      case _ => true
    }
    val methods = members.collect { case method: PythonFunctionDef[Adjusted] => method }
    val classFields = members.collect { case assignment: PythonAssignment[Adjusted] if fieldName(assignment.target).nonEmpty => assignment }
    if definition.bases.nonEmpty then unsupported(definition, "Inheritance")
    else if methods.exists(method => method.name != "__init__" && method.name.startsWith("__") && method.name.endsWith("__")) then unsupported(definition, "Special object methods have no shared semantics.")
    else if methods.exists(method => !method.decorators.contains("staticmethod") && !method.parameters.headOption.exists(_.name == "self")) then
      unsupported(definition, "An instance method requires an explicit self parameter.")
    else if members.size != methods.size + classFields.size || methods.exists(method => method.decorators.exists(_ != "staticmethod") || method.isAsync) then
      unsupported(definition, members.collectFirst { case PythonUnsupportedStatement(_, reason, _) => reason }.getOrElse("Class-body statements or decorators"))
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
        S.FunctionDef(method.name, explicit, method.returnType.map(parsedType), block(method.body)(using summon[ProgramNames].copy(insideFunction = true)), kind, Some(method.span))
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
        .r.findFirstIn(texts.values.mkString("\n")).nonEmpty
      // In the class body an earlier class attribute is read by its plain name, as the class does not exist yet.
      val defaults = classFields.foldLeft(Vector.empty[S.Field]) { (done, field) =>
        val name = fieldName(field.target).get
        val earlier = done.filter(_.isStatic).map(_.name).toSet
        val value = field.value.map(expression).map(E.renamed(_) { case name if earlier(name) => E.Member(E.Name(definition.name), name) })
        val isStatic = field.typeHint.exists(_.isInstanceOf[PythonTypeHint.ClassVar]) || usedThroughClass(name) && !usedThroughSelf(name)
        done :+ S.Field(name, field.typeHint.map(parsedType), value, isStatic = isStatic, origin = Some(field.span))
      }
      S.ClassDef(definition.name, defaults ++ instanceFields, parsedMethods, classText)
    }
  }

  // Expressions

  private def expression(value: PythonExpression[Adjusted]): NeutralExpression = expressionValue(value) match {
    case unsupported: E.Unsupported => unsupported.copy(reason = if unsupported.reason.nonEmpty then unsupported.reason else unsupported.source,
      source = value.span.relativeText(source(value)), origin = unsupported.origin.orElse(Some(value.span)))
    case index: E.Index => index.copy(origin = index.origin.orElse(Some(value.span)))
    case other => other
  }

  private def unsupportedOperator(operator: PythonBinaryOperator | PythonUnaryOperator): NeutralExpression = {
    val symbol = operator match {
      case binary: PythonBinaryOperator => binary.symbol
      case unary: PythonUnaryOperator => unary.symbol
    }
    E.Unsupported(s"... $symbol ...", reason = s"The operator $symbol is not supported.")
  }

  private def binary(operator: PythonBinaryOperator, left: PythonExpression[Adjusted], right: PythonExpression[Adjusted]): NeutralExpression =
    NeutralOperator.bySymbol(operator.symbol).fold(unsupportedOperator(operator))(E.Binary(_, expression(left), expression(right)))

  private def expressionValue(value: PythonExpression[Adjusted]): NeutralExpression = value match {
    case PythonLiteral(_, PythonLiteralKind.NoneValue, _) => E.NoneValue
    case PythonLiteral(_, kind, raw) => E.Literal(kind match {
      case PythonLiteralKind.HexInteger => BigInt(raw.replace("_", "").drop(2), 16).toString
      case PythonLiteralKind.BinaryInteger => BigInt(raw.replace("_", "").drop(2), 2).toString
      case PythonLiteralKind.OctalInteger => BigInt(raw.replace("_", "").drop(2), 8).toString
      case PythonLiteralKind.Integer => raw.replace("_", "")
      case PythonLiteralKind.Float =>
        val number = raw.replace("_", "")
        if number.toDouble.isFinite then it.evadid.vm.types.NumericLiteral.decimalText(number.toDouble) else number
      case PythonLiteralKind.Text => it.evadid.vm.types.StringLiteral.quote(it.evadid.vm.types.StringLiteral.content(raw))
      case _ => raw
    })
    case tuple: PythonTuple[Adjusted] => E.Unsupported(literalText(tuple))
    case PythonSet(_, items) => E.SetOf(items.map(expression))
    case PythonDict(_, entries, _) => E.DictOf(entries.map((key, item) => (expression(key), expression(item))))
    // Membership: the binder finds from the collection's type whether it is a list, a set or a dictionary's keys.
    case PythonBinary(_, item, PythonBinaryOperator.In, collection) => contains(item, collection)
    case PythonBinary(_, item, PythonBinaryOperator.NotIn, collection) => E.Unary(NeutralOperator.Not, contains(item, collection))
    case PythonList(_, items) => E.ListOf(items.map(expression))
    // `[value] * length` repeats one item; longer lists repeated have no shared form.
    case PythonBinary(_, PythonList(_, Vector(item)), PythonBinaryOperator.Times, length) => E.ListFilled(expression(length), expression(item))
    case PythonBinary(_, length, PythonBinaryOperator.Times, PythonList(_, Vector(item))) => E.ListFilled(expression(length), expression(item))
    case PythonName(_, "self") => E.Self
    case PythonName(_, name) => E.Name(name)
    case PythonUnary(_, operator, operand) =>
      NeutralOperator.bySymbol(operator.symbol).fold(unsupportedOperator(operator))(E.Unary(_, expression(operand)))
    case PythonBinary(_, PythonLiteral(_, PythonLiteralKind.Text, _), PythonBinaryOperator.Remainder, _) => E.Unsupported("text formatting", reason = "Text formatting has no shared form.")
    case PythonBinary(_, left, operator, right) => binary(operator, left, right)
    // `d.pop(k, None)` removes a key if it is there, the shared removal `d.pop(k)` is read as.
    case PythonCall(span, callee @ PythonAttribute(_, _, "pop"), Vector(key, PythonLiteral(_, PythonLiteralKind.NoneValue, _))) =>
      expressionValue(PythonCall(span, callee, Vector(key)))
    // The integer signed remainder written for Java's int % keeps its type (math.fmod alone always returns float).
    case PythonCall(_, PythonName(_, "int"), Vector(PythonCall(_, PythonAttribute(_, PythonName(_, "math"), "fmod"), Vector(left, right))))
        if !ownCallables("int") && !ownCallables("math") =>
      E.Call(Seq("int"), Seq(E.Binary(NeutralOperator.Fmod, expression(left), expression(right))))
    case PythonCall(_, callee, arguments) =>
      names(callee) match {
        case Some(qualified) => call(qualified, arguments)
        case None if arguments.exists(_.isInstanceOf[PythonKeywordArgument[?]]) => E.Unsupported("(...)(...)")
        case None => callee match {
          case PythonAttribute(_, receiver, name) => E.MethodCall(expression(receiver), name, arguments.map(expression))
          case _ => E.Unsupported("(...)(...)")
        }
      }
    case PythonAttribute(_, receiver, name) => E.Member(expression(receiver), name)
    case node: PythonUnsupportedExpression => E.Unsupported(text(node), reason = node.reason)
    // Python counts a negative index of a list from its end; the binder knows whether the receiver is one.
    case PythonSubscript(_, receiver, Vector(index)) => E.Index(expression(receiver), expression(index), fromEnd = true)
    case _: PythonSubscript[Adjusted] => E.Unsupported("[...]")
    case node: PythonKeywordArgument[Adjusted] => E.Unsupported(text(node))
  }

  private def contains(item: PythonExpression[Adjusted], collection: PythonExpression[Adjusted]): NeutralExpression =
    E.CollectionOperation(NeutralCollectionOperation.Contains, expression(collection), Seq(expression(item)))

  /** A tuple, set or dict as the unsupported text the shared tree keeps, e.g. `(1, 2)` of `1, 2`. */
  private def literalText(value: PythonExpression[Adjusted]): String = value match {
    case PythonLiteral(_, _, raw) => raw
    case PythonList(_, items) => items.map(literalText).mkString("[", ", ", "]")
    case PythonTuple(_, items) => items.map(literalText).mkString("(", ", ", ")")
    case PythonSet(_, items) => items.map(literalText).mkString("{", ", ", "}")
    case PythonDict(_, entries, _) => entries.map((key, item) => s"${literalText(key)}: ${literalText(item)}").mkString("{", ", ", "}")
    case other => names(other).fold(text(other))(_.mkString("."))
  }

  /** A call of a dotted name. Keyword arguments have no shared meaning and stay explicit placeholders, but for `print`'s
    * `end` ([[printEnding]]; `print(..., file=sys.stderr)` is [[PrintToErrorStream]]'s).
    */
  private def call(path: Seq[String], arguments: Seq[PythonExpression[Adjusted]]): NeutralExpression = {
    val (keywords, positional) = arguments.partitionMap {
      case PythonKeywordArgument(_, name, value) => Left(name -> value)
      case value => Right(value)
    }
    val unsupported = Option.unless(ownCallables(path.head))(it.evadid.vm.conversion.intrinsics.IntrinsicSpellings.unsupportedCall(
      it.evadid.core.datastructures.language.AppLanguage.Python, path, arguments.size)).flatten
    val unsupportedArgument = arguments.iterator.flatMap(_.subtree.collect {
      case value: PythonUnsupportedExpression => value.reason
    }).nextOption()
    if unsupportedArgument.nonEmpty then E.Unsupported(path.mkString("."), reason = unsupportedArgument.get)
    else if unsupported.nonEmpty then E.Unsupported(path.mkString("."), reason = unsupported.get)
    else if path == Seq("max") && arguments.size != 2 || path == Seq("min") && arguments.size != 2 then E.Unsupported(path.head, reason = "Only two numeric arguments have a shared form.")
    else if !ownCallables(path.head) && it.evadid.vm.conversion.intrinsics.IntrinsicSpellings.of(
        it.evadid.core.datastructures.language.AppLanguage.Python, path).nonEmpty &&
        it.evadid.vm.conversion.intrinsics.IntrinsicSpellings.meaning(it.evadid.core.datastructures.language.AppLanguage.Python,
          path, positional.map(expression), ownCallables).isEmpty then E.Unsupported(path.mkString("."), reason = "These arguments have no shared form.")
    else keywords match {
      // Built-in spellings such as `pow(a, b)` and `math.sqrt` stay calls; ReadIntrinsicCalls gives them their meaning.
      case Seq() => E.Call(path, positional.map(expression))
      case Seq(("end", ending)) if !ownCallables(path.head) && inlined(path).nonEmpty => printEnding(path, inlined(path).get, positional, ending)
      case _ => E.Unsupported(s"${path.mkString(".")}(${keywords.map((name, _) => s"$name=...").mkString(", ")})")
    }
  }

  /** The shared function that prints as the console output `path` does without ending the line (`print_inline` for
    * `print`; `print_to_err` is [[PrintToErrorStream]]'s `print(…, file=sys.stderr)`).
    */
  private def inlined(path: Seq[String]): Option[String] = path match {
    case Seq(name) => it.evadid.vm.conversion.intrinsics.SystemIntrinsics.inlined(name)
    case _ => None
  }

  /** `print(…, end=…)` with a text literal: a line break ends the line as `print` does; another text is printed inline
    * (by `inline`) after the last value, as the text `+` of both (`print(i, end=" ")` is `print_inline(i + " ")`,
    * `print(end="")` prints nothing inline). Other endings have no shared form.
    */
  private def printEnding(path: Seq[String], inline: String, values: Seq[PythonExpression[Adjusted]], ending: PythonExpression[Adjusted])
      : NeutralExpression =
    ending match {
      case literal @ PythonLiteral(_, PythonLiteralKind.Text, raw) =>
        val text = it.evadid.vm.types.StringLiteral.content(raw)
        val shown = values.map(expression)
        if text == "\n" then E.Call(path, shown)
        else E.Call(Seq(inline), if text.isEmpty then shown else shown.lastOption.fold(Seq(expression(literal)))(last =>
          shown.init :+ E.Binary(NeutralOperator.Plus, last, expression(literal))))
      case _ => E.Unsupported("print(end=...)", reason = "Only a text literal as print's end has a shared form.")
    }

  /** A dotted name such as `turtle.forward` or `self.walker.walk`. */
  private def names(value: PythonExpression[Adjusted]): Option[Seq[String]] = value match {
    case PythonName(_, name) => Some(Seq(name))
    case PythonAttribute(_, receiver, name) => names(receiver).map(_ :+ name)
    case _ => None
  }
}

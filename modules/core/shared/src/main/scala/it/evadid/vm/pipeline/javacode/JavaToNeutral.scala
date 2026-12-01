package it.evadid.vm.pipeline.javacode

import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.expressionjava.JavaSpelling
import it.evadid.vm.parsing.source.SourceLines
import it.evadid.vm.pipeline.ast.GenericAstElement
import it.evadid.vm.pipeline.neutral.{NeutralExpression, NeutralFunctionKind, NeutralOperator, NeutralParameter, NeutralProgram, NeutralStatement, NeutralType}
import it.evadid.vm.pipeline.neutral.NeutralExpression as E
import it.evadid.vm.pipeline.neutral.NeutralStatement as S

/** Java's lowering: its syntax tree becomes the language-neutral [[NeutralProgram]].
  *
  * The class declaring a static `main` (the entry class) is read by `mainIsModule`
  * ([[it.evadid.workbook.interactions.programming.state.JavaStateMetaInformation]]): as the module, its static fields
  * and methods are module variables and functions and `main` is the entry function; otherwise it is a class like any
  * other, whose static `main` startup calls (`Main.main()`). Classes without an entry point are object classes. Loose
  * statements and methods outside any class are module code. Library classes (the generated `Turtle`, …) are provided
  * by their dependencies and skipped.
  */
object JavaToNeutral {
  def apply(source: String, unit: JavaCompilationUnit, mainIsModule: Boolean): NeutralProgram =
    new JavaToNeutral(source, unit, mainIsModule).program
}

private final class JavaToNeutral(source: String, unit: JavaCompilationUnit, mainIsModule: Boolean) {
  private val lines = SourceLines(source)

  private def text(node: JavaAstElement): String = node.span.text(source)

  private def isLibrary(definition: JavaClassDef): Boolean = KnownDependencies.isJavaDefinition(text(definition))

  /** Every class the program defines itself, nested ones included. */
  private lazy val programClasses: Vector[JavaClassDef] = {
    def classes(statements: Seq[JavaStatement]): Vector[JavaClassDef] = statements.toVector.flatMap {
      case definition: JavaClassDef if isLibrary(definition) => Vector.empty
      case definition: JavaClassDef => definition +: classes(definition.members)
      case _ => Vector.empty
    }
    classes(unit.statements)
  }

  private lazy val fieldTypes: Map[(String, String), JavaType] = programClasses.flatMap(owner =>
    owner.members.collect { case field: JavaVariableDeclaration => (owner.name, field.name) -> field.javaType }).toMap

  /** Methods of the program's classes and loose methods (of no class), as `(class, method)`. */
  private lazy val programMethods: Vector[(String, JavaMethodDef)] =
    programClasses.flatMap(owner => owner.members.collect { case method: JavaMethodDef => owner.name -> method }) ++
      unit.statements.collect { case method: JavaMethodDef => "" -> method }

  /** Why a Java type has no shared form: `char` and `byte` (also boxed, or as items), which Python cannot express. */
  private def unsupportedType(value: JavaType): Option[String] = value match {
    case JavaType.ArrayOf(element) => unsupportedType(element)
    case JavaType.ListOf(_, element) => element.flatMap(unsupportedType)
    case JavaType.Primitive.Char | JavaType.Named("Character") => Some("The Java type char is not supported: Python has no character type.")
    case JavaType.Primitive.Byte | JavaType.Named("Byte") => Some("The Java type byte is not supported: Python has no byte type.")
    case _ => None
  }

  private def located[A](node: JavaAstElement)(result: => A): A = try result catch {
    case error: ProgrammingConversionException if error.error.span.isEmpty =>
      val span = node.span
      throw new ProgrammingConversionException(error.getMessage, error.error.copy(span = Some(span),
        line = Some(span.startLine), column = Some(lines.column(span.start))))
  }

  private final case class Owner(name: String, fields: Map[String, JavaVariableDeclaration], methods: Map[String, Boolean], isStatic: Boolean)

  /** `module` names the entry class, whose qualifier is dropped from calls and field accesses. */
  private final case class Scope(owner: Option[Owner], locals: Map[String, JavaVariableDeclaration], module: Option[String]) {
    def withLocal(declaration: JavaVariableDeclaration): Scope = {
      if owner.isEmpty && module.exists(name => fieldTypes.contains(name -> declaration.name)) then located(declaration) {
        throw ProgrammingConversionException.unsupported(s"The local variable ${declaration.name} hides a module field with the same name.")
      }
      copy(locals = locals.updated(declaration.name, declaration))
    }
  }

  private def isTrivia(statement: JavaStatement): Boolean = statement.isInstanceOf[JavaComment] || statement.isInstanceOf[JavaEmptyStatement]

  lazy val program: NeutralProgram = {
    val topLevel = unit.statements.filterNot {
      case definition: JavaClassDef => isLibrary(definition)
      case _ => false
    }
    val classes = topLevel.collect { case definition: JavaClassDef => definition }
    val entry = classes.find(_.members.exists {
      case method: JavaMethodDef => isEntryPoint(method)
      case _ => false
    })
    val nested = classes.flatMap(_.members.collect { case inner: JavaClassDef => inner })
    val otherClasses = classes.filterNot(definition => mainIsModule && entry.contains(definition)) ++ nested
    val objectClasses = otherClasses.flatMap(definition => if entry.contains(definition) then entryClass(definition) else Seq(classDef(definition)))
    val moduleName = entry.filter(_ => mainIsModule).map(_.name).orElse(Option.when(!classes.exists(_.name == "Main"))("Main"))
    val moduleScope = Scope(None, Map.empty, moduleName)
    val loose = statements(topLevel.filterNot(_.isInstanceOf[JavaClassDef]), moduleScope)
    // Statements outside a class are the body of `main`, as a snippet of it: they become the entry function, so their
    // variables are locals of main; methods among them stay the program's functions.
    val (definitions, code) = loose.partition {
      case _: S.FunctionDef | _: S.ClassDef => true
      case _ => false
    }
    val ownMain = definitions.exists { case function: S.FunctionDef => function.name == "main"; case _ => false }
    val snippet = if entry.nonEmpty || ownMain || code.forall(_.isInstanceOf[S.Comment]) then loose
      else definitions :+ S.FunctionDef("main", Nil, None, code, NeutralFunctionKind.Function) :+ S.Evaluate(E.Call(Seq("main"), Nil))
    val start = entry.toSeq.flatMap(definition => if mainIsModule then module(definition, moduleScope) else startCall(definition))
    NeutralProgram(objectClasses ++ snippet ++ start)
  }

  private def entryMethods(definition: JavaClassDef): Seq[JavaMethodDef] =
    definition.members.collect { case method: JavaMethodDef if method.name == "main" => method }

  /** `main` of the entry class, which the class has exactly once: overloads of the program's start are unsupported. */
  private def entryMain(definition: JavaClassDef): JavaMethodDef = located(definition) {
    if entryMethods(definition).size > 1 then
      throw ProgrammingConversionException.unsupported(s"The class ${definition.name} may define only one method main, the program's start.")
    val main = entryMethods(definition).find(isEntryPoint).get
    main.parameters.headOption.foreach { arguments =>
      if mentions(main.body, arguments.name) then
        throw ProgrammingConversionException.unsupported("Program arguments cannot be represented by the shared startup expression.")
    }
    main
  }

  /** Whether the entry class holds nothing but an empty `main`: the empty program, which starts nothing. */
  private def isEmptyEntry(definition: JavaClassDef): Boolean = {
    val members = definition.members.filterNot(isTrivia)
    members.size == 1 && members.head.eq(entryMain(definition)) && entryMain(definition).body.statements.forall(isTrivia)
  }

  /** The entry class as a class of the program, its `main` without the unused program arguments. */
  private def entryClass(definition: JavaClassDef): Seq[NeutralStatement] = {
    val main = entryMain(definition)
    if isEmptyEntry(definition) then Nil
    else Seq(classDef(definition.copy(body = definition.body.copy(statements = definition.members.map {
      case method: JavaMethodDef if method eq main => method.copy(parameters = Vector.empty)
      case other => other
    }))))
  }

  /** Startup's call of the entry class's `main`, e.g. `Main.main()`. */
  private def startCall(definition: JavaClassDef): Seq[NeutralStatement] =
    if isEmptyEntry(definition) then Nil else Seq(S.Evaluate(E.Call(Seq(definition.name, "main"), Nil)))

  private def isEntryPoint(method: JavaMethodDef): Boolean =
    method.name == "main" && method.isStatic && method.parameters.size <= 1 && method.parameters.forall(_.javaType.isInstanceOf[JavaType.ArrayOf])

  /** The entry class's static members, which are the program's variables and functions, then `main` as the program's
    * entry function ([[it.evadid.vm.conversion.printing.EntryFunction]]), so its variables stay locals. The class has
    * exactly one `main`, the program's start: overloads of it are unsupported. An empty `main` starts nothing, so an
    * empty program stays empty.
    */
  private def module(definition: JavaClassDef, scope: Scope): Seq[NeutralStatement] = located(definition) {
    val members = definition.members.filterNot(member => isTrivia(member) || member.isInstanceOf[JavaClassDef])
    val isStaticMember: JavaStatement => Boolean = {
      case field: JavaVariableDeclaration => field.isStatic
      case method: JavaMethodDef => method.isStatic
      case _ => true
    }
    // Members without a shared form stay placeholders whatever they declare.
    val checked = members.filterNot(_.isInstanceOf[JavaUnsupportedStatement])
    if checked.exists(isStaticMember) && !checked.forall(isStaticMember) then
      throw ProgrammingConversionException.unsupported("Mixed static and instance members are not supported by the shared expression tree.")
    // Module code may overload main: `main(String[] args)` is the start, a `main` of other parameters a helper function
    // `main`, as Python's uncalled `def main()`. The start then runs as startup code, as the helper has the name.
    val mains = entryMethods(definition)
    val main = if mains.size > 1 then mains.find(method => isEntryPoint(method) && method.parameters.size == 1)
        .getOrElse(throw ProgrammingConversionException.unsupported(s"The class ${definition.name} may define only one method main besides main(String[] args)."))
      else entryMain(definition)
    main.parameters.headOption.foreach { arguments =>
      if mentions(main.body, arguments.name) then
        throw ProgrammingConversionException.unsupported("Program arguments cannot be represented by the shared startup expression.")
    }
    val declarations = members.filterNot(_ eq main).flatMap {
      case field: JavaVariableDeclaration if unsupportedType(field.javaType).nonEmpty =>
        Seq(S.Unsupported(text(field), unsupportedType(field.javaType).get, unparsable = false))
      case field: JavaVariableDeclaration =>
        Seq(S.Declare(field.name, parsedType(field.javaType), field.value.map(expression(_, scope))))
      case method: JavaMethodDef => Seq(function(method, NeutralFunctionKind.Function, scope))
      case member: JavaUnsupportedStatement => statement(member, scope)
      case other => Seq(S.Unsupported(text(other), "Unsupported class member", unparsable = false))
    }
    if mains.size > 1 || main.body.statements.forall(isTrivia) then declarations ++ block(main.body, scope)
    else declarations :+ function(main.copy(parameters = Vector.empty), NeutralFunctionKind.Function, scope) :+ S.Evaluate(E.Call(Seq(main.name), Nil))
  }

  private def mentions(node: GenericAstElement, name: String): Boolean = node.subtree.exists {
    case JavaName(_, `name`) => true
    case _ => false
  }

  private def numericLiteral(e: NeutralExpression): Option[Double] = e match {
    case E.Literal(raw) => raw.toDoubleOption
    case E.Unary(NeutralOperator.Minus, arg) => numericLiteral(arg).map(-_)
    case E.Unary(NeutralOperator.Plus, arg) => numericLiteral(arg)
    case _ => None
  }

  private def remainder(left: JavaExpression, right: JavaExpression, scope: Scope): NeutralExpression = {
    val divisor = expression(right, scope)
    val operands = Seq(divisionOperand(left, scope), divisionOperand(right, scope))
    if operands.contains(DivisionOperand.PossiblyWidened) || operands.contains(DivisionOperand.Unknown) then
      E.Unsupported("Java remainder with an unverified numeric range")
    else if operands.contains(DivisionOperand.Floating) && !numericLiteral(divisor).exists(value => value.isFinite && value != 0) then
      E.Unsupported("Java floating-point remainder whose divisor may be zero")
    else E.Binary(NeutralOperator.Fmod, expression(left, scope), divisor)
  }

  private def classDef(definition: JavaClassDef): NeutralStatement = located(definition) {
    classDefinition(definition) match {
      case value: S.Unsupported => value.copy(origin = Some(definition.span))
      case other => other
    }
  }

  private def classDefinition(definition: JavaClassDef): NeutralStatement = {
    val source = s"class ${definition.name}"
    if definition.extendsType.nonEmpty || definition.implementsTypes.nonEmpty then S.Unsupported(source, "Inheritance", unparsable = false)
    else {
      val members = definition.members.filterNot(member => isTrivia(member) || member.isInstanceOf[JavaClassDef])
      val fields = members.collect { case field: JavaVariableDeclaration => field }
      val methods = members.collect { case method: JavaMethodDef => method }
      if members.size != fields.size + methods.size then S.Unsupported(source,
        members.collectFirst { case JavaUnsupportedStatement(_, reason) => reason }.getOrElse("Class-body statements"), unparsable = false)
      else if fields.exists(field => unsupportedType(field.javaType).nonEmpty) then
        S.Unsupported(source, fields.flatMap(field => unsupportedType(field.javaType)).head, unparsable = false)
      else {
        val owner = Owner(definition.name, fields.map(field => field.name -> field).toMap,
          methods.filterNot(_.name == definition.name).map(method => method.name -> method.isStatic).toMap, isStatic = false)
        val parsedMethods = methods.map { method =>
          val kind = if method.returnType.isEmpty && method.name == definition.name then NeutralFunctionKind.Constructor
            else if method.isStatic then NeutralFunctionKind.StaticMethod else NeutralFunctionKind.Method
          function(method, kind, Scope(Some(owner.copy(isStatic = kind == NeutralFunctionKind.StaticMethod)), Map.empty, None))
        }
        // A static field is the class's own variable; inside the class its name means `Owner.name`.
        val parsedFields = fields.map(field => S.Field(field.name, Some(parsedType(field.javaType)),
          field.value.map(expression(_, Scope(Some(owner.copy(isStatic = field.isStatic)), Map.empty, None))), isStatic = field.isStatic))
        S.ClassDef(definition.name, parsedFields, parsedMethods, source)
      }
    }
  }

  private def function(method: JavaMethodDef, kind: NeutralFunctionKind, scope: Scope): S.FunctionDef = {
    val parameters = method.parameters.map(parameter => NeutralParameter(parameter.name, Some(parsedType(parameter.javaType))))
    val inner = scope.copy(locals = scope.locals ++ method.parameters.map(parameter => parameter.name -> parameter))
    S.FunctionDef(method.name, parameters, method.returnType.map(parsedType), block(method.body, inner), kind, Some(method.span))
  }

  private def block(value: JavaBlock, scope: Scope): Seq[NeutralStatement] = statements(value.statements, scope)

  /** Declarations extend the scope of the statements that follow them. */
  private def statements(values: Seq[JavaStatement], scope: Scope): Seq[NeutralStatement] =
    counterDeclarations(values, scope).foldLeft((Vector.empty[NeutralStatement], scope)) { case ((done, current), value) =>
      val next = value match {
        case declaration: JavaVariableDeclaration => current.withLocal(declaration)
        case _ => current
      }
      (done ++ statement(value, current), next)
    }._1

  /** The printer's declaration of a counter that Python keeps after the loop (`int j = 0;` right before a loop that
    * copies its counter into `j`) declares the counter's type: Java needs the value, the loop sets it first.
    */
  private def counterDeclarations(values: Seq[JavaStatement], scope: Scope): Seq[JavaStatement] = values match {
    case (declaration @ JavaVariableDeclaration(_, name, _, Some(initial), _)) +: (loop: JavaFor) +: rest
        if E.wholeNumber(expression(initial, scope)).contains(0) && copiedInto(loop, scope.withLocal(declaration)).contains(name) =>
      declaration.copy(value = None) +: loop +: counterDeclarations(rest, scope.withLocal(declaration))
    case first +: rest => first +: counterDeclarations(rest, first match {
      case declaration: JavaVariableDeclaration => scope.withLocal(declaration)
      case _ => scope
    })
    case _ => Seq.empty
  }

  /** The variable a counting loop copies its counter into, see [[copiedCounter]]. */
  private def copiedInto(loop: JavaFor, scope: Scope): Option[String] = loop.init match {
    case Seq(JavaVariableDeclaration(_, counter, _, Some(_), _)) => copiedCounter(counter, loop.body, scope).map(_._1)
    case _ => None
  }

  private def statement(value: JavaStatement, scope: Scope): Seq[NeutralStatement] = located(value) {
    statementValue(value, scope).map {
      case unsupported: S.Unsupported => unsupported.copy(origin = unsupported.origin.orElse(Some(value.span)))
      case other => other
    }
  }

  private def statementValue(value: JavaStatement, scope: Scope): Seq[NeutralStatement] = value match {
    case JavaComment(_, comment) => Seq(S.Comment(comment))
    case _: JavaEmptyStatement | _: JavaImport | _: JavaPackage => Nil
    case definition: JavaClassDef => Seq(classDef(definition))
    case method: JavaMethodDef => Seq(function(method, NeutralFunctionKind.Function, scope))
    case declaration: JavaVariableDeclaration if unsupportedType(declaration.javaType).nonEmpty =>
      Seq(S.Unsupported(text(declaration), unsupportedType(declaration.javaType).get, unparsable = false))
    case JavaVariableDeclaration(_, name, javaType, Some(initial), _) => Seq(S.Assign(name, Some(parsedType(javaType)), expression(initial, scope)))
    case JavaVariableDeclaration(_, name, javaType, None, _) => Seq(S.Declare(name, parsedType(javaType)))
    case JavaAssignment(_, target, None, assigned) => Seq(assign(target, expression(assigned, scope), scope))
    case JavaAssignment(_, target, Some(operator), assigned) => Seq(assign(target, compoundValue(target, operator, assigned, scope), scope))
    case JavaExpressionStatement(_, expressionValue) => expressionStatement(expressionValue, scope)
    case JavaIf(_, condition, thenBlock, elseBlock) =>
      Seq(S.If(expression(condition, scope), block(thenBlock, scope), elseBlock.toSeq.flatMap(block(_, scope))))
    case JavaWhile(_, condition, body) => Seq(S.While(expression(condition, scope), block(body, scope)))
    case loop: JavaFor => forLoop(loop, scope)
    case JavaReturn(_, returned) => Seq(S.Return(returned.map(expression(_, scope))))
    case unreadable: JavaUnparsable => Seq(S.Unsupported(text(unreadable), "This Java source contains unsupported or unfinished syntax.", unparsable = true))
    case unsupported: JavaUnsupportedStatement => Seq(S.Unsupported(text(unsupported), unsupported.reason, unparsable = false))
    case _: JavaDoWhile => Seq(S.Unsupported("do ... while", "do-while loops are not supported", unparsable = false))
    case _: JavaYield => Seq(S.Unsupported("yield ...", "yield is not supported", unparsable = false))
    case _: JavaSwitch => Seq(S.Unsupported("switch (...)", "switch statements are not supported", unparsable = false))
    case _: JavaForEach => Seq(S.Unsupported("for (... : ...)", "Enhanced for loops are not supported", unparsable = false))
    case other @ (_: JavaThrow | _: JavaTry | _: JavaBreak | _: JavaContinue) =>
      Seq(S.Unsupported(text(other), "Unsupported Java statement", unparsable = false))
  }

  /** An expression used as a statement: increments and assignments assign, other expressions are evaluated. */
  private def expressionStatement(value: JavaExpression, scope: Scope): Seq[NeutralStatement] = value match {
    case JavaUpdate(_, target, increment, _) if isAssignable(target) =>
      Seq(assign(target, E.Binary(if increment then NeutralOperator.Plus else NeutralOperator.Minus, expression(target, scope), E.Literal("1")), scope))
    case JavaAssignmentExpression(_, target, None, assigned) => Seq(assign(target, expression(assigned, scope), scope))
    case JavaAssignmentExpression(_, target, Some(operator), assigned) => Seq(assign(target, compoundValue(target, operator, assigned, scope), scope))
    case other => Seq(S.Evaluate(expression(other, scope)))
  }

  private def isAssignable(target: JavaExpression): Boolean = target match {
    case _: JavaName | _: JavaThis | _: JavaFieldAccess | _: JavaSubscript => true
    case _ => false
  }

  private def assign(target: JavaExpression, value: NeutralExpression, scope: Scope): NeutralStatement = target match {
    case JavaSubscript(_, receiver, index) => S.AssignIndex(expression(receiver, scope), expression(index, scope), value)
    case other => names(other).map(qualified(_, scope)) match {
      case Some(E.Name(name)) => S.Assign(name, None, value)
      case Some(E.Member(receiver, name)) => S.AssignMember(receiver, name, value)
      case _ => S.Unsupported(s"${text(other)} = ...", "Unsupported assignment target", unparsable = false)
    }
  }

  private def compoundValue(target: JavaExpression, operator: JavaBinaryOperator, value: JavaExpression, scope: Scope): NeutralExpression =
    operator match {
      case JavaBinaryOperator.Remainder if divisionOperand(target, scope) != DivisionOperand.Floating && divisionOperand(value, scope) == DivisionOperand.Floating =>
        E.Unsupported("Java integer compound remainder with a floating-point divisor", Some(value.span))
      case JavaBinaryOperator.Remainder => remainder(target, value, scope)
      case JavaBinaryOperator.Divide =>
        if divisionOperand(target, scope) != DivisionOperand.Floating && divisionOperand(value, scope) == DivisionOperand.Floating then
          E.Unsupported("Java integer compound division with a floating-point or unknown divisor", Some(value.span))
        else division(target, value, scope) match {
          case unsupported: E.Unsupported => unsupported.copy(origin = Some(value.span))
          case quotient => quotient
        }
      case other => expressionValue(JavaBinary(target.span, target, other, value), scope)
    }

  /** A counting `for` declares one counter, compares it with a bound (`<`, `<=`, `>`, `>=`) and changes it by a
    * whole-number literal in the direction of the bound, without the body assigning the counter or a name in the bound.
    * It becomes a fixed repetition, a counting loop or a stepped while loop ([[NeutralStatement.countingLoop]]); the
    * counter is observed only in the body, as Java scopes it to the loop. Calls are assumed not to change the bound.
    * Any other loop whose updates are assignments runs its initialisation and then a while loop that ends with the
    * updates.
    */
  private def forLoop(loop: JavaFor, scope: Scope): Seq[NeutralStatement] = {
    def isUpdate(value: JavaExpression): Boolean = value match {
      case JavaUpdate(_, target, _, _) => isAssignable(target)
      case _: JavaAssignmentExpression => true
      case _ => false
    }
    countingLoop(loop, scope).getOrElse {
      if loop.update.forall(isUpdate) then {
        val inner = loop.init.foldLeft(scope) {
          case (current, declaration: JavaVariableDeclaration) => current.withLocal(declaration)
          case (current, _) => current
        }
        S.loopWithUpdate(statements(loop.init, scope), loop.condition.map(expression(_, inner)).getOrElse(E.Literal("True")),
          block(loop.body, inner), loop.update.flatMap(update => statement(JavaExpressionStatement(update.span, update), inner)))
      } else Seq(S.Unsupported("for (...)", "For-loop updates must be assignments or increments", unparsable = false))
    }
  }

  private val comparisons = Set(JavaBinaryOperator.Less, JavaBinaryOperator.LessEqual, JavaBinaryOperator.Greater, JavaBinaryOperator.GreaterEqual)

  private def countingLoop(loop: JavaFor, scope: Scope): Option[Seq[NeutralStatement]] = loop match {
    case JavaFor(_, Vector(declaration @ JavaVariableDeclaration(_, counter, _, Some(start), _)),
        Some(JavaBinary(_, JavaName(_, compared), comparison, limit)), Vector(update), body)
        if compared == counter && comparisons(comparison) =>
      def literal(value: JavaExpression): Option[Int] = E.wholeNumber(expression(value, scope))
      val step = update match {
        case JavaUpdate(_, JavaName(_, `counter`), increment, _) => Some(if increment then 1 else -1)
        case JavaAssignmentExpression(_, JavaName(_, `counter`), Some(JavaBinaryOperator.Plus), amount) => literal(amount)
        case JavaAssignmentExpression(_, JavaName(_, `counter`), Some(JavaBinaryOperator.Minus), amount) => literal(amount).map(-_)
        case JavaAssignmentExpression(_, JavaName(_, `counter`), None,
            JavaBinary(_, JavaName(_, `counter`), operator @ (JavaBinaryOperator.Plus | JavaBinaryOperator.Minus), amount)) =>
          literal(amount).map(value => if operator == JavaBinaryOperator.Plus then value else -value)
        case _ => None
      }
      val ascending = comparison == JavaBinaryOperator.Less || comparison == JavaBinaryOperator.LessEqual
      val stable = !assigned(body).exists(name => name == counter || mentions(limit, name))
      step.filter(value => value != 0 && (value > 0) == ascending && stable).map { value =>
        val bound = expression(limit, scope)
        val stop = comparison match {
          case JavaBinaryOperator.LessEqual => E.offset(bound, 1)
          case JavaBinaryOperator.GreaterEqual => E.offset(bound, -1)
          case _ => bound
        }
        copiedCounter(counter, body, scope) match {
          // The printer's form of a loop over a variable declared before it, which keeps its last value afterwards.
          case Some((variable, rest)) =>
            S.countingLoop(variable, expression(start, scope), stop, value, statements(rest, scope), counterObserved = true)
          case None =>
            S.countingLoop(counter, expression(start, scope), stop, value, block(body, scope.copy(locals = scope.locals.updated(counter, declaration))),
              counterObserved = mentions(body, counter), typeHint = Some(parsedType(declaration.javaType)))
        }
      }
    case _ => None
  }

  /** A body that starts by copying the counter into a declared variable (`i = i2;`) and uses the counter nowhere else:
    * the variable and the rest of the body. Java cannot count with a variable declared before the loop and leave it at
    * its last value, so the printer counts with a fresh counter and copies it.
    */
  private def copiedCounter(counter: String, body: JavaBlock, scope: Scope): Option[(String, Seq[JavaStatement])] =
    body.statements match {
      case JavaAssignment(_, JavaName(_, variable), None, JavaName(_, `counter`)) +: rest
          if variable != counter && !rest.exists(mentions(_, counter)) && !rest.exists(assigned(_).contains(variable)) &&
            (scope.locals.contains(variable) || scope.module.exists(module => fieldTypes.contains(module -> variable))) =>
        Some((variable, rest))
      case _ => None
    }

  /** The variable a target assigns: `x`, `this.x` and `xs[i]` assign `x`, `x` and `xs`. */
  private def assignedName(target: JavaExpression): Option[String] = target match {
    case JavaName(_, name) => Some(name)
    case JavaFieldAccess(_, _, name) => Some(name)
    case JavaSubscript(_, receiver, _) => assignedName(receiver)
    case _ => None
  }

  /** Names a statement assigns, including increments. */
  private def assigned(node: GenericAstElement): Set[String] = node.subtree.flatMap {
    case JavaAssignment(_, target, _, _) => assignedName(target)
    case JavaAssignmentExpression(_, target, _, _) => assignedName(target)
    case JavaUpdate(_, target, _, _) => assignedName(target)
    case _ => None
  }.toSet

  // Expressions

  private def expression(value: JavaExpression, scope: Scope): NeutralExpression = located(value) {
    expressionValue(value, scope) match {
      case unsupported: E.Unsupported => unsupported.copy(origin = unsupported.origin.orElse(Some(value.span)))
      case index: E.Index => index.copy(origin = index.origin.orElse(Some(value.span)))
      case other => other
    }
  }

  private enum DivisionOperand { case Int32, PossiblyWidened, Floating, Unknown }
  import DivisionOperand.*

  private def width(javaType: JavaType): DivisionOperand = javaType match {
    case JavaType.Primitive.Byte | JavaType.Primitive.Short | JavaType.Primitive.Int => Int32
    case JavaType.Primitive.Long => PossiblyWidened
    case JavaType.Primitive.Double | JavaType.Primitive.Float => Floating
    case _ => Unknown
  }

  private def promoted(kinds: Seq[DivisionOperand]): DivisionOperand =
    if kinds.contains(Floating) then Floating
    else if kinds.isEmpty || kinds.contains(Unknown) then Unknown
    else PossiblyWidened

  private def returnWidth(path: Seq[String], values: Seq[JavaExpression], scope: Scope): DivisionOperand = {
    val currentClass = scope.owner.map(_.name).orElse(scope.module)
    val receiverClass = path.dropRight(1) match {
      case Seq() | Seq("this") => currentClass
      case Seq(receiver) => Some(scope.locals.get(receiver).fold(receiver)(_.javaType.spelling))
      case _ => None
    }
    val returns = programMethods.filter((owner, method) => method.name == path.last && method.parameters.size == values.size &&
      (receiverClass.contains(owner) || (path.size == 1 && owner.isEmpty))).flatMap(_._2.returnType).map(width).distinct
    if returns.nonEmpty then returns match {
      case Seq(only) => only
      case _ => Unknown
    } else path.mkString(".").stripPrefix("java.lang.") match {
      case "Math.sqrt" | "Math.pow" | "Math.floor" | "Math.random" | "Double.parseDouble" => Floating
      case "Integer.parseInt" => Int32
      case "Math.abs" | "Math.max" | "Math.min" => promoted(values.map(divisionOperand(_, scope)))
      case _ => Unknown
    }
  }

  private def isIntegral(javaType: JavaType): Boolean = javaType match {
    case JavaType.Primitive.Byte | JavaType.Primitive.Short | JavaType.Primitive.Int | JavaType.Primitive.Long => true
    case _ => false
  }

  private def isFractional(javaType: JavaType): Boolean = javaType == JavaType.Primitive.Double || javaType == JavaType.Primitive.Float

  private def divisionOperand(value: JavaExpression, scope: Scope): DivisionOperand = value match {
    case JavaLiteral(_, JavaLiteralKind.Integer, raw) => if raw.toIntOption.isDefined then Int32 else PossiblyWidened
    case JavaLiteral(_, JavaLiteralKind.Decimal, _) => Floating
    case JavaCast(_, javaType, _) if isFractional(javaType) => Floating
    case JavaCast(_, javaType, _) if isIntegral(javaType) => PossiblyWidened
    case JavaParenthesized(_, inner) => divisionOperand(inner, scope)
    case JavaUnary(_, operator @ (JavaUnaryOperator.Plus | JavaUnaryOperator.Negate), inner) =>
      val kind = divisionOperand(inner, scope)
      if kind == Int32 && operator == JavaUnaryOperator.Negate && !inner.isInstanceOf[JavaLiteral] then PossiblyWidened else kind
    case _: JavaName | _: JavaFieldAccess | _: JavaThis => names(value).fold(Unknown) { path =>
      val owner = scope.owner.map(_.name).orElse(scope.module)
      val receiver = path.dropRight(1) match {
        case Seq() | Seq("this") => owner
        case Seq(name) => Some(scope.locals.get(name).fold(name)(_.javaType.spelling))
        case _ => None
      }
      val local = if path.size == 1 then scope.locals.get(path.head).map(declaration => width(declaration.javaType)) else None
      local.orElse(receiver.flatMap(cls => fieldTypes.get(cls -> path.last)).map(width)).getOrElse(Unknown)
    }
    case JavaMethodCall(_, None, name, values, _) => returnWidth(Seq(name), values, scope)
    case JavaMethodCall(_, Some(receiver), name, values, _) => names(receiver).map(path => returnWidth(path :+ name, values, scope)).getOrElse(Unknown)
    case JavaBinary(_, left, JavaBinaryOperator.Plus | JavaBinaryOperator.Minus | JavaBinaryOperator.Times | JavaBinaryOperator.Divide |
        JavaBinaryOperator.Remainder, right) => promoted(Seq(divisionOperand(left, scope), divisionOperand(right, scope)))
    case _ => Unknown
  }

  private def division(left: JavaExpression, right: JavaExpression, scope: Scope): NeutralExpression = {
    def operand(value: JavaExpression): NeutralExpression = value match {
      case JavaLiteral(_, JavaLiteralKind.Decimal, raw) if raw.matches("[0-9]+\\.0") => E.Literal(raw.stripSuffix(".0"))
      case JavaCast(_, JavaType.Primitive.Double, inner) => expression(inner, scope)
      case other => expression(other, scope)
    }
    val dividend = operand(left)
    val divisor = operand(right)
    val quotient = E.Binary(NeutralOperator.Divide, dividend, divisor)
    (divisionOperand(left, scope), divisionOperand(right, scope)) match {
      case (Floating, _) | (_, Floating) =>
        if numericLiteral(divisor).exists(value => value.isFinite && value != 0) then quotient
        else E.Binary(NeutralOperator.Quotient, dividend, divisor)
      case (Int32, Int32) if E.wholeNumber(divisor).exists { denominator =>
        denominator != 0 && (denominator != -1 || E.wholeNumber(dividend).exists(_ != Int.MinValue))
      } => E.Call(Seq("int"), Seq(quotient))
      case _ => E.Unsupported("Java division with an unverified divisor or numeric range")
    }
  }

  /** The shared symbol of a Java operator (`&&` is `and`), if it has a shared meaning. */
  private def shared(symbol: String): Option[NeutralOperator] = NeutralOperator.bySymbol(JavaSpelling.operators.getOrElse(symbol, symbol))

  /** The type name of a cast, as the shared built-ins name it: every whole number is an `int`, every fraction a `double`. */
  private def castName(javaType: JavaType): String =
    if isIntegral(javaType) then "int" else if isFractional(javaType) then "double" else javaType.spelling

  private def expressionValue(value: JavaExpression, scope: Scope): NeutralExpression = value match {
    case JavaLiteral(_, JavaLiteralKind.Null, _) => E.NoneValue
    case JavaLiteral(_, JavaLiteralKind.Boolean, raw) => E.Literal(raw.capitalize)
    case JavaLiteral(_, _, raw) => E.Literal(raw)
    case JavaSubscript(_, receiver, index) => E.Index(expression(receiver, scope), expression(index, scope))
    // Arrays are lists: `new int[n]` holds n items of the type's default, as Java initializes them.
    // Arrays of arrays (nested initializers, several dimensions) have no shared form yet.
    case JavaArrayCreation(_, elementType, Vector(length), None) if !elementType.isInstanceOf[JavaType.ArrayOf] =>
      val element = parsedType(elementType)
      E.ListFilled(expression(length, scope), E.Literal(defaultItem(element)), Some(element))
    case JavaArrayCreation(_, JavaType.ArrayOf(element), Vector(), Some(JavaArrayInitializer(_, values)))
        if !element.isInstanceOf[JavaType.ArrayOf] && !values.exists(_.isInstanceOf[JavaArrayInitializer]) =>
      E.ListOf(values.map(expression(_, scope)), Some(parsedType(element)))
    // `{a, b}` initializes a declared array; the declaration gives the item type.
    case JavaArrayInitializer(_, values) if !values.exists(_.isInstanceOf[JavaArrayInitializer]) => E.ListOf(values.map(expression(_, scope)))
    case JavaNew(span, JavaType.Named("ArrayList" | "java.util.ArrayList"), arguments) =>
      expressionValue(JavaNew(span, JavaType.ListOf("ArrayList", None), arguments), scope)
    case JavaNew(_, JavaType.ListOf(_, elementType), arguments) =>
      val element = elementType.map(parsedType)
      arguments.map(expression(_, scope)) match {
        // The capacity of a new list does not change its items.
        case Seq() | Seq(E.Literal(_)) => E.ListOf(Nil, element)
        case Seq(list: E.ListOf) => list.copy(element = element.orElse(list.element))
        case Seq(list: E.ListFilled) => list.copy(element = element.orElse(list.element))
        case _ => E.Unsupported("new ArrayList<>(...) copying a list")
      }
    // `Main.count` reads a module variable of the entry class.
    case JavaFieldAccess(_, JavaName(_, owner), name) if scope.module.contains(owner) && !scope.locals.contains(owner) =>
      qualified(Seq(owner, name), scope)
    case _: JavaName | _: JavaThis => qualified(names(value).get, scope)
    case JavaParenthesized(_, inner) => expression(inner, scope)
    case JavaCast(_, javaType, operand) =>
      JavaSpelling.cast(castName(javaType)).fold[NeutralExpression](E.Unsupported(s"(${javaType.spelling}) ..."))(
        builtin => E.Call(Seq(builtin), Seq(expression(operand, scope))))
    case JavaUnary(_, JavaUnaryOperator.Not, JavaMethodCall(_, Some(receiver), "equals", Vector(other), _)) =>
      E.Binary(NeutralOperator.NotEqual, expression(receiver, scope), expression(other, scope))
    case JavaUnary(_, JavaUnaryOperator.Not, JavaMethodCall(_, Some(receiver), "isEmpty", Vector(), _)) =>
      E.Binary(NeutralOperator.NotEqual, expression(receiver, scope), E.Literal("\"\""))
    case JavaUnary(_, operator, operand) => shared(operator.symbol).fold(
      E.Unsupported(text(value), reason = s"The operator ${operator.symbol} is not supported."))(E.Unary(_, expression(operand, scope)))
    case JavaBinary(_, left, JavaBinaryOperator.Divide, right) => division(left, right, scope)
    case JavaBinary(_, left, JavaBinaryOperator.Remainder, right) => remainder(left, right, scope)
    case JavaBinary(_, _, JavaBinaryOperator.UnsignedShiftRight, _) =>
      E.Unsupported("... >>> ...", reason = "The unsigned right shift >>> is not supported.")
    case JavaBinary(_, left, operator, right) => shared(operator.symbol).fold(
      E.Unsupported(text(value), reason = s"The operator ${operator.symbol} is not supported."))(E.Binary(_, expression(left, scope), expression(right, scope)))
    case JavaMethodCall(_, None, name, arguments, _) => call(Seq(name), arguments.map(expression(_, scope)), scope)
    // The Java printer spells text equality and emptiness with String methods (JavaSpelling).
    case JavaMethodCall(_, Some(receiver), "equals", Vector(other), _) => E.Binary(NeutralOperator.Equal, expression(receiver, scope), expression(other, scope))
    case JavaMethodCall(_, Some(receiver), "isEmpty", Vector(), _) => E.Binary(NeutralOperator.Equal, expression(receiver, scope), E.Literal("\"\""))
    case JavaMethodCall(_, Some(receiver), name, arguments, _) =>
      names(receiver) match {
        // A method of a static field's value, e.g. `items.add(3)` on a list field of the class.
        case Some(Seq(field)) if !scope.locals.contains(field) && scope.owner.exists(_.fields.get(field).exists(_.isStatic)) =>
          E.MethodCall(expression(receiver, scope), name, arguments.map(expression(_, scope)))
        case Some(path) => call(path :+ name, arguments.map(expression(_, scope)), scope)
        case None => E.MethodCall(expression(receiver, scope), name, arguments.map(expression(_, scope)))
      }
    case JavaFieldAccess(_, receiver, name) => E.Member(expression(receiver, scope), name)
    case JavaNew(_, javaType, arguments) => E.Construct(javaType.spelling, arguments.map(expression(_, scope)))
    case JavaArrayCreation(_, elementType, _, _) => E.Unsupported(s"new ${elementType.spelling}[...]")
    case _: JavaArrayInitializer => E.Unsupported("{...}")
    case _: JavaConditional => E.Unsupported("... ? ... : ...")
    case _: JavaLambda => E.Unsupported("(...) -> ...")
    case _: JavaSwitchExpression => E.Unsupported("switch (...) { ... }")
    case JavaMethodReference(_, _, name) => E.Unsupported(s"...::$name")
    case unsupported: JavaUnsupportedExpression => E.Unsupported(text(unsupported), reason = unsupported.reason)
    case other @ (_: JavaCallOnValue | _: JavaAssignmentExpression | _: JavaUpdate) => E.Unsupported(text(other))
  }

  /** The dotted path of a name, `this` or a member of them, e.g. `this.pen.color`. */
  private def names(value: JavaExpression): Option[Seq[String]] = value match {
    case JavaName(_, name) => Some(Seq(name))
    case JavaThis(_) => Some(Seq("this"))
    case JavaFieldAccess(_, receiver, name) => names(receiver).map(_ :+ name)
    case _ => None
  }

  /** Resolves implicit `this`, the module qualifier and `this.` prefixes of a dotted path. */
  private def qualified(fullPath: Seq[String], scope: Scope): NeutralExpression = {
    val location = fullPath.init
    val name = fullPath.last
    if location.headOption == scope.module && location.nonEmpty && scope.locals.contains(name) then
      throw ProgrammingConversionException.unsupported(s"The local variable $name hides a module field with the same name.")
    val path = fullPath.dropWhile(part => scope.module.contains(part) && location.nonEmpty)
    path match {
      case Seq("this") => E.Self
      case Seq(only) if !scope.locals.contains(only) && scope.owner.exists(_.fields.get(only).exists(_.isStatic)) =>
        E.Member(E.Name(scope.owner.get.name), only)
      case Seq(only) if !scope.locals.contains(only) && scope.owner.exists(owner => owner.fields.contains(only) && !owner.isStatic) => E.Member(E.Self, only)
      case Seq(only) => E.Name(only)
      case head +: rest => rest.foldLeft[NeutralExpression](if head == "this" then E.Self else E.Name(head))(E.Member(_, _))
    }
  }

  private def call(rawPath: Seq[String], arguments: Seq[NeutralExpression], scope: Scope): NeutralExpression = {
    val path = (if rawPath.size > 1 && scope.module.contains(rawPath.head) then rawPath.tail else rawPath)
      .mkString(".").stripPrefix("java.lang.").split('.').toSeq
    (path, arguments) match {
      case (Seq("List", "of") | Seq("Arrays", "asList") | Seq("java", "util", "List", "of"), items) => E.ListOf(items)
      case (Seq("Collections", "nCopies"), Seq(length, value)) => E.ListFilled(length, value)
      // The arithmetic helper is a dependency: its calls are the shared operators unless the program defines its own class.
      case (Seq("WorkbookMath", method), Seq(left, right)) if KnownDependencies.arithmeticMethods.contains(method) &&
          !programClasses.exists(_.name == "WorkbookMath") =>
        E.Binary(NeutralOperator.bySymbol(KnownDependencies.arithmeticMethods(method)).get, left, right)
      // The Java printer spells Python's floor division and power with java.lang.Math.
      case (Seq("Math", "floor"), Seq(E.Binary(NeutralOperator.Divide, left, right))) => E.Binary(NeutralOperator.FloorDivide, left, right)
      case (Seq("Math", "floor"), Seq(truncated @ E.Call(Seq("int"), Seq(_)))) => truncated
      case (Seq("Math", "pow"), Seq(base, exponent)) => E.Binary(NeutralOperator.Power, base, exponent)
      // Library helpers are printed as static methods of their dependency class.
      case (qualifiedPath, _) if KnownDependencies.functionForJavaCall(qualifiedPath).nonEmpty =>
        E.Call(Seq(KnownDependencies.functionForJavaCall(qualifiedPath).get), arguments)
      case (qualifiedPath, _) if JavaSpelling.calls.contains(qualifiedPath) => E.Call(Seq(JavaSpelling.calls(qualifiedPath)), arguments)
      // Other java.lang.Math methods have no shared built-in; a plain call would print as an unimported `math.…`.
      case (Seq("Math", name), _) => E.Unsupported(s"Math.$name(...)")
      case (Seq(name), _) if !scope.locals.contains(name) && scope.owner.exists(_.methods.contains(name)) =>
        val owner = scope.owner.get
        if owner.methods(name) then E.Call(Seq(owner.name, name), arguments)
        else if owner.isStatic then throw IllegalArgumentException(s"Instance method '$name' needs an object.")
        else E.MethodCall(E.Self, name, arguments)
      case _ => E.Call(path, arguments)
    }
  }

  /** The value Java gives a new array item of `element` type. */
  private def defaultItem(element: NeutralType): String = element match {
    case NeutralType.Integer | NeutralType.Numeric => "0"
    case NeutralType.Boolean => "False"
    case NeutralType.Text => throw ProgrammingConversionException.unsupported("New String arrays hold null items, which have no shared form. Initialize them with {...}.")
    case _ => throw ProgrammingConversionException.unsupported("Arrays of this item type need their items, for example {a, b}.")
  }

  private def parsedType(value: JavaType): NeutralType = unsupportedType(value) match {
    case Some(reason) if !value.isInstanceOf[JavaType.ArrayOf] && !value.isInstanceOf[JavaType.ListOf] =>
      throw ProgrammingConversionException.unsupported(reason)
    case _ => value match {
      case JavaType.ArrayOf(element) => NeutralType.ListOf(parsedType(element))
      case JavaType.ListOf(_, element) => NeutralType.ListOf(element.fold(NeutralType.AnyValue)(parsedType))
      case JavaType.Primitive.Short | JavaType.Primitive.Int | JavaType.Primitive.Long => NeutralType.Integer
      case JavaType.Primitive.Float | JavaType.Primitive.Double => NeutralType.Numeric
      case JavaType.Primitive.Boolean => NeutralType.Boolean
      case JavaType.Primitive.Byte | JavaType.Primitive.Char => throw ProgrammingConversionException.unsupported(unsupportedType(value).get)
      case JavaType.Text => NeutralType.Text
      case JavaType.Void => NeutralType.Unit
      case JavaType.Named(name) => name match {
        case "Object" => NeutralType.AnyValue
        // Boxed items of generic lists.
        case "Integer" | "Long" | "Short" => NeutralType.Integer
        case "Double" | "Float" => NeutralType.Numeric
        case "Boolean" => NeutralType.Boolean
        case "Date" | "LocalDate" => NeutralType.Date
        case other => NeutralType.Named(other)
      }
    }
  }
}

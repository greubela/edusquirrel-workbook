package it.evadid.vm.conversion.scalacode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.binding.TypeEvidence
import it.evadid.vm.conversion.cfamily.NumericWidth
import it.evadid.vm.conversion.intrinsics.{OperatorIntrinsics, SharedOperations}
import it.evadid.vm.conversion.layer.{GenericAstElement, Program}
import it.evadid.vm.conversion.layer.Phase.Adjusted
import it.evadid.vm.conversion.neutral.{NeutralCollectionOperation, NeutralCountingHead, NeutralExpression, NeutralFunctionKind, NeutralOperator, NeutralParameter,
  NeutralProgram, NeutralStatement, NeutralType}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.conversion.scalacode.ScalaTypeLowering.Collection
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.types.StringLiteral

/** Scala's lowering: its Adjusted syntax tree (after [[NormalizeScala]] and [[AdjustScalaUnsupported]]) becomes the
  * language-neutral [[NeutralProgram]], module by module ([[module]], with the whole program's facts), then joined
  * ([[joined]]).
  *
  *  - A module is read like Python's: its functions, its variables and its classes in order. The function marked `@main`
  *    is a function the program calls last.
  *  - A class is one of the shared tree with its companion object, whose members are static. Its constructor is the code
  *    Scala runs for a new object: the superclass's constructor, the parameters that are attributes, then the class
  *    body's values and statements that depend on them ([[ScalaClassLowering]]).
  *  - `name(…)` is a call, or an item where `name` is a variable or attribute; `x.name` an attribute where a class of the
  *    program has one so named, else a method called without parentheses.
  *  - `/`, `%` of whole numbers and `+=` follow from the operands' types ([[ScalaExpressionTypes]]), the overflow
  *    Python's numbers leave out reported ([[ScalaNumberModel]]).
  */
private[conversion] object ScalaToNeutral {
  /** A module's statements in order, and the function it starts with. */
  final case class Part(statements: Vector[NeutralStatement], start: Option[String])

  def module(texts: Map[ModuleId, String], program: Program[ScalaUnit[Adjusted]], facts: ScalaProgramFacts): Part =
    new ScalaToNeutral(texts, program, facts).part

  /** The modules' statements in their order, then the call of the first start. */
  def joined(parts: Vector[Part]): NeutralProgram =
    NeutralProgram(parts.flatMap(_.statements) ++ parts.flatMap(_.start).headOption.map(name => S.Evaluate(E.Call(Seq(name), Nil))))
}

private final class ScalaToNeutral(texts: Map[ModuleId, String], program: Program[ScalaUnit[Adjusted]], facts: ScalaProgramFacts) {
  private val types = ScalaExpressionTypes(facts)

  private val statements: Vector[ScalaStatement[Adjusted]] = program.globalCode.flatMap(_.statements)

  private def text(node: ScalaAstElement[?]): String = node.span.relativeText(texts(node.origin.module))

  private def lowered(value: ScalaType): NeutralType = ScalaTypeLowering.erased(value)

  /** What the lowering knows where it reads: the class whose code it is, whether that is its companion's, and the
    * variables of the function with their types (none where the source shows none).
    */
  private final case class Scope(owner: Option[String] = None, isStatic: Boolean = false, locals: Map[String, Option[ScalaType]] = Map.empty) {
    def declaring(name: String, scalaType: Option[ScalaType]): Scope = copy(locals = locals.updated(name, scalaType))

    def declaring(parameters: Seq[ScalaParameter[Adjusted]]): Scope =
      parameters.foldLeft(this)((scope, parameter) => scope.declaring(parameter.name, Some(parameter.scalaType)))

    def declaring(statement: ScalaStatement[Adjusted]): Scope = statement match {
      case variable: ScalaVariableDef[Adjusted] => declaring(variable.name, variable.scalaType.orElse(variable.value.flatMap(typeOf(_, this))))
      case _ => this
    }

    /** The locals whose type is known. */
    lazy val typed: Map[String, ScalaType] = locals.collect { case (name, Some(known)) => name -> known }

    /** Whether `name` is an attribute the class's code names alone. */
    def attribute(name: String): Option[(String, ScalaMemberFacts)] =
      if locals.contains(name) then None else owner.flatMap(facts.attribute(_, name)).filter((_, found) => found.isStatic == isStatic)

    def method(name: String, arity: Int): Option[(String, ScalaMemberFacts)] =
      if locals.contains(name) then None else owner.flatMap(facts.method(_, name, arity)).filter((_, found) => found.isStatic == isStatic)

    /** Whether `name` is a variable of the function or the module here. */
    def isVariable(name: String): Boolean = locals.contains(name) || facts.variables.contains(name)
  }

  private def typeOf(value: ScalaExpression[Adjusted], scope: Scope): Option[ScalaType] = types.of(value, scope.typed, scope.owner)

  private def width(value: ScalaExpression[Adjusted], scope: Scope): NumericWidth = types.width(value, scope.typed, scope.owner)

  private def collection(value: ScalaExpression[Adjusted], scope: Scope): Option[Collection] =
    typeOf(value, scope).flatMap(ScalaTypeLowering.collectionOf).map(_._1)

  lazy val part: ScalaToNeutral.Part = {
    val classes = statements.collect { case owner: ScalaClassDef[Adjusted] => owner }
    val start = statements.collectFirst { case function: ScalaFunctionDef[Adjusted] if function.annotations.contains(ScalaAnnotation.Main) => function.name }
    ScalaToNeutral.Part(statements.flatMap {
      // A companion object is part of its class.
      case companion: ScalaClassDef[Adjusted] if companion.kind == ScalaClassKind.Object && classes.exists(owner => owner.kind == ScalaClassKind.Class && owner.name == companion.name) => Nil
      case owner: ScalaClassDef[Adjusted] => located(owner, Seq(classDef(owner, classes.find(other => other.kind == ScalaClassKind.Object && other.name == owner.name))))
      case function: ScalaFunctionDef[Adjusted] => located(function, Seq(functionDef(function, NeutralFunctionKind.Function, Scope())))
      case variable: ScalaVariableDef[Adjusted] => located(variable, Seq(S.Declare(variable.name, variable.scalaType.map(lowered),
        variable.value.map(expression(_, Scope())))))
      case other => located(other, statement(other, Scope()))
    }, start)
  }

  /** `lowered` with `node`'s place where the statements have none, and its text for an unsupported one. */
  private def located(node: ScalaStatement[Adjusted], statements: Seq[NeutralStatement]): Seq[NeutralStatement] = statements.map {
    case unsupported: S.Unsupported => unsupported.copy(source = if unsupported.source.isEmpty then text(node) else unsupported.source,
      origin = unsupported.origin.orElse(Some(node.location)), definition = unsupported.definition.orElse(node.asDefinition.filterNot(_ => node.isInstanceOf[ScalaVariableDef[?]])))
    case function: S.FunctionDef => function.copy(origin = function.origin.orElse(Some(node.location)))
    case loop: S.ForEach => loop.copy(origin = Some(node.location))
    case other => S.located(other, node.location)
  }

  private def unsupported(reason: UnsupportedReason, unparsable: Boolean = false): NeutralStatement = S.Unsupported("", reason, unparsable)

  /** The value Scala starts an attribute without one with. */
  private def startingValue(declared: ScalaType): NeutralExpression = TypeEvidence.defaultItem(lowered(declared)).fold(E.NoneValue)(E.Literal(_))

  // Definitions

  private def functionDef(function: ScalaFunctionDef[Adjusted], kind: NeutralFunctionKind, scope: Scope): S.FunctionDef =
    S.FunctionDef(function.name, parameters(function.parameters), function.returnType.filter(_ != ScalaType.Unit).map(lowered),
      block(function.statements, scope.declaring(function.parameters)), kind, Some(function.location),
      visibility = ScalaProgramFacts.visibility(function.modifiers), marksOverriding = function.modifiers.contains(ScalaModifier.Override))

  private def parameters(values: Seq[ScalaParameter[Adjusted]]): Seq[NeutralParameter] =
    values.map(parameter => NeutralParameter(parameter.name, Some(lowered(parameter.scalaType))))

  /** A class with its companion object, or an object alone as a class of static members. */
  private def classDef(owner: ScalaClassDef[Adjusted], companion: Option[ScalaClassDef[Adjusted]]): NeutralStatement = {
    val members = (owner.members ++ companion.filterNot(_ eq owner).toSeq.flatMap(_.members)).filterNot(_.isTrivia)
    // A member without a shared form leaves the class without one, for that member's reason; text that did not parse stays text.
    members.collectFirst {
      case member: ScalaUnsupportedStatement => S.Unsupported("", member.reason, unparsable = false)
      case member: ScalaUnparsable[Adjusted] => S.Unsupported("", member.reason, unparsable = true)
    }.getOrElse {
      val statics = (if owner.kind == ScalaClassKind.Object then Some(owner) else companion).toVector.flatMap(_.members)
      val instance = if owner.kind == ScalaClassKind.Object then ScalaClassLowering(Vector.empty, Vector.empty) else instanceMembers(owner)
      val inStatic = Scope(Some(owner.name), isStatic = true)
      val staticFields = statics.collect { case variable: ScalaVariableDef[Adjusted] => S.Field(variable.name, variable.scalaType.map(lowered),
        variable.value.map(expression(_, inStatic)).orElse(variable.scalaType.map(startingValue)), isStatic = true,
        visibility = ScalaProgramFacts.visibility(variable.modifiers), origin = Some(variable.location))
      }
      val staticMethods = statics.collect { case method: ScalaFunctionDef[Adjusted] => functionDef(method, NeutralFunctionKind.StaticMethod, inStatic) }
      S.ClassDef(owner.name, instance.fields ++ staticFields, instance.methods ++ staticMethods, text(owner), ScalaProgramFacts.classVisibility(owner.modifiers),
        Some(owner.location), owner.parents.headOption.map(_.scalaType.spelling))
    }
  }

  /** The attributes and methods of a class's objects, its constructor first. */
  private final case class ScalaClassLowering(fields: Vector[S.Field], methods: Vector[S.FunctionDef])

  /** What a class's constructor has done up to a place in the class body: its attributes and its statements. */
  private final case class Constructing(fields: Vector[S.Field], body: Vector[NeutralStatement])

  private def instanceMembers(owner: ScalaClassDef[Adjusted]): ScalaClassLowering = {
    val inClass = Scope(Some(owner.name))
    val constructing = inClass.declaring(owner.parameters)
    val names = owner.parameters.map(_.name).toSet ++ owner.members.collect { case variable: ScalaVariableDef[Adjusted] => variable.name } ++
      owner.members.collect { case method: ScalaFunctionDef[Adjusted] => method.name }

    /** Whether `value` is the same for every object: it reads no parameter and nothing of the object, and calls nothing after a statement ran. */
    def isConstant(value: ScalaExpression[Adjusted], ran: Boolean): Boolean = !value.subtree.exists {
      case ScalaName(_, name) => names(name) || facts.attribute(owner.name, name).nonEmpty
      case ScalaCall(_, None, name, _, _, _) => names(name) || ran && !facts.classes.contains(name) && ScalaTypeLowering.collection(name).isEmpty
      case _: ScalaThis[?] | _: ScalaSuper[?] => true
      case _ => false
    }

    def field(name: String, scalaType: Option[ScalaType], modifiers: Vector[ScalaModifier], node: ScalaAstElement[Adjusted]) =
      S.Field(name, scalaType.map(lowered), None, visibility = ScalaProgramFacts.visibility(modifiers), origin = Some(node.location))

    val superclass = owner.parents.headOption.map(parent => S.Evaluate(E.ConstructSuper(parent.arguments.map(expression(_, constructing))), Some(parent.location)))
    // A parameter the methods read is an attribute of the class, unless its superclass has one of that name, which is the same value.
    val kept = ScalaProgramFacts.kept(owner).filterNot(parameter => facts.attribute(owner.name, parameter.name).exists(_._1 != owner.name))
    val attributes = owner.parameters.filter(_.attribute.nonEmpty).map(parameter => parameter -> parameter.modifiers) ++ kept.map(_ -> Vector(ScalaModifier.Private))
    val started = Constructing(attributes.map((parameter, modifiers) => field(parameter.name, Some(parameter.scalaType), modifiers, parameter)),
      attributes.map((parameter, _) => S.AssignMember(E.Self, parameter.name, E.Name(parameter.name), Some(parameter.location))))
    val parameterCount = started.body.size
    val constructed = owner.members.foldLeft(started) {
      case (done, _: ScalaFunctionDef[Adjusted]) => done
      case (done, variable: ScalaVariableDef[Adjusted]) =>
        val declared = field(variable.name, variable.scalaType, variable.modifiers, variable)
        variable.value match {
          case None => done.copy(fields = done.fields :+ declared.copy(initial = variable.scalaType.map(startingValue)))
          case Some(value) if isConstant(value, done.body.size > parameterCount) => done.copy(fields = done.fields :+ declared.copy(initial = Some(expression(value, inClass))))
          case Some(value) =>
            val built = expression(value, constructing)
            Constructing(done.fields :+ (if variable.scalaType.nonEmpty then declared else declared.copy(assigned = Some((built, parameters(owner.parameters))))),
              done.body ++ located(variable, Seq(S.AssignMember(E.Self, variable.name, built))))
        }
      case (done, ScalaBlockStatement(_, body)) => done.copy(body = done.body ++ block(body.statements, constructing))
      case (done, other) => done.copy(body = done.body ++ located(other, statement(other, constructing)))
    }
    val hasConstructor = owner.parameters.nonEmpty || constructed.body.exists(!_.isInstanceOf[S.Comment]) || owner.parents.exists(_.arguments.nonEmpty)
    val constructor = Option.when(hasConstructor)(S.FunctionDef(owner.name, parameters(owner.parameters), None, superclass.toSeq ++ constructed.body,
      NeutralFunctionKind.Constructor, Some(owner.location)))
    ScalaClassLowering(constructed.fields, constructor.toVector ++ owner.members.collect {
      case method: ScalaFunctionDef[Adjusted] => functionDef(method, NeutralFunctionKind.Method, inClass)
    })
  }

  // Statements

  /** Variables extend the scope of the statements that follow them. */
  private def block(values: Seq[ScalaStatement[Adjusted]], scope: Scope): Seq[NeutralStatement] =
    values.foldLeft((Vector.empty[NeutralStatement], scope)) { case ((done, current), value) =>
      (done ++ located(value, statement(value, current)), current.declaring(value))
    }._1

  private def statement(value: ScalaStatement[Adjusted], scope: Scope): Seq[NeutralStatement] = value match {
    case ScalaComment(_, comment) => Seq(S.Comment(comment))
    case _: ScalaImport[Adjusted] | _: ScalaPackage[Adjusted] => Nil
    case node: ScalaUnparsable[Adjusted] => Seq(unsupported(node.reason, unparsable = true))
    case node: ScalaUnsupportedStatement => Seq(unsupported(node.reason))
    case _: ScalaFunctionDef[Adjusted] => Seq(unsupported(UnsupportedReason.NestedFunctions))
    case _: ScalaClassDef[Adjusted] => Seq(unsupported(UnsupportedReason.ClassMember))
    case _: ScalaBlockStatement[Adjusted] => Seq(unsupported(UnsupportedReason.NestedBlocks))
    case ScalaVariableDef(_, _, name, _, declared, Some(assigned), _, _) => Seq(S.Assign(name, declared.map(lowered), expression(assigned, scope)))
    case ScalaVariableDef(_, _, name, _, declared, None, _, _) => Seq(S.Declare(name, declared.map(lowered)))
    case ScalaAssignment(_, target, assigned) => Seq(assign(target, expression(assigned, scope), scope))
    case compound: ScalaCompoundAssignment[Adjusted] => Seq(changed(compound, scope))
    case ScalaExpressionStatement(_, evaluated) => Seq(S.Evaluate(expression(evaluated, scope)))
    case ScalaIf(_, condition, thenBlock, elseBlock) =>
      Seq(S.If(expression(condition, scope), block(thenBlock.statements, scope), elseBlock.toSeq.flatMap(body => block(body.statements, scope))))
    case loop@ScalaWhile(_, condition, body) => Seq(S.While(expression(condition, scope), block(body.statements, scope), Some(loop.location)))
    case loop: ScalaFor[Adjusted] => loop.generators.flatMap(forLoop(_, loop.body.statements, scope))
    case ScalaReturn(_, returned) => Seq(S.Return(returned.map(expression(_, scope))))
    case ScalaThrow(_, error) => Seq(S.Throw(expression(error, scope)))
    case attempt: ScalaTry[Adjusted] => Seq(S.Try(block(attempt.body.statements, scope), attempt.catches.map(clause => S.Handler(clause.scalaType.fold("")(_.spelling),
      clause.variable, block(clause.body.statements, clause.variable.fold(scope)(scope.declaring(_, clause.scalaType)))))))
  }

  private def assign(target: ScalaExpression[Adjusted], value: NeutralExpression, scope: Scope): NeutralStatement = target match {
    case ScalaParenthesized(_, inner) => assign(inner, value, scope)
    case ScalaMember(_, receiver, name) => S.AssignMember(expression(receiver, scope), name, value)
    case _ => expression(target, scope) match {
      case E.Name(name) => S.Assign(name, None, value)
      case E.Member(receiver, name) => S.AssignMember(receiver, name, value)
      case E.Index(receiver, index, _, _) => S.AssignIndex(receiver, index, value)
      case _ => S.Unsupported(s"${text(target)} = ...", UnsupportedReason.AssignmentTarget, unparsable = false)
    }
  }

  /** `target op= value`: where `target` is a collection, which has the method `op=`, the change it makes; else
    * `target = target op value`.
    */
  private def changed(compound: ScalaCompoundAssignment[Adjusted], scope: Scope): NeutralStatement = {
    val ScalaCompoundAssignment(origin, target, operator, value) = compound

    def call(name: String) = S.Evaluate(E.MethodCall(expression(target, scope), name, Seq(expression(value, scope))))

    (collection(target, scope), operator, value) match {
      case (Some(Collection.Map), "+", ScalaBinary(_, key, "->", item)) => S.AssignIndex(expression(target, scope), expression(key, scope), expression(item, scope))
      case (Some(Collection.Map), "-", _) => call("remove")
      case (Some(_), "+", _) => call("addOne")
      case (Some(_), "-", _) => call("subtractOne")
      case (Some(_), "++", _) => call("addAll")
      case (Some(_), "--", _) => call("subtractAll")
      case _ => OperatorIntrinsics.read(AppLanguage.Scala, operator) match {
        case Some(_) => assign(target, expression(ScalaBinary(origin, target, operator, value), scope), scope)
        case None => unsupported(UnsupportedReason.Operator(s"$operator="))
      }
    }
  }

  /** `for i <- a until b by s do` counts ([[NeutralStatement.countingLoop]]), as does a range from a variable; any other
    * collection's items are iterated, a dictionary's keys with `d.keys`.
    */
  private def forLoop(generator: ScalaGenerator[Adjusted], body: Vector[ScalaStatement[Adjusted]], scope: Scope): Seq[NeutralStatement] =
    ScalaRange.of(generator.collection) match {
      case Some(range) => counting(generator, range, body, scope)
      case None =>
        val (iterated, item) = generator.collection match {
          case ScalaMember(_, dict, "keys" | "keySet") => dict -> typeOf(dict, scope).flatMap(ScalaTypeLowering.collectionOf).flatMap(_._2.headOption)
          case ScalaCall(_, Some(dict), "keys" | "keySet", _, Vector(), _) => dict -> typeOf(dict, scope).flatMap(ScalaTypeLowering.collectionOf).flatMap(_._2.headOption)
          case other => other -> typeOf(other, scope).flatMap(known => if known == ScalaType("String") then Some(known) else ScalaTypeLowering.collectionOf(known).flatMap(_._2.headOption))
        }
        if iterated.eq(generator.collection) && collection(iterated, scope).contains(Collection.Map) then Seq(unsupported(UnsupportedReason.SeveralLoopVariables))
        else {
          val items = expression(iterated, scope)
          copied(generator.variable, body, scope) match {
            case Some((variable, rest)) => Seq(S.ForEach(variable, items, block(rest, scope)))
            case None => Seq(S.ForEach(generator.variable, items, block(body, scope.declaring(generator.variable, item))))
          }
        }
    }

  private def counting(generator: ScalaGenerator[Adjusted], range: ScalaRange[Adjusted], body: Vector[ScalaStatement[Adjusted]], scope: Scope): Seq[NeutralStatement] = {
    val step = range.step.fold(Option(1))(step => E.wholeNumber(expression(step, scope))).filter(_ != 0)
    // Scala computes the bounds once, before the first pass; the shared loop compares with them at every pass.
    val changed = body.flatMap(assigned).find(name => Seq(range.start, range.end).exists(mentions(_, name)))
    (step, changed) match {
      case (None, _) => Seq(unsupported(UnsupportedReason.RangeStep))
      case (_, Some(name)) => Seq(unsupported(UnsupportedReason.RangeBoundAssigned(name)))
      case (Some(step), None) =>
        val start = expression(range.start, scope)
        val end = expression(range.end, scope)
        val stop = if range.inclusive then E.offset(end, step.sign) else end
        val head = Some(NeutralCountingHead(!range.inclusive, step, E.wholeNumber(start).contains(0)))
        copied(generator.variable, body, scope) match {
          case Some((variable, rest)) => S.countingLoop(variable, start, stop, step, block(rest, scope), counterObserved = true, head = head)
          case None => S.countingLoop(generator.variable, start, stop, step, block(body, scope.declaring(generator.variable, Some(ScalaType("Int")))),
            counterObserved = body.exists(mentions(_, generator.variable)), typeHint = Some(NeutralType.Integer), head = head)
        }
    }
  }

  /** A body that starts by copying the loop's variable into one declared before the loop (`i = i2`) and uses it nowhere
    * else: that variable and the rest of the body, the writer's form of a loop over a variable that outlives it.
    */
  private def copied(counter: String, body: Vector[ScalaStatement[Adjusted]], scope: Scope): Option[(String, Vector[ScalaStatement[Adjusted]])] = body match {
    case ScalaAssignment(_, ScalaName(_, variable), ScalaName(_, `counter`)) +: rest
      if variable != counter && scope.isVariable(variable) && !rest.exists(mentions(_, counter)) && !rest.exists(assigned(_).contains(variable)) => Some((variable, rest))
    case _ => None
  }

  private def mentions(node: GenericAstElement, name: String): Boolean = node.subtree.exists {
    case ScalaName(_, `name`) => true
    case ScalaCall(_, None, `name`, _, _, _) => true
    case _ => false
  }

  /** The variables and attributes a node assigns. */
  private def assigned(node: GenericAstElement): Set[String] = node.subtree.flatMap {
    case ScalaAssignment(_, target, _) => ScalaPaths.of(target).map(_.last)
    case ScalaCompoundAssignment(_, target, _, _) => ScalaPaths.of(target).map(_.last)
    case _ => None
  }.toSet

  // Values

  private def expression(value: ScalaExpression[Adjusted], scope: Scope): NeutralExpression = expressionValue(value, scope) match {
    case unsupported: E.Unsupported => unsupported.copy(source = if unsupported.source.isEmpty then text(value) else unsupported.source,
      origin = unsupported.origin.orElse(Some(value.location)))
    case index: E.Index => index.copy(origin = index.origin.orElse(Some(value.location)))
    case other => other
  }

  private def unsupportedValue(reason: UnsupportedReason): NeutralExpression = E.Unsupported("", reason = reason)

  private def expressionValue(value: ScalaExpression[Adjusted], scope: Scope): NeutralExpression = value match {
    case node: ScalaUnsupportedExpression => unsupportedValue(node.reason)
    case ScalaLiteral(_, kind, raw) => kind match {
      case ScalaLiteralKind.Null => E.NoneValue
      case ScalaLiteralKind.Boolean => E.Literal(raw.capitalize)
      case ScalaLiteralKind.OtherNumber => ScalaNumberLiteral.read(raw).fold(unsupportedValue, (_, decimal) => E.Literal(decimal))
      case ScalaLiteralKind.Text if raw.startsWith("\"\"\"") => E.Literal(StringLiteral.quote(raw.stripPrefix("\"\"\"").stripSuffix("\"\"\"")))
      case ScalaLiteralKind.Character => E.Literal(StringLiteral.quote(StringLiteral.content(raw)))
      case _ => E.Literal(raw)
    }
    case ScalaName(_, name) => named(name, scope)
    case ScalaThis(_) => E.Self
    case ScalaSuper(_) => E.Super
    case ScalaParenthesized(_, inner) => expression(inner, scope)
    case ScalaMember(_, receiver, name) => member(receiver, name, scope)
    case ScalaCall(_, None, name, types, arguments, _) => call(name, types, arguments, scope)
    case ScalaCall(_, Some(receiver), name, types, arguments, _) => methodCall(receiver, name, types, arguments, scope)
    case ScalaApply(_, filling@ScalaCall(_, Some(ScalaName(_, owner)), "fill", _, sizes, _), Vector(item))
      if !scope.isVariable(owner) && ScalaTypeLowering.collection(owner).contains(Collection.List) => sizes.map(expression(_, scope)) match {
      case Seq(length) => E.ListFilled(length, expression(item, scope))
      case Seq(rows, columns) => E.ListTable(rows, columns, expression(item, scope))
      case _ => unsupportedValue(UnsupportedReason.Construct(s"${text(filling)}(...)"))
    }
    case ScalaApply(_, receiver, arguments) => applied(collection(receiver, scope), expression(receiver, scope), arguments, scope)
    case ScalaNew(_, constructed, arguments) => created(constructed, arguments, scope)
    case ScalaUnary(_, operator, operand) => E.Unary(shared(operator), expression(operand, scope))
    case ScalaBinary(_, left, "/", right) => division(left, right, scope)
    case ScalaBinary(_, left, "%", right) => remainder(left, right, scope)
    case ScalaBinary(_, _, "->", _) => unsupportedValue(UnsupportedReason.Operator("->"))
    // Scala joins only texts to what stands before them, so a value is made one: `i.toString + " "`.
    case ScalaBinary(_, ScalaMember(_, shown, "toString"), "+", right) if typeOf(right, scope).contains(ScalaType("String")) =>
      E.Binary(NeutralOperator.Plus, expression(shown, scope), expression(right, scope))
    case ScalaBinary(_, left, operator, right) => E.Binary(shared(operator), expression(left, scope), expression(right, scope))
  }

  /** The shared operator of a Scala operator the shared tree holds ([[ScalaUnsupported]]). */
  private def shared(symbol: String): NeutralOperator = OperatorIntrinsics.read(AppLanguage.Scala, symbol).get

  /** What a name alone means: a variable, an attribute of the current object or class, or a call without parentheses. */
  private def named(name: String, scope: Scope): NeutralExpression =
    if scope.locals.contains(name) then E.Name(name)
    else ownAttribute(name, scope).orElse(ownMethod(name, Nil, scope)).getOrElse(
      if !facts.variables.contains(name) && facts.functions.contains(name -> 0) then E.Call(Seq(name), Nil) else E.Name(name))

  private def ownAttribute(name: String, scope: Scope): Option[NeutralExpression] =
    scope.attribute(name).map((holder, found) => E.Member(if found.isStatic then E.Name(holder) else E.Self, name))

  private def ownMethod(name: String, arguments: Seq[NeutralExpression], scope: Scope): Option[NeutralExpression] =
    scope.method(name, arguments.size).map((holder, found) => if found.isStatic then E.Call(Seq(holder, name), arguments) else E.MethodCall(E.Self, name, arguments))

  /** `receiver.name`: an attribute where the receiver's class has one, or where that is unknown some class; else a method
    * called without parentheses, or a library's constant (`math.Pi`).
    */
  private def member(receiver: ScalaExpression[Adjusted], name: String, scope: Scope): NeutralExpression = {
    val isAttribute = owning(receiver, scope) match {
      case Some(owner) => facts.attribute(owner, name).nonEmpty || facts.method(owner, name, 0).isEmpty
      case None => typeOf(receiver, scope).isEmpty && facts.isAttribute(name)
    }
    val isConstant = library(receiver, scope).exists(path => SharedOperations.constant(AppLanguage.Scala, path :+ name).nonEmpty)
    if isAttribute || isConstant then E.Member(expression(receiver, scope), name) else methodCall(receiver, name, Vector.empty, Vector.empty, scope)
  }

  /** The class of the program `receiver` is an object of, or names. */
  private def owning(receiver: ScalaExpression[Adjusted], scope: Scope): Option[String] = (receiver match {
    case ScalaName(_, name) if !scope.isVariable(name) && scope.attribute(name).isEmpty => Some(name).filter(facts.classes.contains)
    case ScalaSuper(_) => scope.owner.flatMap(facts.classes.get).flatMap(_.superclass)
    case _ => None
  }).orElse(typeOf(receiver, scope).map(_.spelling).filter(facts.classes.contains))

  /** The path `receiver` names, where it is no value of the program: a library (`math`, `Turtle`). */
  private def library(receiver: ScalaExpression[Adjusted], scope: Scope): Option[Seq[String]] = ScalaPaths.of(receiver)
    .filter(path => path.head != "this" && !scope.isVariable(path.head) && scope.attribute(path.head).isEmpty && !facts.classes.contains(path.head))

  /** `name(…)`: an item of a variable or attribute, a new collection or object, else a function. */
  private def call(name: String, types: Vector[ScalaType], arguments: Vector[ScalaExpression[Adjusted]], scope: Scope): NeutralExpression =
    if scope.isVariable(name) then applied(collectionNamed(name, scope), E.Name(name), arguments, scope)
    else if ScalaTypeLowering.collection(name).nonEmpty && !facts.classes.contains(name) then
      newCollection(ScalaTypeLowering.collection(name).get, types, arguments, scope)
    else ownAttribute(name, scope).map(attribute => applied(collectionNamed(name, scope), attribute, arguments, scope)).getOrElse {
      val values = arguments.map(expression(_, scope))
      if types.nonEmpty then unsupportedValue(UnsupportedReason.ExplicitTypeArguments)
      else ownMethod(name, values, scope).getOrElse(called(Seq(name), values))
    }

  /** The collection the variable or attribute `name` holds, as far as the source shows it. */
  private def collectionNamed(name: String, scope: Scope): Option[Collection] = scope.locals.getOrElse(name, scope.attribute(name).map(_._2.scalaType)
    .getOrElse(facts.variables.get(name).flatten)).flatMap(ScalaTypeLowering.collectionOf).map(_._1)

  /** `value(…)`, where `value` is a collection of this `kind`, read as `read`: an item by its position or key, or whether a
    * set has the item.
    */
  private def applied(kind: Option[Collection], read: NeutralExpression, arguments: Vector[ScalaExpression[Adjusted]], scope: Scope): NeutralExpression =
    arguments match {
      case Vector(only) if kind.contains(Collection.Set) =>
        E.CollectionOperation(NeutralCollectionOperation.Contains, read, Seq(expression(only, scope)))
      case Vector(only) => E.Index(read, expression(only, scope))
      case _ => unsupportedValue(UnsupportedReason.CalledValue)
    }

  /** `path` without the packages of Scala's collections before it (`mutable.Map` → `Map`); none for no name after them. */
  private def packaged(path: Seq[String]): Option[Seq[String]] =
    Some(path.dropWhile(Set("scala", "collection", "mutable", "immutable"))).filter(_.nonEmpty)

  /** The collection whose companion object `path` names. */
  private def collectionObject(path: Seq[String]): Option[Collection] = packaged(path) match {
    case Some(Seq(name)) => ScalaTypeLowering.collection(name)
    case _ => None
  }

  /** The conversions Scala writes as methods of any value, by their shared names. */
  private val conversions = Map("toString" -> "str", "toInt" -> "int", "toLong" -> "int", "toDouble" -> "float")

  private def methodCall(receiver: ScalaExpression[Adjusted], name: String, types: Vector[ScalaType], arguments: Vector[ScalaExpression[Adjusted]],
      scope: Scope): NeutralExpression = {
    lazy val values = arguments.map(expression(_, scope))
    val owner = owning(receiver, scope)
    val isOwn = owner.exists(facts.method(_, name, arguments.size).nonEmpty)
    (library(receiver, scope), receiver) match {
      case (Some(packages), _) if packaged(packages :+ name).exists(_.sizeIs == 1) && ScalaTypeLowering.collection(name).nonEmpty =>
        newCollection(ScalaTypeLowering.collection(name).get, types, arguments, scope)
      case (Some(path), _) if Set("empty", "from", "apply")(name) && collectionObject(path).nonEmpty =>
        newCollection(collectionObject(path).get, types, arguments, scope, copies = name == "from")
      case _ if types.nonEmpty => unsupportedValue(UnsupportedReason.ExplicitTypeArguments)
      case (Some(path), _) => called(path :+ name, values)
      // `math.round` gives a `Long`, the shared rounding a whole number.
      case (_, ScalaCall(_, Some(ScalaName(_, "math" | "Math")), "round", _, _, _)) if conversions.get(name).contains("int") => expression(receiver, scope)
      // The power of whole numbers as one, which `math.pow` gives as a decimal.
      case (_, ScalaCall(_, Some(ScalaName(_, "math" | "Math")), "pow", _, Vector(base, exponent), _)) if conversions.get(name).contains("int") =>
        E.Call(Seq("int"), Seq(E.Binary(NeutralOperator.Power, expression(base, scope), expression(exponent, scope))))
      case _ if conversions.contains(name) && arguments.isEmpty && !isOwn => E.Call(Seq(conversions(name)), Seq(expression(receiver, scope)))
      case _ if name == "nonEmpty" && arguments.isEmpty && !isOwn => E.Unary(NeutralOperator.Not, E.MethodCall(expression(receiver, scope), "isEmpty", Nil))
      case _ if name == "apply" && !isOwn => applied(collection(receiver, scope), expression(receiver, scope), arguments, scope)
      // A set keeps the items another one has: `a.filterInPlace(b.contains)`.
      case _ if name == "filterInPlace" && !isOwn => arguments match {
        case Vector(ScalaMember(_, kept, "contains")) => E.MethodCall(expression(receiver, scope), name, Seq(expression(kept, scope)))
        case _ => unsupportedValue(UnsupportedReason.Lambdas)
      }
      // An item of an attribute: `team.names(0)`.
      case _ if !isOwn && arguments.nonEmpty && (owner match {
        case Some(known) => facts.attribute(known, name).nonEmpty
        case None => typeOf(receiver, scope).isEmpty && facts.isAttribute(name) && !facts.isMethod(name, arguments.size)
      }) => applied(collection(ScalaMember(receiver.origin, receiver, name), scope), E.Member(expression(receiver, scope), name), arguments, scope)
      case _ => path(expression(receiver, scope)) match {
        case Some(names) => E.Call(names :+ name, values)
        case None => E.MethodCall(expression(receiver, scope), name, values)
      }
    }
  }

  /** The names `value` reads, as calls of a variable's or attribute's method are written. */
  private def path(value: NeutralExpression): Option[Seq[String]] = value match {
    case E.Name(name) => Some(Seq(name))
    case E.Self => Some(Seq("this"))
    case E.Member(receiver, name) => path(receiver).map(_ :+ name)
    case _ => None
  }

  /** A call of a function of the program, or of a library's: its path stays, which [[it.evadid.vm.conversion.intrinsics.ReadIntrinsicCalls]]
    * gives its shared meaning. Scala's `print` does not end the line, unlike the shared `print`.
    */
  private def called(path: Seq[String], arguments: Seq[NeutralExpression]): NeutralExpression = path match {
    case Seq("print") => E.Call(Seq("print_inline"), arguments)
    case Seq("Console", printer) => called(Seq(printer), arguments)
    case Seq("Console" | "System", "out", printer) => called(Seq(printer), arguments)
    case Seq("Console", "err", printer) => called(Seq("System", "err", printer), arguments)
    case _ if facts.functions.contains(path.mkString(".") -> arguments.size) => E.Call(path, arguments)
    // Other functions of the library have no shared built-in; a plain call would print as Python's `math.…`.
    case Seq("math" | "Math", name) if !SharedOperations.spells(AppLanguage.Scala, path) => unsupportedValue(UnsupportedReason.Construct(s"${path.head}.$name(...)"))
    case _ => SharedOperations.unsupportedCall(AppLanguage.Scala, path)
      .orElse(SharedOperations.misfitting(AppLanguage.Scala, path, arguments, facts.classes.keySet)).fold(E.Call(path, arguments))(unsupportedValue)
  }

  /** `new Hund("Rex")`; `new Array[Int](3)` holds three items of the type's default. */
  private def created(constructed: ScalaType, arguments: Vector[ScalaExpression[Adjusted]], scope: Scope): NeutralExpression =
    ScalaTypeLowering.collectionOf(constructed) match {
      case Some((Collection.List, Vector(item))) if constructed.spelling.startsWith("Array[") => arguments match {
        case Vector(length) => TypeEvidence.defaultItem(lowered(item)).fold(unsupportedValue(UnsupportedReason.ArrayItemsNeeded))(default =>
          E.ListFilled(expression(length, scope), E.Literal(default), Some(lowered(item))))
        case _ => unsupportedValue(UnsupportedReason.Construct(s"new ${constructed.spelling}(...)"))
      }
      case Some((kind, items)) => newCollection(kind, items, Vector.empty, scope)
      case None => ScalaTypeLowering.unsupported(constructed).fold[NeutralExpression](
        E.Construct(constructed.spelling, arguments.map(expression(_, scope))))(unsupportedValue)
    }

  /** A new collection of `items`, or with `copies` of another one's: `ArrayBuffer(1, 2)`, `Map("a" -> 1)`, `ArrayBuffer.from(d.keys)`. */
  private def newCollection(kind: Collection, types: Vector[ScalaType], items: Vector[ScalaExpression[Adjusted]], scope: Scope, copies: Boolean = false): NeutralExpression = {
    val element = types.headOption.map(lowered)

    def values = items.map(expression(_, scope))

    (types.flatMap(ScalaTypeLowering.unsupported).headOption, kind) match {
      case (Some(reason), _) => unsupportedValue(reason)
      case (None, _) if copies => values match {
        // A dictionary's keys or values as a new list.
        case Seq(view@E.Call(path, Seq())) if kind == Collection.List && Set("keys", "keySet", "values")(path.last) => view
        case Seq(view@E.MethodCall(_, "keys" | "keySet" | "values", Seq())) if kind == Collection.List => view
        case Seq(source) => E.CollectionOperation(kind match {
          case Collection.List => NeutralCollectionOperation.ToList
          case Collection.Set => NeutralCollectionOperation.ToSet
          case Collection.Map => NeutralCollectionOperation.ToDict
        }, source, Nil)
        case _ => unsupportedValue(UnsupportedReason.SharedArguments)
      }
      case (None, Collection.List) => E.ListOf(values, element)
      case (None, Collection.Set) => E.SetOf(values, element)
      case (None, Collection.Map) =>
        val entries = items.collect { case ScalaBinary(_, key, "->", item) => (expression(key, scope), expression(item, scope)) }
        if entries.size < items.size then unsupportedValue(UnsupportedReason.SharedArguments)
        else E.DictOf(entries, element.zip(types.lift(1).map(lowered)))
    }
  }

  /** Scala's division: true for decimals, truncating for whole numbers, reporting the overflow the shared tree leaves out. */
  private def division(left: ScalaExpression[Adjusted], right: ScalaExpression[Adjusted], scope: Scope): NeutralExpression = {
    val quotient = E.Binary(NeutralOperator.Divide, expression(left, scope), expression(right, scope))
    val operands = Seq(width(left, scope), width(right, scope))
    val truncated = E.Call(Seq("int"), Seq(quotient))
    if operands.contains(NumericWidth.Floating) then quotient
    else if operands.contains(NumericWidth.Unknown) then unsupportedValue(UnsupportedReason.UnknownNumberDivision)
    else if operands.forall(_ == NumericWidth.Int32) then
      // Only the smallest whole number divided by -1 overflows: a constant divisor other than -1 rules it out.
      if E.wholeNumber(expression(right, scope)).exists(divisor => divisor != 0 && divisor != -1) then truncated
      else E.Differing(truncated, ScalaNumberModel.intQuotientOverflow)
    else ScalaNumberModel.wholeNumbers(operands).fold(truncated)(E.Differing(truncated, _))
  }

  /** Scala's `%`, whose sign follows the dividend (the shared `fmod`); `((a % b) + b) % b`, whose sign follows the
    * divisor, is the shared remainder, as the writer spells it for decimals.
    */
  private def remainder(left: ScalaExpression[Adjusted], right: ScalaExpression[Adjusted], scope: Scope): NeutralExpression = {
    @scala.annotation.tailrec
    def unparenthesized(value: ScalaExpression[Adjusted]): ScalaExpression[Adjusted] = value match {
      case ScalaParenthesized(_, inner) => unparenthesized(inner)
      case other => other
    }

    val operands = Seq(width(left, scope), width(right, scope))
    val divisor = expression(right, scope)
    val value = unparenthesized(left) match {
      case ScalaBinary(_, shifted, "+", added) => unparenthesized(shifted) match {
        case ScalaBinary(_, dividend, "%", inner) if Set(text(inner), text(added)) == Set(text(right)) =>
          E.Binary(NeutralOperator.Remainder, expression(dividend, scope), divisor)
        case _ => E.Binary(NeutralOperator.Fmod, expression(left, scope), divisor)
      }
      case _ => E.Binary(NeutralOperator.Fmod, expression(left, scope), divisor)
    }
    if operands.contains(NumericWidth.Unknown) then unsupportedValue(UnsupportedReason.UnknownNumberRemainder)
    else if operands.contains(NumericWidth.Floating) then value
    else ScalaNumberModel.wholeNumbers(operands).fold(value)(E.Differing(value, _))
  }
}

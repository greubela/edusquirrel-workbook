package it.evadid.vm.conversion.javacode

import it.evadid.vm.diagnostics.CodeLocation
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.intrinsics.OperatorIntrinsics
import it.evadid.vm.conversion.layer.{GenericAstElement, Lineage, Messages, Origin, PatternId}
import it.evadid.vm.conversion.layer.Program
import it.evadid.vm.conversion.layer.SameTypePattern
import it.evadid.vm.conversion.layer.Phase.{Adjusted, Normalized}

/** Module 4: a pattern on every module of a Normalized Java program, rewriting its tree bottom-up ([[JavaAstRewrite]]).
  * Shorthand assignments are normalized before ([[NormalizeJava]]).
  */
private[conversion] sealed abstract class JavaTreePattern(override val id: String, override val relevant: Boolean)
  extends SameTypePattern[Program[JavaCompilationUnit[Normalized]]] {

  /** This pattern, as the origin of the nodes it creates names it. */
  protected val step: PatternId = PatternId(id)

  /** The rewrite of one node of `program`; nodes it does not match stay as they are. */
  protected def rewrite(program: Program[JavaCompilationUnit[Normalized]]): PartialFunction[JavaAstElement[Normalized], JavaAstElement[Normalized]]

  override def matchesPattern(ast: Program[JavaCompilationUnit[Normalized]]): Boolean = replacedLocations(ast).nonEmpty

  override protected def astWithReplacement(in: Program[JavaCompilationUnit[Normalized]]): Program[JavaCompilationUnit[Normalized]] =
    in.map(unit => JavaAstRewrite[Normalized, JavaCompilationUnit[Normalized]](unit)(rewrite(in)))

  override def replacedLocations(ast: Program[JavaCompilationUnit[Normalized]]): Seq[CodeLocation] = {
    val rewritten = rewrite(ast)
    ast.subtree.collect { case node: JavaAstElement[Normalized] @unchecked if rewritten.isDefinedAt(node) => node.origin.location }.toSeq
  }

}

/** The text comparisons Java writes as methods are the shared operators: `a.equals(b)` is `a == b`, `!a.equals(b)`
  * is `a != b`. Relevant: written back, `equals` on what is not known as text reads `==`.
  *
  * Where a class of the program defines `compareTo` itself, its calls stay calls. Read module by module, `elsewhere`
  * has the methods of texts the program's other modules define ([[JavaTextMethods]]). A class with
  * its own `equals` has no shared form ([[JavaUnsupported]]).
  */
private[conversion] final case class TextComparisonsToOperators(elsewhere: Set[(String, Int)] = Set.empty)
  extends JavaTreePattern("java-text-comparisons-to-operators", relevant = true) {
  private def comparison(value: JavaExpression[Normalized]): Option[(JavaExpression[Normalized], JavaExpression[Normalized])] = value match {
    case JavaMethodCall(_, Some(receiver), "equals", Vector(other), _, _) => Some(receiver -> other)
    case _ => None
  }

  // The rewrite runs bottom-up: a negation sees its comparison already rewritten. Source cannot negate an unparenthesized
  // comparison (`!a == b` negates `a`), so a negated comparison here was a negated method call.
  override protected def rewrite(program: Program[JavaCompilationUnit[Normalized]]): PartialFunction[JavaAstElement[Normalized], JavaAstElement[Normalized]] =
    operators((elsewhere ++ JavaTextMethods.defined(program))("compareTo" -> 1))

  /** The rewrite, leaving `compareTo` as calls where it is the program's `own`. */
  private def operators(own: Boolean): PartialFunction[JavaAstElement[Normalized], JavaAstElement[Normalized]] = {
    case JavaBinary(origin, JavaMethodCall(_, Some(left), "compareTo", Vector(right), _, _), operator,
      JavaLiteral(_, JavaLiteralKind.Integer, "0")) if Set(JavaBinaryOperator.Less, JavaBinaryOperator.LessEqual,
      JavaBinaryOperator.Greater, JavaBinaryOperator.GreaterEqual)(operator) && !own => JavaBinary(origin.replacedBy(step), left, operator, right)
    case JavaUnary(origin, JavaUnaryOperator.Not, JavaBinary(_, left, JavaBinaryOperator.Equal, right)) =>
      JavaBinary(origin.replacedBy(step), left, JavaBinaryOperator.NotEqual, right)
    case call: JavaMethodCall[Normalized] if comparison(call).nonEmpty =>
      val (left, right) = comparison(call).get
      JavaBinary(call.origin.replacedBy(step), left, JavaBinaryOperator.Equal, right)
  }
}

/** Java's loop over a text's characters, `for (String c : text.split(""))`, as the one form that has a shared meaning:
  * `for (String c : WorkbookHelper.characters(text))`. Relevant: written back, the loop has this form, and it differs
  * where Java's halves an emoji and where `split("")` gives an empty text one empty part. A loop over `toCharArray()`
  * has no shared form, as its variable is a `char` ([[JavaTypeLowering.unsupported]]).
  *
  * Where a class of the program defines `split` itself, the loops stay. Read module by module, `elsewhere` has the
  * methods of texts the program's other modules define ([[JavaTextMethods]]).
  */
private[conversion] final case class LoopsOverCharacters(elsewhere: Set[(String, Int)] = Set.empty)
  extends JavaTreePattern("java-loop-over-characters", relevant = true) {
  override protected def rewrite(program: Program[JavaCompilationUnit[Normalized]]): PartialFunction[JavaAstElement[Normalized], JavaAstElement[Normalized]] =
    loops((elsewhere ++ JavaTextMethods.defined(program))("split" -> 1))

  /** The rewrite, leaving loops over `split` where it is the program's `own`. */
  private def loops(own: Boolean): PartialFunction[JavaAstElement[Normalized], JavaAstElement[Normalized]] = {
    case loop@JavaForEach(_, variable, call@JavaMethodCall(_, Some(text), "split", Vector(JavaLiteral(_, JavaLiteralKind.Text, "\"\"")), _, _), _)
      if variable.javaType == JavaType.Text && !own =>
      loop.copy(iterable = call.copy(origin = call.origin.replacedBy(step), receiver = Some(JavaName(text.origin.replacedBy(step), "WorkbookHelper")),
        name = "characters", arguments = Vector(text)))
  }
}

/** The methods of texts the patterns read as another form, by name and number of parameters. */
private[conversion] object JavaTextMethods {
  private val read = Set("compareTo" -> 1, "split" -> 1)

  /** Those a class of `program` defines itself, whose calls may mean the class's own. */
  def defined(program: Program[JavaCompilationUnit[Normalized]]): Set[(String, Int)] =
    JavaProgramFacts.of(program).methods.collect { case (owner, name, arity, _) if owner.nonEmpty && read(name -> arity) => name -> arity }.toSet
}

/** Parentheses the writers leave out: around a name, literal, call or other primary, around a whole value (an
  * initializer, argument, condition or index) and around an arithmetic operation that binds tightly enough where it
  * stands ([[OperatorIntrinsics.bare]]). Elsewhere around an operation they stay. Relevant: written back without them.
  */
private[conversion] object RedundantParenthesesLeftOut extends JavaTreePattern("java-redundant-parentheses-left-out", relevant = true) {
  private type Expression = JavaExpression[Normalized]

  private def primary(value: Expression): Boolean = value match {
    case _: JavaLiteral[?] | _: JavaName[?] | _: JavaThis[?] | _: JavaParenthesized[?] | _: JavaMethodCall[?] | _: JavaFieldAccess[?] |
         _: JavaSubscript[?] | _: JavaNew[?] | _: JavaArrayCreation[?] => true
    case _ => false
  }

  private def alone(value: JavaAstElement[Normalized]): JavaAstElement[Normalized] = value match {
    case JavaParenthesized(_, inner) => inner
    case _ => value
  }

  /** `value` as an operand, of the binary operator `symbol` as argument `index` if `binary` names them. */
  private def operand(value: Expression, binary: Option[(String, Int)] = None): Expression = value match {
    case JavaParenthesized(_, inner) if primary(inner) => inner
    case JavaParenthesized(_, inner@JavaBinary(_, _, operator, _)) if binary.exists((symbol, index) => OperatorIntrinsics.bare(symbol, index, operator.symbol)) =>
      inner
    case _ => value
  }

  private def leftOut(node: JavaAstElement[Normalized]): JavaAstElement[Normalized] = node match {
    case value: JavaBinary[Normalized] =>
      value.copy(left = operand(value.left, Some(value.operator.symbol -> 0)), right = operand(value.right, Some(value.operator.symbol -> 1)))
    case value: JavaUnary[Normalized] => value.copy(operand = operand(value.operand))
    case value: JavaCast[Normalized] => value.copy(operand = operand(value.operand))
    case value: JavaUpdate[Normalized] => value.copy(operand = operand(value.operand))
    case value: JavaInstanceOf[Normalized] => value.copy(value = operand(value.value))
    case value: JavaConditional[Normalized] =>
      value.copy(condition = operand(value.condition), whenTrue = operand(value.whenTrue), whenFalse = operand(value.whenFalse))
    case value: JavaFieldAccess[Normalized] => value.copy(receiver = operand(value.receiver))
    case value: JavaMethodCall[Normalized] => value.copy(receiver = value.receiver.map(operand(_)), arguments = value.arguments.map(alone(_).asInstanceOf[Expression]))
    case value: JavaSubscript[Normalized] => value.copy(receiver = operand(value.receiver), index = alone(value.index).asInstanceOf[Expression])
    case value: JavaCallOnValue[Normalized] => value.copy(callee = operand(value.callee), arguments = value.arguments.map(alone(_).asInstanceOf[Expression]))
    case value: JavaMethodReference[Normalized] => value.copy(receiver = value.receiver.map(operand(_)))
    case _ => JavaAstRewrite.children(node, alone)
  }

  override protected def rewrite(program: Program[JavaCompilationUnit[Normalized]]): PartialFunction[JavaAstElement[Normalized], JavaAstElement[Normalized]] =
    Function.unlift(node => Some(leftOut(node)).filter(_ != node))
}

/** A method's `throws` clause, which the shared tree does without: an error a program throws needs no announcement there,
  * and the writer writes only errors Java asks none for. Relevant: written back without it.
  */
private[conversion] object ThrowsClausesLeftOut extends JavaTreePattern("java-throws-clauses-left-out", relevant = true) {
  override protected def rewrite(program: Program[JavaCompilationUnit[Normalized]]): PartialFunction[JavaAstElement[Normalized], JavaAstElement[Normalized]] = {
    case method: JavaMethodDef[Normalized] if method.throws.nonEmpty => method.copy(throws = Vector.empty)
  }
}

/** Java lets the whole outermost class use the private members of the classes in it. The shared tree holds classes side by
  * side, so those the other code of the outermost class uses are written without `private`; one that would then
  * meet another member of its name ([[meets]]) stays private. The members of a class with a program start become global
  * code ([[MoveMainMethodsToGlobalCode]]), which has no private ones. Relevant: written back without `private`.
  */
private[conversion] object PrivateMembersOfNestedClassesOpened extends JavaTreePattern("java-private-members-of-nested-classes-opened", relevant = true) {
  private type Owner = JavaClassDef[Normalized]

  private def nested(owner: Owner): Vector[Owner] = owner.members.collect { case inner: JavaClassDef[Normalized] => inner }.flatMap(inner => inner +: nested(inner))

  /** The code of `owner` without the classes in it. */
  private def own(owner: Owner): Vector[GenericAstElement] = owner.members.filterNot(_.isInstanceOf[JavaClassDef[?]]).flatMap(_.subtree)

  private def nameOf(member: JavaAstElement[Normalized]): Option[String] = member match {
    case field: JavaVariableDeclaration[Normalized] => Some(field.name)
    case method: JavaMethodDef[Normalized] => Some(method.name)
    case _ => None
  }

  private def modifiersOf(member: JavaAstElement[Normalized]): Vector[JavaModifier] = member match {
    case field: JavaVariableDeclaration[Normalized] => field.modifiers
    case method: JavaMethodDef[Normalized] => method.modifiers
    case _ => Vector.empty
  }

  /** Whether the code of the class `user` uses `member` of `owner`, as far as its name tells. */
  private def uses(user: Owner, owner: Owner, member: JavaAstElement[Normalized]): Boolean = {
    def elsewhere(receiver: JavaExpression[?]) = !receiver.isInstanceOf[JavaThis[?]]

    member match {
      case constructor: JavaMethodDef[Normalized] if constructor.isConstructor => user.superclass.contains(owner.name) || own(user).exists {
        case JavaNew(_, JavaType.Named(owner.name), _, _) => true
        case _ => false
      }
      case method: JavaMethodDef[Normalized] => own(user).exists {
        case JavaMethodCall(_, Some(receiver), method.name, _, _, _) => elsewhere(receiver)
        case _ => false
      }
      case field: JavaVariableDeclaration[Normalized] => own(user).exists {
        case JavaFieldAccess(_, receiver, field.name) => elsewhere(receiver)
        case _ => false
      }
      case _ => false
    }
  }

  /** Whether `member`, once open, would meet `other`, a member of its class or a deriving one: overridden or hidden by a
    * deriving class's of its kind, or an attribute and a method in the one place Python has for both.
    */
  private def meets(member: JavaAstElement[Normalized], other: JavaAstElement[Normalized], derived: Boolean): Boolean =
    nameOf(other) == nameOf(member) && (if other.isInstanceOf[JavaMethodDef[?]] == member.isInstanceOf[JavaMethodDef[?]] then derived
    else !modifiersOf(other).exists(Set(JavaModifier.Private, JavaModifier.Protected)))

  /** The members opened in the outermost class `outermost`, by where they stand. */
  private def opened(outermost: Owner): Vector[Origin] = {
    val classes = outermost +: nested(outermost)
    val byName = classes.map(owner => owner.name -> owner).toMap
    for {
      owner <- classes if !owner.members.exists { case method: JavaMethodDef[?] => MoveMainMethodsToGlobalCode.isEntryPoint(method); case _ => false }
      others = classes.filterNot(_ eq owner)
      deriving = others.filter(other => Lineage.of(other, _.name, _.superclass.flatMap(byName.get).toSeq).contains(owner))
      member <- owner.members if modifiersOf(member).contains(JavaModifier.Private)
      if others.exists(uses(_, owner, member)) && !owner.members.exists(meets(member, _, derived = false)) &&
        !deriving.exists(_.members.exists(meets(member, _, derived = true)))
    } yield member.origin
  }

  override protected def rewrite(program: Program[JavaCompilationUnit[Normalized]]): PartialFunction[JavaAstElement[Normalized], JavaAstElement[Normalized]] = {
    val found = program.classDefinitions.flatMap(_.statements).collect { case owner: JavaClassDef[Normalized] => opened(owner) }.flatten.toSet

    def withoutPrivate(modifiers: Vector[JavaModifier]) = modifiers.filterNot(_ == JavaModifier.Private)

    {
      case field: JavaVariableDeclaration[Normalized] if found(field.origin) => field.copy(modifiers = withoutPrivate(field.modifiers))
      case method: JavaMethodDef[Normalized] if found(method.origin) => method.copy(modifiers = withoutPrivate(method.modifiers))
    }
  }
}

/** A `for` loop that does not count ([[JavaCountingLoops.header]]), e.g. `for (int i = 0; i != 3; i++)` or one without a
  * condition, is read as its initialisation and a while loop that ends with the updates ([[JavaToNeutral]] lowers it so).
  * This pattern only reports it at the loop, as the tree keeps the `for` until lowering. Relevant: written back, it is a
  * while loop. A loop whose updates are no assignments is reported as unsupported instead.
  */
private[conversion] object NonCountingForToWhile extends SameTypePattern[Program[JavaCompilationUnit[Normalized]]] {
  override val id = "java-non-counting-for-to-while"
  override val relevant = true

  private def loops(ast: Program[JavaCompilationUnit[Normalized]]): Seq[JavaFor[Normalized]] = ast.subtree.collect {
    case loop: JavaFor[Normalized] @unchecked if JavaCountingLoops.header(loop).isEmpty &&
      loop.update.forall(_.isInstanceOf[JavaAssignmentExpression[?]]) => loop
  }.toSeq

  override def matchesPattern(ast: Program[JavaCompilationUnit[Normalized]]): Boolean = loops(ast).nonEmpty

  override protected def astWithReplacement(in: Program[JavaCompilationUnit[Normalized]]): Program[JavaCompilationUnit[Normalized]] = in

  override def replacedLocations(ast: Program[JavaCompilationUnit[Normalized]]): Seq[CodeLocation] = loops(ast).map(loop => loop.origin.location)
}

/** A character literal, `'a'`, is read as the text `"a"` ([[JavaToNeutral]] lowers it so), as the shared tree has no
  * characters. This pattern only reports it at the literal, with a warning that the program may behave otherwise:
  * Java computes with a character's code (`'a' + 1` is 98), a text is joined. Literals within parts without a shared
  * form (`char c = 'a';`) stay as written. Relevant: written back, the literal is a text.
  */
private[conversion] object CharacterLiteralsToTexts extends SameTypePattern[Program[JavaCompilationUnit[Adjusted]]] {
  override val id = "java-character-literal-to-text"
  override val relevant = true

  override def matchesPattern(ast: Program[JavaCompilationUnit[Adjusted]]): Boolean = replacedLocations(ast).nonEmpty

  override protected def astWithReplacement(in: Program[JavaCompilationUnit[Adjusted]]): Program[JavaCompilationUnit[Adjusted]] = in

  override def replacedLocations(ast: Program[JavaCompilationUnit[Adjusted]]): Seq[CodeLocation] = ast.subtree.collect {
    case literal: JavaLiteral[?] if literal.kind == JavaLiteralKind.Character => literal.origin.location
  }.toSeq
}

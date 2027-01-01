package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.layer.Phase.Normalized
import it.evadid.vm.conversion.layer.{PatternId, Program, SameTypePattern}
import it.evadid.vm.diagnostics.CodeLocation

/** Java code over variables of type `char` rewritten for the same variables as texts of one character, which the shared
  * model has instead. A use that means the same for such a text stays or becomes its text form: a comparison with a
  * character literal or another such variable, printing, joining to a text, `String.valueOf(c)`,
  * `Character.toString(c)` and `Character.isLetter(c)`. Every other use needs the `char` (`c + 1` adds to its code) and
  * is marked where it stands ([[JavaCharValue]]), as is every value assigned to such a variable.
  *
  * @param step     the pattern that rewrites, which the new nodes name as their origin
  * @param isText   whether a variable or field of this name is a text wherever the program declares it
  * @param iterated what a loop that declares such a variable, or one over a text's parts, iterates instead
  */
private[conversion] final class JavaCharacters(step: PatternId, isText: String => Boolean,
    iterated: JavaForEach[Normalized] => Option[JavaExpression[Normalized]]) {
  private type Node = JavaAstElement[Normalized]
  private type Expression = JavaExpression[Normalized]

  /** `node`, in which the variables `characters` of type `char` are texts now, and those its loops declare. */
  def rewritten[T <: Node](node: T, characters: Set[String] = Set.empty): T = {
    def character(value: Expression): Boolean = value match {
      case JavaName(_, name) => characters(name)
      case JavaLiteral(_, kind, _) => kind == JavaLiteralKind.Character
      case _ => false
    }

    /** `value` where a text of one character means what the `char` does. */
    def asText(value: Expression): Expression = if character(value) then value else inside(value)

    def inside[A <: Node](value: A): A = rewrite(value).asInstanceOf[A]

    def marked(value: Expression): Expression = JavaCharValue(value.origin.replacedBy(step), value)

    def rewrite(value: Node): Node = value match {
      case loop: JavaForEach[Normalized] if iterated(loop).nonEmpty =>
        val variable = loop.variable
        loop.copy(variable = variable.copy(javaType = JavaType.Text), iterable = inside(iterated(loop).get),
          body = this.rewritten(loop.body, if variable.javaType == JavaType.Text then characters else characters + variable.name))
      case JavaAssignment(origin, target@JavaName(_, name), assigned) if characters(name) => JavaAssignment(origin, target, marked(assigned))
      case JavaAssignmentExpression(origin, target@JavaName(_, name), assigned) if characters(name) => JavaAssignmentExpression(origin, target, marked(assigned))
      case binary@JavaBinary(_, left, operator, right) if JavaCharacters.comparisons(operator) && character(left) && character(right) => binary
      case binary@JavaBinary(_, left, JavaBinaryOperator.Plus, right) if text(left) || text(right) =>
        binary.copy(left = asText(left), right = asText(right))
      case call@JavaMethodCall(_, Some(JavaFieldAccess(_, JavaName(_, "System"), "out" | "err")), "print" | "println", Vector(shown), _, _) =>
        call.copy(arguments = Vector(asText(shown)))
      case JavaMethodCall(_, Some(JavaName(_, "String")), "valueOf", Vector(converted: JavaName[Normalized]), _, _) if character(converted) => converted
      case JavaMethodCall(_, Some(JavaName(_, "Character")), "toString", Vector(converted: JavaName[Normalized]), _, _) if character(converted) => converted
      case call@JavaMethodCall(_, Some(owner@JavaName(_, "Character")), "isLetter", Vector(asked: JavaName[Normalized]), _, _) if character(asked) =>
        JavaCharacters.helperCall(call, owner, "isLetters", asked, step)
      case name: JavaName[Normalized] if character(name) => marked(name)
      case other => JavaAstRewrite.children(other, inside)
    }

    inside(node)
  }

  /** Whether `value` surely is a text, so that `+` joins to it. */
  private def text(value: Expression): Boolean = value match {
    case JavaLiteral(_, kind, _) => kind == JavaLiteralKind.Text
    case JavaName(_, name) => isText(name)
    case JavaFieldAccess(_, _: JavaThis[?], name) => isText(name)
    case JavaParenthesized(_, inner) => text(inner)
    case JavaBinary(_, left, JavaBinaryOperator.Plus, right) => text(left) || text(right)
    case JavaMethodCall(_, Some(JavaName(_, "String")), "valueOf", _, _, _) => true
    case _ => false
  }
}

private[conversion] object JavaCharacters {
  private val comparisons: Set[JavaBinaryOperator] = Set(JavaBinaryOperator.Equal, JavaBinaryOperator.NotEqual, JavaBinaryOperator.Less,
    JavaBinaryOperator.LessEqual, JavaBinaryOperator.Greater, JavaBinaryOperator.GreaterEqual)

  /** `call` as the call of `WorkbookHelper.method` with `argument`, `replaced` being the expression before its name. */
  def helperCall(call: JavaMethodCall[Normalized], replaced: JavaExpression[Normalized], method: String, argument: JavaExpression[Normalized],
      step: PatternId): JavaMethodCall[Normalized] =
    call.copy(origin = call.origin.replacedBy(step), receiver = Some(JavaName(replaced.origin.replacedBy(step), "WorkbookHelper")), name = method,
      arguments = Vector(argument))
}

/** Java's loops over a text's characters, `for (char c : text.toCharArray())` and `for (String c : text.split(""))`, as
  * the one form that has a shared meaning: `for (String c : WorkbookHelper.characters(text))`. The body of a `char` loop
  * is rewritten for a text of one character ([[JavaCharacters]]). Relevant: written back, the loop has this form, and it
  * differs where Java's halves an emoji and where `split("")` gives an empty text one empty part.
  *
  * Where a class of the program defines such a method itself, the loops stay. Read module by module, `elsewhere` has the
  * methods of texts the program's other modules define ([[JavaTextMethods]]).
  */
private[conversion] final case class LoopsOverCharacters(elsewhere: Set[(String, Int)] = Set.empty)
  extends SameTypePattern[Program[JavaCompilationUnit[Normalized]]] {
  override val id = "java-loop-over-characters"
  override val relevant = true
  private val step = PatternId(id)

  override def matchesPattern(ast: Program[JavaCompilationUnit[Normalized]]): Boolean = replacedLocations(ast).nonEmpty

  override def replacedLocations(ast: Program[JavaCompilationUnit[Normalized]]): Seq[CodeLocation] = {
    val characters = charactersOf(ast)
    ast.subtree.collect { case loop: JavaForEach[Normalized] @unchecked if characters(loop).nonEmpty => loop.iterable.origin.location }.toSeq
  }

  override protected def astWithReplacement(in: Program[JavaCompilationUnit[Normalized]]): Program[JavaCompilationUnit[Normalized]] = {
    val declared = in.subtree.collect { case variable: JavaVariableDeclaration[?] => variable.name -> variable.javaType }.toSeq.groupMap(_._1)(_._2)
    val characters = JavaCharacters(step, name => declared.get(name).exists(_.forall(_ == JavaType.Text)), charactersOf(in))
    in.map(unit => characters.rewritten(unit))
  }

  /** What a loop of `program` iterates, as the call of a text's characters, if it is such a loop. */
  private def charactersOf(program: Program[JavaCompilationUnit[Normalized]]): JavaForEach[Normalized] => Option[JavaExpression[Normalized]] = {
    val own = elsewhere ++ JavaTextMethods.defined(program)
    loop => loop.iterable match {
      case call@JavaMethodCall(_, Some(text), "toCharArray", Vector(), _, _) if loop.variable.javaType == JavaType.Primitive.Char && !own("toCharArray" -> 0) =>
        Some(JavaCharacters.helperCall(call, text, "characters", text, step))
      case call@JavaMethodCall(_, Some(text), "split", Vector(JavaLiteral(_, JavaLiteralKind.Text, "\"\"")), _, _)
        if loop.variable.javaType == JavaType.Text && !own("split" -> 1) =>
        Some(JavaCharacters.helperCall(call, text, "characters", text, step))
      case _ => None
    }
  }
}

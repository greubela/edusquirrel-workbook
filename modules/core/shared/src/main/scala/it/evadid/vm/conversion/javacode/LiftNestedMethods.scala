package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.{Origin, PatternInfo, PipelineLocation, Program, SameTypePattern}

/** Module 4: Java has no methods inside methods, but students write them (`static void main() { static void koch() {…} }`).
  * A method declared among the statements of a method's body is lifted to a method of its own next to it, named
  * `<outer>_<inner>` (deeper nesting `a_b_c`; a number is appended where the name is taken), before the outer method.
  * It keeps its modifiers and is static where the outer method is. As the nested method shadows a same-named method of
  * the class, the calls of it without a receiver within the outer method, the lifted method itself (recursion) and its
  * siblings call the lifted method; calls elsewhere, and in classes declared inside, are left alone.
  */
private[conversion] final case class LiftNestedMethods[P]() extends SameTypePattern[Program[JavaCompilationUnit[P]]] {
  override val id: String = LiftNestedMethods.info.id.value

  override val patternDescription: LanguageMap[HumanLanguage] = LiftNestedMethods.info.description

  override val relevant: Boolean = LiftNestedMethods.info.relevant

  override def matchesPattern(ast: Program[JavaCompilationUnit[P]]): Boolean = replacedLocations(ast).nonEmpty

  /** The nested methods, at any depth. */
  override def replacedLocations(ast: Program[JavaCompilationUnit[P]]): Seq[PipelineLocation] =
    ast.subtree.collect { case method: JavaMethodDef[P] @unchecked => method }.flatMap(LiftNestedMethods.nested(_))
      .map(method => PipelineLocation.of(method.origin)).toSeq

  override protected def astWithReplacement(in: Program[JavaCompilationUnit[P]]): Program[JavaCompilationUnit[P]] =
    in.map(unit => unit.copy(statements = LiftNestedMethods.members(unit.statements)))
}

private[conversion] object LiftNestedMethods {
  /** Relevant: written back, the nested method stands as a method of its own under its new name. */
  val info: PatternInfo = PatternInfo("java-lift-nested-methods", relevant = true,
    "A method declared inside a method becomes a method of its own, named after both (outer_inner), before the outer method.",
    "Eine Methode, die in einer Methode deklariert ist, wird eine eigene Methode mit beiden Namen (außen_innen) vor der äußeren Methode.")

  private def origin(of: Origin): Origin = of.replacedBy(info.id)

  /** The methods declared among the statements of `method`'s body. */
  private def nested[P](method: JavaMethodDef[P]): Vector[JavaMethodDef[P]] =
    method.statements.collect { case inner: JavaMethodDef[P] => inner }

  /** Class members or a compilation unit's statements, each method preceded by the methods lifted out of it, and
    * classes inside with theirs.
    */
  private def members[P](statements: Vector[JavaStatement[P]]): Vector[JavaStatement[P]] = {
    val names = statements.collect { case method: JavaMethodDef[P] => key(method.name) }.toSet
    statements.foldLeft((Vector.empty[JavaStatement[P]], names)) { case ((done, taken), statement) => statement match {
      case method: JavaMethodDef[P] if nested(method).nonEmpty =>
        val (lifted, outer, occupied) = lift(method, method.name, taken)
        (done ++ lifted :+ outer, occupied)
      case owner: JavaClassDef[P] => (done :+ owner.copy(body = owner.body.copy(statements = members(owner.members))), taken)
      case other => (done :+ other, taken)
    }}._1
  }

  /** A method name by its parts: writers spell names in their own style (Java `main_koch` as `mainKoch`), so names
    * equal by their parts are taken alike.
    */
  private def key(name: String): List[String] = it.evadid.vm.naming.NamingStyle.fromAnyNotationToParts(name).map(_.toLowerCase)

  /** `method`, named `name`, without its nested methods, and those lifted (deepest first) under names not `taken`
    * ([[key]]), with the names taken then.
    */
  private def lift[P](method: JavaMethodDef[P], name: String, taken: Set[List[String]])
      : (Vector[JavaMethodDef[P]], JavaMethodDef[P], Set[List[String]]) = {
    val inner = nested(method)
    // Each nested method with its free name, lifted with the methods nested in it.
    val (liftedInner, renames, occupied) = inner.foldLeft((Vector.empty[JavaMethodDef[P]], Map.empty[String, String], taken)) {
      case ((done, renamed, names), found) =>
        val free = Iterator.from(1).map(index => if index == 1 then s"${name}_${found.name}" else s"${name}_${found.name}$index")
          .find(candidate => !names(key(candidate))).get
        val staticFound = if method.isStatic && !found.isStatic then found.copy(modifiers = found.modifiers :+ JavaModifier.Static) else found
        val (deeper, lifted, after) = lift(staticFound, free, names + key(free))
        (done ++ deeper :+ lifted, renamed + (found.name -> free), after)
    }
    val body = method.body.map(block => block.copy(statements = block.statements.filterNot {
      case found: JavaMethodDef[P] => inner.contains(found)
      case _ => false
    }))
    val outer = method.copy(origin = if name != method.name then origin(method.origin) else method.origin,
      name = name, body = body)
    (liftedInner.map(calling(renames)), calling(renames)(outer), occupied)
  }

  /** `method` with its calls without a receiver of a renamed method calling it by its new name, except in classes
    * declared inside it.
    */
  private def calling[P](renames: Map[String, String])(method: JavaMethodDef[P]): JavaMethodDef[P] =
    if renames.isEmpty then method
    else {
      val inClasses = method.subtree.flatMap {
        case owner: JavaClassDef[?] => owner.body.subtree
        case JavaNew(_, _, _, Some(body)) => body.subtree
        case _ => Iterator.empty
      }.collect { case call: JavaMethodCall[?] => call.origin }.toSet
      JavaAstRewrite.expressions[P, JavaMethodDef[P]](method) {
        case call @ JavaMethodCall(callOrigin, None, called, _, _, _) if renames.contains(called) && !inClasses(callOrigin) =>
          call.copy(origin = origin(callOrigin), name = renames(called))
      }
    }
}

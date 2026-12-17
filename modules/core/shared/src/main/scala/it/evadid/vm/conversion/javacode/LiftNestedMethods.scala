package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.{GenericAstElement, Origin, PatternInfo, PipelineLocation, Program, SameTypePattern}
import it.evadid.vm.naming.NamingStyle

/** Module 4: Java has no methods inside methods, but students write them (`static void main() { static void koch() {…} }`).
  * Every method declared as a statement of a method, in its body or in any block inside it (`if`/`else`, loops,
  * `try`/`catch`/`finally`, switch cases, `{…}`, lambda bodies), is lifted to a method of its own, named
  * `<outer>_<inner>` (deeper nesting `a_b_c`; a number is appended where the name is taken), before the outer method.
  * It goes to the class, enum constant or anonymous class whose member the outermost enclosing method is: a method nested
  * in a method of a local or anonymous class stays in that class, where methods are allowed. It keeps its modifiers and is
  * static where its enclosing method is.
  *
  * Calls follow block scoping: a nested method is visible in its whole block (also before its declaration) and in the
  * blocks inside it, where a nested method of the same name shadows it, so the calls of it without a receiver there, its
  * recursion and its siblings' calls call the lifted method; calls outside that block keep their target, and calls in
  * classes declared inside are left alone. Uses of the enclosing method's variables are lifted as they are: they become
  * unresolved, which reading reports, as capturing them as parameters would need their types, the callers' arguments
  * and their assignments.
  */
private[conversion] final case class LiftNestedMethods[P]() extends SameTypePattern[Program[JavaCompilationUnit[P]]] {
  override val id: String = LiftNestedMethods.info.id.value

  override val patternDescription: LanguageMap[HumanLanguage] = LiftNestedMethods.info.description

  override val relevant: Boolean = LiftNestedMethods.info.relevant

  override def matchesPattern(ast: Program[JavaCompilationUnit[P]]): Boolean = replacedLocations(ast).nonEmpty

  /** The nested methods, at any depth. */
  override def replacedLocations(ast: Program[JavaCompilationUnit[P]]): Seq[PipelineLocation] =
    ast.subtree.collect { case method: JavaMethodDef[P] @unchecked => method }.flatMap(method => LiftNestedMethods.declaredIn[P](method.body.toSeq))
      .map(method => PipelineLocation.of(method.origin)).toSeq

  override protected def astWithReplacement(in: Program[JavaCompilationUnit[P]]): Program[JavaCompilationUnit[P]] =
    in.map(LiftNestedMethods.inUnit)
}

private[conversion] object LiftNestedMethods {
  /** Relevant: written back, the nested method stands as a method of its own under its new name. */
  val info: PatternInfo = PatternInfo("java-lift-nested-methods", relevant = true,
    "A method declared inside a method becomes a method of its own, named after both (outer_inner), before the outer method.",
    "Eine Methode, die in einer Methode deklariert ist, wird eine eigene Methode mit beiden Namen (außen_innen) vor der äußeren Methode.", "Une méthode déclarée dans une méthode devient une méthode à part entière, nommée d’après les deux (outer_inner), placée avant la méthode extérieure.")

  private def origin(of: Origin): Origin = of.replacedBy(info.id)

  /** The methods declared as statements within `nodes`, not inside them and not in classes declared there. */
  private def declaredIn[P](nodes: Seq[GenericAstElement]): Vector[JavaMethodDef[P]] = nodes.toVector.flatMap {
    case method: JavaMethodDef[P] @unchecked => Vector(method)
    case _: JavaClassDef[?] => Vector.empty
    case JavaNew(_, _, arguments, Some(_)) => declaredIn[P](arguments)
    case other => declaredIn[P](other.children)
  }

  /** `unit` with the nested methods lifted in each class, enum constant and anonymous class (inner ones first) and in its
    * loose code.
    */
  private def inUnit[P](unit: JavaCompilationUnit[P]): JavaCompilationUnit[P] = {
    val inner = JavaAstRewrite[P, JavaCompilationUnit[P]](unit) {
      case owner: JavaClassDef[P] @unchecked => owner.copy(body = owner.body.copy(statements = members(owner.members)))
      case created: JavaNew[P] @unchecked if created.body.nonEmpty =>
        created.copy(body = created.body.map(body => body.copy(statements = members(body.statements))))
      case constant: JavaEnumConstant[P] @unchecked if constant.body.nonEmpty =>
        constant.copy(body = constant.body.map(body => body.copy(statements = members(body.statements))))
    }
    inner.copy(statements = members(inner.statements))
  }

  /** Members or a compilation unit's statements, each method preceded by the methods lifted out of it. */
  private def members[P](statements: Vector[JavaStatement[P]]): Vector[JavaStatement[P]] = {
    val names = statements.collect { case method: JavaMethodDef[P] => key(method.name) }.toSet
    statements.foldLeft((Vector.empty[JavaStatement[P]], names)) { case ((done, taken), statement) => statement match {
      case method: JavaMethodDef[P] if declaredIn[P](method.body.toSeq).nonEmpty =>
        val (lifted, outer, occupied) = lift(method, taken)
        (done ++ lifted :+ outer, occupied)
      case other => (done :+ other, taken)
    }
    }._1
  }

  /** A method name by its parts: writers spell names in their own style (Java `main_koch` as `mainKoch`), so names
    * equal by their parts are taken alike.
    */
  private def key(name: String): List[String] = NamingStyle.fromAnyNotationToParts(name).map(_.toLowerCase)

  /** What lifting a method's nested methods changes: each nested method's new name and whether it is made static, the
    * calls of nested methods with the name they call, and the names taken then ([[key]]).
    */
  private final case class Plan(names: Map[Origin, String], madeStatic: Set[Origin], calls: Map[Origin, String], taken: Set[List[String]])

  /** `plan` with what lifting changes in `node`, where `scope` maps the names of the visible nested methods to their new
    * names and `outer` names the enclosing method (new name), static or not.
    */
  private def planned(node: GenericAstElement, scope: Map[String, String], outer: String, static: Boolean, plan: Plan): Plan = {
    def within(nodes: Seq[GenericAstElement], inScope: Map[String, String], enclosing: String, isStatic: Boolean, start: Plan): Plan =
      nodes.foldLeft(start)((done, child) => planned(child, inScope, enclosing, isStatic, done))

    node match {
      case _: JavaClassDef[?] => plan
      case JavaNew(_, _, arguments, Some(_)) => within(arguments, scope, outer, static, plan)
      case block: JavaBlock[?] =>
        val declared = block.statements.collect { case method: JavaMethodDef[?] => method }
        val named = declared.foldLeft(plan) { (done, method) =>
          val free = Iterator.from(1).map(index => if index == 1 then s"${outer}_${method.name}" else s"${outer}_${method.name}$index")
            .find(candidate => !done.taken(key(candidate))).get
          done.copy(names = done.names + (method.origin -> free), taken = done.taken + key(free),
            madeStatic = if static && !method.isStatic then done.madeStatic + method.origin else done.madeStatic)
        }
        val inScope = scope ++ declared.map(method => method.name -> named.names(method.origin))
        block.statements.foldLeft(named) {
          case (done, method: JavaMethodDef[?]) => within(method.children, inScope, done.names(method.origin), static || method.isStatic, done)
          case (done, statement) => planned(statement, inScope, outer, static, done)
        }
      case call: JavaMethodCall[?] =>
        val calling = if call.receiver.isEmpty && scope.contains(call.name) then plan.copy(calls = plan.calls + (call.origin -> scope(call.name))) else plan
        within(call.children, scope, outer, static, calling)
      case other => within(other.children, scope, outer, static, plan)
    }
  }

  /** `method` without its nested methods, and those lifted (deepest first, siblings in order) under names not `taken`,
    * with the names taken then.
    */
  private def lift[P](method: JavaMethodDef[P], taken: Set[List[String]]): (Vector[JavaMethodDef[P]], JavaMethodDef[P], Set[List[String]]) = {
    val plan = method.body.toSeq.foldLeft(Plan(Map.empty, Set.empty, Map.empty, taken))((start, body) =>
      planned(body, Map.empty, method.name, method.isStatic, start))
    val renamed = JavaAstRewrite[P, JavaMethodDef[P]](method) {
      case call: JavaMethodCall[P] @unchecked if call.receiver.isEmpty && plan.calls.contains(call.origin) =>
        call.copy(origin = origin(call.origin), name = plan.calls(call.origin))
      case inner: JavaMethodDef[P] @unchecked if plan.names.contains(inner.origin) =>
        inner.copy(origin = origin(inner.origin), name = plan.names(inner.origin),
          modifiers = if plan.madeStatic(inner.origin) then inner.modifiers :+ JavaModifier.Static else inner.modifiers)
    }
    val liftedOrigins = plan.names.keySet.map(origin)

    def isLifted(statement: JavaStatement[P]): Boolean = statement match {
      case found: JavaMethodDef[P] => liftedOrigins(found.origin)
      case _ => false
    }

    def stripped(of: JavaMethodDef[P]): JavaMethodDef[P] = JavaAstRewrite[P, JavaMethodDef[P]](of) {
      case block: JavaBlock[P] @unchecked if block.statements.exists(isLifted) => block.copy(statements = block.statements.filterNot(isLifted))
    }

    def liftedOut(of: JavaMethodDef[P]): Vector[JavaMethodDef[P]] =
      declaredIn[P](of.body.toSeq).flatMap(found => liftedOut(found) :+ stripped(found))

    (liftedOut(renamed), stripped(renamed), plan.taken)
  }
}

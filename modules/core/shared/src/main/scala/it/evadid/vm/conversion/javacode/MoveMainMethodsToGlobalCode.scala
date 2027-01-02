package it.evadid.vm.conversion.javacode

import it.evadid.vm.naming.SourceNames
import it.evadid.vm.diagnostics.CodeLocation
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.{PatternInfo}
import it.evadid.vm.conversion.layer.Program
import it.evadid.vm.conversion.layer.SameTypePattern

/** Module 4: a Java class with a program start (`static void main(String[] args)`) holds global code. Its static
  * fields, its static methods and its `main` move to a global script of their own (one per such class, in source
  * order), and references to them through the class (`Main.count`, `Main.helper()`) lose the qualifier. Instance
  * members move along and have no shared form there. Running a program runs the first global script's `main`.
  *
  * Read module by module, references name the classes with a start of the program's other modules too (`elsewhere`, from
  * their summaries, [[MoveMainMethodsToGlobalCode.entryNames]]).
  */
private[conversion] final case class MoveMainMethodsToGlobalCode[P](elsewhere: Set[String] = Set.empty) extends SameTypePattern[Program[JavaCompilationUnit[P]]] {
  override val id: String = MoveMainMethodsToGlobalCode.info.id.value

  override val relevant: Boolean = MoveMainMethodsToGlobalCode.info.relevant

  /** The classes holding a program start, in source order. */
  def entryClasses(program: Program[JavaCompilationUnit[P]]): Vector[JavaClassDef[P]] =
    program.classDefinitions.flatMap(unit => unit.statements.collect {
      case owner: JavaClassDef[P] if owner.members.exists {
        case method: JavaMethodDef[P] => MoveMainMethodsToGlobalCode.isEntryPoint(method)
        case _ => false
      } => owner
    })

  /** The program's main methods: each entry class with the method its global script starts at
    * ([[MoveMainMethodsToGlobalCode.startOf]]), in source order. A run starts at the first one.
    */
  def starts(program: Program[JavaCompilationUnit[P]]): Vector[(JavaClassDef[P], JavaMethodDef[P])] =
    entryClasses(program).flatMap(owner => MoveMainMethodsToGlobalCode.startOf(owner.members).map(owner -> _))

  override def matchesPattern(ast: Program[JavaCompilationUnit[P]]): Boolean = entryClasses(ast).nonEmpty || referencesElsewhere(ast)

  /** Whether `ast` names a class with a start of another module, whose members are global code there. */
  private def referencesElsewhere(ast: Program[JavaCompilationUnit[P]]): Boolean = elsewhere.nonEmpty && ast.subtree.exists {
    case JavaFieldAccess(_, JavaName(_, owner), _) => elsewhere(owner)
    case JavaMethodCall(_, Some(JavaName(_, owner)), _, _, _, _) => elsewhere(owner)
    case _ => false
  }

  /** The members that become global code. */
  override def replacedLocations(ast: Program[JavaCompilationUnit[P]]): Seq[CodeLocation] =
    entryClasses(ast).flatMap(_.members.filter(MoveMainMethodsToGlobalCode.movesToGlobalCode).map(member => member.origin.location))

  override protected def astWithReplacement(in: Program[JavaCompilationUnit[P]]): Program[JavaCompilationUnit[P]] = {
    val entries = entryClasses(in)
    val names = entries.map(_.name).toSet ++ elsewhere
    // The comments before the class stay before its first member.
    val commented = in.classDefinitions.flatMap(unit => MoveMainMethodsToGlobalCode.commentsBefore(unit.statements))
    val move = entries.map(owner => owner -> (commented.collectFirst { case (`owner`, comments) => comments }.getOrElse(Vector.empty) ++
      owner.members.filter(MoveMainMethodsToGlobalCode.movesToGlobalCode))).toMap
    val moved = move.values.flatten.toSet
    // Nested classes become classes next to their outer class, which becomes global code.
    val classes = in.classDefinitions.map(unit => unit.copy(statements = unit.statements.flatMap {
      case owner: JavaClassDef[P] if move.contains(owner) => owner.members.collect { case nested: JavaClassDef[P] => nested }
      case comment: JavaComment[P] if moved(comment) => Vector.empty
      case other => Vector(other)
    }))
    val global = entries.map(owner => JavaCompilationUnit(owner.origin.replacedBy(MoveMainMethodsToGlobalCode.info.id), move(owner)))

    // `Main.count` and `Main.helper()` name global code now, except a field whose name the method declares itself: that
    // reference stays qualified, and has no shared form.
    def unqualified(hidden: Set[String]): PartialFunction[JavaExpression[P], JavaExpression[P]] = {
      case JavaFieldAccess(origin, JavaName(_, owner), name) if names(owner) && !hidden(name) => JavaName(origin.replacedBy(MoveMainMethodsToGlobalCode.info.id), name)
      case JavaMethodCall(origin, Some(JavaName(_, owner)), name, arguments, callee, typeArguments) if names(owner) =>
        JavaMethodCall(origin.replacedBy(MoveMainMethodsToGlobalCode.info.id), None, name, arguments, callee, typeArguments)
    }

    def member(statement: JavaStatement[P]): JavaStatement[P] = statement match {
      case owner: JavaClassDef[P] => owner.copy(body = owner.body.copy(statements = owner.members.map(member)))
      case method: JavaMethodDef[P] => method.copy(body = method.body.map(JavaAstRewrite.expressions[P, JavaBlock[P]](_)(unqualified(MoveMainMethodsToGlobalCode.declaredIn(method)))))
      case other => JavaAstRewrite.expressions[P, JavaStatement[P]](other)(unqualified(Set.empty))
    }

    def rewritten(unit: JavaCompilationUnit[P]): JavaCompilationUnit[P] = unit.copy(statements = unit.statements.map(member))

    Program(classes.map(rewritten), in.globalCode ++ global.map(rewritten), in.unusedCode)
  }
}

private[conversion] object MoveMainMethodsToGlobalCode {
  /** Not relevant (the user's decision): it is how Java holds a program's start, and Java writes global code back as
    * `public class Main` with its static members and `main` (global code is public, so the class's name and modifiers
    * are not kept).
    */
  val info: PatternInfo = PatternInfo("java-move-main-methods-to-global-code", relevant = false)

  /** Each of `statements` that is no comment with the comments before it. */
  private def commentsBefore[P](statements: Vector[JavaStatement[P]]): Vector[(JavaStatement[P], Vector[JavaStatement[P]])] =
    statements.foldLeft((Vector.empty[(JavaStatement[P], Vector[JavaStatement[P]])], Vector.empty[JavaStatement[P]])) {
      case ((done, comments), comment: JavaComment[P]) => (done, comments :+ comment)
      case ((done, comments), other) => (done :+ (other -> comments), Vector.empty)
    }._1

  /** The names of the classes with a start that `program` (a module) defines, which its global scripts come from. */
  def entryNames[P](program: Program[JavaCompilationUnit[P]]): Set[String] =
    MoveMainMethodsToGlobalCode[P]().entryClasses(program).map(_.name).toSet

  /** `static void main(String[] args)`, or a static parameterless `main`. */
  def isEntryPoint(method: JavaMethodDef[?]): Boolean =
    method.name == SourceNames.entryFunction && method.isStatic && method.parameters.size <= 1 && method.parameters.forall(_.javaType.isInstanceOf[JavaType.ArrayOf])

  /** The method a global script (the members of a class with a program start) starts at: its `main(String[] args)`,
    * else its static parameterless `main`.
    */
  def startOf[P](members: Seq[JavaStatement[P]]): Option[JavaMethodDef[P]] = {
    val mains = members.collect { case method: JavaMethodDef[P] if isEntryPoint(method) => method }
    mains.find(_.parameters.size == 1).orElse(mains.headOption)
  }

  /** The parameters and local variables a method declares. */
  private def declaredIn(method: JavaMethodDef[?]): Set[String] =
    method.subtree.collect { case declaration: JavaVariableDeclaration[?] => declaration.name }.toSet

  private[javacode] def isInstanceMember(member: JavaStatement[?]): Boolean = member match {
    case field: JavaVariableDeclaration[?] => !field.isStatic
    case method: JavaMethodDef[?] => !method.isStatic
    case _ => false
  }

  /** Every member but nested classes moves to global code, instance members too: the lowering keeps those as unsupported
    * members, as the class with the start is the program's module. Comments move along, staying before what follows them;
    * empty statements are dropped.
    */
  private[javacode] def movesToGlobalCode(member: JavaStatement[?]): Boolean =
    !member.isInstanceOf[JavaClassDef[?]] && !member.isInstanceOf[JavaEmptyStatement[?]]
}

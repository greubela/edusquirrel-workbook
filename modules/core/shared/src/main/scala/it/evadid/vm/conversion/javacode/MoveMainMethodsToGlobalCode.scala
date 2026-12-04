package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.layer.SourceSpan
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.conversion.layer.{PatternInfo, PipelineLocation}
import it.evadid.vm.conversion.layer.Program
import it.evadid.vm.conversion.layer.SameTypePattern

/** Module 4: a Java class with a program start (`static void main(String[] args)`) holds global code. Its static
  * fields, its static methods and its `main` move to a global script of their own (one per such class, in source
  * order), and references to them through the class (`Main.count`, `Main.helper()`) lose the qualifier. Instance
  * members move along and have no shared form there. Running a program runs the first global script's `main`.
  *
  * Library classes (the generated `Turtle`, …) are their dependencies' and are left alone; they are recognized by their
  * text, so the pattern needs the module texts (`texts`, by module id).
  */
private[conversion] final case class MoveMainMethodsToGlobalCode[P](texts: Map[ModuleId, String]) extends SameTypePattern[Program[JavaCompilationUnit[P]]] {
  override val id: String = MoveMainMethodsToGlobalCode.info.id.value

  override val patternDescription: LanguageMap[HumanLanguage] = MoveMainMethodsToGlobalCode.info.description

  override val relevant: Boolean = MoveMainMethodsToGlobalCode.info.relevant

  /** The classes holding a program start, in source order. */
  def entryClasses(program: Program[JavaCompilationUnit[P]]): Vector[JavaClassDef[P]] =
    program.classDefinitions.flatMap(unit => unit.statements.collect {
      case owner: JavaClassDef[P] if !isLibrary(owner) && owner.members.exists {
        case method: JavaMethodDef[P] => MoveMainMethodsToGlobalCode.isEntryPoint(method)
        case _ => false
      } => owner
    })

  /** The program's main methods: each entry class with the method its global script starts at
    * ([[MoveMainMethodsToGlobalCode.startOf]]), in source order. A run starts at the first one.
    */
  def starts(program: Program[JavaCompilationUnit[P]]): Vector[(JavaClassDef[P], JavaMethodDef[P])] =
    entryClasses(program).flatMap(owner => MoveMainMethodsToGlobalCode.startOf(owner.members).map(owner -> _))

  override def matchesPattern(ast: Program[JavaCompilationUnit[P]]): Boolean = entryClasses(ast).nonEmpty

  /** The members that become global code. */
  override def replacedLocations(ast: Program[JavaCompilationUnit[P]]): Seq[PipelineLocation] =
    entryClasses(ast).flatMap(_.members.filter(MoveMainMethodsToGlobalCode.movesToGlobalCode).map(member => PipelineLocation.of(member.origin)))

  override protected def astWithReplacement(in: Program[JavaCompilationUnit[P]]): Program[JavaCompilationUnit[P]] = {
    val entries = entryClasses(in)
    val names = entries.map(_.name).toSet
    val move = entries.map(owner => owner -> owner.members.filter(MoveMainMethodsToGlobalCode.movesToGlobalCode)).toMap
    // Nested classes become classes next to their outer class, which becomes global code.
    val classes = in.classDefinitions.map(unit => unit.copy(statements = unit.statements.flatMap {
      case owner: JavaClassDef[P] if move.contains(owner) => owner.members.collect { case nested: JavaClassDef[P] => nested }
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

  private def isLibrary(owner: JavaClassDef[P]): Boolean = MoveMainMethodsToGlobalCode.isLibrary(texts)(owner)
}

private[conversion] object MoveMainMethodsToGlobalCode {
  /** Not relevant (the user's decision): it is how Java holds a program's start, and Java writes global code back as
    * `public class Main` with its static members and `main` (global code is public, so the class's name and modifiers
    * are not kept).
    */
  val info: PatternInfo = PatternInfo("java-move-main-methods-to-global-code", relevant = false,
    "A class with a main method holds global code: its static members and main become global code.",
    "Eine Klasse mit einer main-Methode enthält globalen Code: ihre statischen Elemente und main werden globaler Code.")

  /** `static void main(String[] args)`, or a static parameterless `main`. */
  def isEntryPoint(method: JavaMethodDef[?]): Boolean =
    method.name == "main" && method.isStatic && method.parameters.size <= 1 && method.parameters.forall(_.javaType.isInstanceOf[JavaType.ArrayOf])

  /** The method a global script (the members of a class with a program start) starts at: its `main(String[] args)`,
    * else its static parameterless `main`.
    */
  def startOf[P](members: Seq[JavaStatement[P]]): Option[JavaMethodDef[P]] = {
    val mains = members.collect { case method: JavaMethodDef[P] if isEntryPoint(method) => method }
    mains.find(_.parameters.size == 1).orElse(mains.headOption)
  }

  /** Whether `owner` is a library class (the generated `Turtle`, …), recognized by its text among the module `texts`. */
  private[javacode] def isLibrary(texts: Map[ModuleId, String])(owner: JavaClassDef[?]): Boolean =
    texts.get(owner.origin.module).exists(text => KnownDependencies.isJavaDefinition(owner.span.text(text)))

  /** The parameters and local variables a method declares. */
  private def declaredIn(method: JavaMethodDef[?]): Set[String] =
    method.subtree.collect { case declaration: JavaVariableDeclaration[?] => declaration.name }.toSet

  private[javacode] def isTrivia(statement: JavaStatement[?]): Boolean =
    statement.isInstanceOf[JavaComment[?]] || statement.isInstanceOf[JavaEmptyStatement[?]]

  private[javacode] def isInstanceMember(member: JavaStatement[?]): Boolean = member match {
    case field: JavaVariableDeclaration[?] => !field.isStatic
    case method: JavaMethodDef[?] => !method.isStatic
    case _ => false
  }

  /** Every member but nested classes moves to global code, instance members too: the lowering keeps those as unsupported
    * members, as the class with the start is the program's module. Comments and empty statements are dropped.
    */
  private[javacode] def movesToGlobalCode(member: JavaStatement[?]): Boolean = !member.isInstanceOf[JavaClassDef[?]] && !isTrivia(member)
}

package it.evadid.vm.conversion.javacode

import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.conversion.layer.{PipelineLocation, PipelineMessage, PipelineStepId}
import it.evadid.vm.conversion.layer.Program
import it.evadid.vm.conversion.layer.{ReplacementPattern, SameTypePattern}

/** Module 4: a Java class with a program start (`static void main(String[] args)`) holds global code. Its static
  * fields, its static methods and its `main` move to a global script of their own (one per such class, in source
  * order), and references to them through the class (`Main.count`, `Main.helper()`) lose the qualifier. Instance
  * members move along and have no shared form there. Running a program runs the first global script's `main`.
  *
  * Library classes (the generated `Turtle`, …) are their dependencies' and are left alone; they are recognized by their
  * text, so the pattern needs the module texts (`texts`, by module id).
  */
final case class MoveMainMethodsToGlobalCode[P](texts: Map[ModuleId, String]) extends SameTypePattern[Program[JavaCompilationUnit[P]]] {
  override val id = "java-move-main-methods-to-global-code"

  override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
    "A class with a main method holds global code: its static members and main become global code.",
    "Eine Klasse mit einer main-Methode enthält globalen Code: ihre statischen Elemente und main werden globaler Code.")

  /** The classes holding a program start, in source order. */
  def entryClasses(program: Program[JavaCompilationUnit[P]]): Vector[JavaClassDef[P]] =
    program.classDefinitions.flatMap(unit => unit.statements.collect {
      case owner: JavaClassDef[P] if !isLibrary(owner) && owner.members.exists {
        case method: JavaMethodDef[P] => MoveMainMethodsToGlobalCode.isEntryPoint(method)
        case _ => false
      } => owner
    })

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
    val global = entries.map(owner => JavaCompilationUnit(owner.origin.replacedBy(PipelineStepId(id)), move(owner)))
    // `Main.count` and `Main.helper()` name global code now, except a field whose name the method declares itself: that
    // reference stays qualified, and has no shared form.
    def unqualified(hidden: Set[String]): PartialFunction[JavaExpression[P], JavaExpression[P]] = {
      case JavaFieldAccess(origin, JavaName(_, owner), name) if names(owner) && !hidden(name) => JavaName(origin.replacedBy(PipelineStepId(id)), name)
      case JavaMethodCall(origin, Some(JavaName(_, owner)), name, arguments, callee, typeArguments) if names(owner) =>
        JavaMethodCall(origin.replacedBy(PipelineStepId(id)), None, name, arguments, callee, typeArguments)
    }
    def member(statement: JavaStatement[P]): JavaStatement[P] = statement match {
      case owner: JavaClassDef[P] => owner.copy(body = owner.body.copy(statements = owner.members.map(member)))
      case method: JavaMethodDef[P] => method.copy(body = method.body.map(JavaAstRewrite.expressions[P, JavaBlock[P]](_)(unqualified(MoveMainMethodsToGlobalCode.declaredIn(method)))))
      case other => JavaAstRewrite.expressions[P, JavaStatement[P]](other)(unqualified(Set.empty))
    }
    def rewritten(unit: JavaCompilationUnit[P]): JavaCompilationUnit[P] = unit.copy(statements = unit.statements.map(member))
    Program(in.associatedLanguage, classes.map(rewritten), in.globalCode ++ global.map(rewritten), in.unusedCode, in.containsDependencies)
  }

  private def isLibrary(owner: JavaClassDef[P]): Boolean =
    texts.get(owner.origin.module).exists(text => KnownDependencies.isJavaDefinition(owner.span.text(text)))

  /** Each global script becomes a public class again: `Main`, then `Main2`, `Main3`, … Exact for programs whose class
    * with the start is named `Main` and refers to its members without the qualifier.
    */
  override lazy val inverter: Option[ReplacementPattern[Program[JavaCompilationUnit[P]], Program[JavaCompilationUnit[P]]]] = Some(
    new SameTypePattern[Program[JavaCompilationUnit[P]]] {
      override val id = "java-global-code-to-main-classes"
      override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
        "Global code becomes a class Main with static members and a main method.",
        "Globaler Code wird eine Klasse Main mit statischen Elementen und einer main-Methode.")
      override def matchesPattern(ast: Program[JavaCompilationUnit[P]]): Boolean = ast.globalCode.nonEmpty
      override protected def astWithReplacement(in: Program[JavaCompilationUnit[P]]): Program[JavaCompilationUnit[P]] = {
        val classes = in.globalCode.zipWithIndex.map { (unit, index) =>
          val name = if index == 0 then "Main" else s"Main${index + 1}"
          val created = unit.origin.replacedBy(PipelineStepId(id))
          JavaCompilationUnit(created, Vector(JavaClassDef[P](created, name, Vector(JavaModifier.Public), Vector.empty, Vector.empty,
            JavaBlock(created, unit.statements), JavaTypeKind.Class, Vector.empty, Vector.empty, Vector.empty, Vector.empty, Vector.empty)))
        }
        in.copy(classDefinitions = in.classDefinitions ++ classes, globalCode = Vector.empty)
      }
      override val inverter: Option[ReplacementPattern[Program[JavaCompilationUnit[P]], Program[JavaCompilationUnit[P]]]] = None
    })
}

object MoveMainMethodsToGlobalCode {
  /** `static void main(String[] args)`, or a static parameterless `main`. */
  def isEntryPoint(method: JavaMethodDef[?]): Boolean =
    method.name == "main" && method.isStatic && method.parameters.size <= 1 && method.parameters.forall(_.javaType.isInstanceOf[JavaType.ArrayOf])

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

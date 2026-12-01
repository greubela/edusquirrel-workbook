package it.evadid.vm.pipeline.javacode

import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.pipeline.PipelineMessage
import it.evadid.vm.pipeline.ast.Program
import it.evadid.vm.pipeline.patterns.{ReplacementPattern, SameTypePattern}

/** Module 4: a Java class with a program start (`static void main(String[] args)`) holds global code. Its static
  * fields, its static methods and its `main` move to a global script of their own (one per such class, in source
  * order), and references to them through the class (`Main.count`, `Main.helper()`) lose the qualifier. Instance
  * members stay in the class, which disappears when nothing else remains. Running a program runs the first global
  * script's `main`.
  *
  * Library classes (the generated `Turtle`, …) are their dependencies' and are left alone; they are recognized by their
  * text, so the pattern needs the module texts in `sources`, one per class module.
  */
final case class MoveMainMethodsToGlobalCode(sources: Vector[String]) extends SameTypePattern[Program[JavaCompilationUnit]] {
  override val id = "java-move-main-methods-to-global-code"

  override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
    "A class with a main method holds global code: its static members and main become global code.",
    "Eine Klasse mit einer main-Methode enthält globalen Code: ihre statischen Elemente und main werden globaler Code.")

  /** The classes holding a program start, in source order. */
  def entryClasses(program: Program[JavaCompilationUnit]): Vector[JavaClassDef] =
    program.classDefinitions.zipWithIndex.flatMap((unit, index) => unit.statements.collect {
      case owner: JavaClassDef if !isLibrary(owner, index) && owner.members.exists {
        case method: JavaMethodDef => MoveMainMethodsToGlobalCode.isEntryPoint(method)
        case _ => false
      } => owner
    })

  override def matchesPattern(ast: Program[JavaCompilationUnit]): Boolean = entryClasses(ast).nonEmpty

  /** The members that become global code. */
  override def replacedSpans(ast: Program[JavaCompilationUnit]): Seq[SourceSpan] =
    entryClasses(ast).flatMap(_.members.filter(MoveMainMethodsToGlobalCode.movesToGlobalCode).map(_.span))

  override protected def astWithReplacement(in: Program[JavaCompilationUnit]): Program[JavaCompilationUnit] = {
    val entries = entryClasses(in)
    val names = entries.map(_.name).toSet
    val stay = entries.map(owner => owner -> owner.members.filter(MoveMainMethodsToGlobalCode.isInstanceMember)).toMap
    val move = entries.map(owner => owner -> owner.members.filter(MoveMainMethodsToGlobalCode.movesToGlobalCode)).toMap
    // Nested classes become classes next to their outer class, which stays only while it has instance members.
    val classes = in.classDefinitions.map(unit => unit.copy(statements = unit.statements.flatMap {
      case owner: JavaClassDef if stay.contains(owner) =>
        Option.when(stay(owner).nonEmpty)(owner.copy(body = owner.body.copy(statements = stay(owner)))).toVector ++
          owner.members.collect { case nested: JavaClassDef => nested }
      case other => Vector(other)
    }))
    val global = entries.map(owner => JavaCompilationUnit(owner.span, move(owner)))
    val staying = stayingNames(stay)
    // `Main.count` and `Main.helper()` name global code now, except a field whose name the method declares itself: that
    // reference stays qualified, and has no shared form.
    def unqualified(hidden: Set[String]): PartialFunction[JavaExpression, JavaExpression] = {
      case JavaFieldAccess(span, JavaName(_, owner), name) if names(owner) && !staying(owner -> name) && !hidden(name) => JavaName(span, name)
      case JavaMethodCall(span, Some(JavaName(_, owner)), name, arguments, callee) if names(owner) && !staying(owner -> name) =>
        JavaMethodCall(span, None, name, arguments, callee)
    }
    def member(statement: JavaStatement): JavaStatement = statement match {
      case owner: JavaClassDef => owner.copy(body = owner.body.copy(statements = owner.members.map(member)))
      case method: JavaMethodDef => method.copy(body = JavaAstRewrite.expressions(method.body)(unqualified(MoveMainMethodsToGlobalCode.declaredIn(method))))
      case other => JavaAstRewrite.expressions(other)(unqualified(Set.empty))
    }
    def rewritten(unit: JavaCompilationUnit): JavaCompilationUnit = unit.copy(statements = unit.statements.map(member))
    Program(in.associatedLanguage, classes.map(rewritten), in.globalCode ++ global.map(rewritten), in.unusedCode, in.containsDependencies)
  }

  private def stayingNames(stay: Map[JavaClassDef, Vector[JavaStatement]]): Set[(String, String)] = stay.toSeq.flatMap((owner, members) =>
    members.flatMap(_.asDefinition).map(definition => owner.name -> definition.identifierGiven)).toSet

  private def isLibrary(owner: JavaClassDef, module: Int): Boolean =
    sources.lift(module).exists(text => KnownDependencies.isJavaDefinition(owner.span.text(text)))

  /** Each global script becomes a public class again: `Main`, then `Main2`, `Main3`, … Exact for programs whose class
    * with the start is named `Main` and refers to its members without the qualifier.
    */
  override lazy val inverter: Option[ReplacementPattern[Program[JavaCompilationUnit], Program[JavaCompilationUnit]]] = Some(
    new SameTypePattern[Program[JavaCompilationUnit]] {
      override val id = "java-global-code-to-main-classes"
      override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
        "Global code becomes a class Main with static members and a main method.",
        "Globaler Code wird eine Klasse Main mit statischen Elementen und einer main-Methode.")
      override def matchesPattern(ast: Program[JavaCompilationUnit]): Boolean = ast.globalCode.nonEmpty
      override protected def astWithReplacement(in: Program[JavaCompilationUnit]): Program[JavaCompilationUnit] = {
        val classes = in.globalCode.zipWithIndex.map { (unit, index) =>
          val name = if index == 0 then "Main" else s"Main${index + 1}"
          JavaCompilationUnit(unit.span, Vector(JavaClassDef(unit.span, name, Vector(JavaModifier.Public), None, Vector.empty,
            JavaBlock(unit.span, unit.statements))))
        }
        in.copy(classDefinitions = in.classDefinitions ++ classes, globalCode = Vector.empty)
      }
      override val inverter: Option[ReplacementPattern[Program[JavaCompilationUnit], Program[JavaCompilationUnit]]] = None
    })
}

object MoveMainMethodsToGlobalCode {
  /** `static void main(String[] args)`, or a static parameterless `main`. */
  def isEntryPoint(method: JavaMethodDef): Boolean =
    method.name == "main" && method.isStatic && method.parameters.size <= 1 && method.parameters.forall(_.javaType.isInstanceOf[JavaType.ArrayOf])

  /** The parameters and local variables a method declares. */
  private def declaredIn(method: JavaMethodDef): Set[String] =
    method.subtree.collect { case declaration: JavaVariableDeclaration => declaration.name }.toSet

  private[javacode] def isTrivia(statement: JavaStatement): Boolean =
    statement.isInstanceOf[JavaComment] || statement.isInstanceOf[JavaEmptyStatement]

  private def isInstanceMember(member: JavaStatement): Boolean = member match {
    case field: JavaVariableDeclaration => !field.isStatic
    case method: JavaMethodDef => !method.isStatic
    case _ => false
  }

  /** Static members, and members without a shared form, move to global code; comments and empty statements are dropped. */
  private[javacode] def movesToGlobalCode(member: JavaStatement): Boolean =
    !isInstanceMember(member) && !member.isInstanceOf[JavaClassDef] && !isTrivia(member)
}

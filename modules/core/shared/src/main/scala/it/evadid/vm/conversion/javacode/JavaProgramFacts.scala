package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.conversion.layer.Program

/** What a Java program (after [[MoveMainMethodsToGlobalCode]]) declares, for the lowering's lookups: its classes,
  * their fields and methods, and global code's variables and functions. Library classes (the generated `Turtle`, …) are
  * their dependencies' and not the program's. Each node's text is its module's (`texts`, by its origin).
  */
private[javacode] final class JavaProgramFacts(val texts: Map[ModuleId, String], val program: Program[JavaCompilationUnit[?]]) {
  def text(node: JavaAstElement[?]): String = node.span.text(texts(node.origin.module))

  def isLibrary(definition: JavaClassDef[?]): Boolean = KnownDependencies.isJavaDefinition(text(definition))

  /** Every class the program defines itself, nested ones included. */
  lazy val classes: Vector[JavaClassDef[?]] = {
    def inside(statements: Seq[JavaStatement[?]]): Vector[JavaClassDef[?]] = statements.toVector.flatMap {
      case definition: JavaClassDef[?] if isLibrary(definition) => Vector.empty
      case definition: JavaClassDef[?] => definition +: inside(definition.members)
      case _ => Vector.empty
    }
    inside(program.classDefinitions.flatMap(_.statements))
  }

  def isClass(name: String): Boolean = classes.exists(_.name == name)

  /** The variables of global code and the static fields of loose code (outside any class), by name. */
  lazy val globalFields: Map[String, JavaType] =
    (program.globalCode.flatMap(_.statements.collect { case field: JavaVariableDeclaration[?] => field.name -> field.javaType }) ++
      program.classDefinitions.flatMap(_.statements.collect { case field: JavaVariableDeclaration[?] if field.isStatic => field.name -> field.javaType })).toMap

  /** The fields of the program's classes, by class and field name. */
  lazy val classFields: Map[(String, String), JavaType] = classes.flatMap(owner =>
    owner.members.collect { case field: JavaVariableDeclaration[?] => (owner.name, field.name) -> field.javaType }).toMap

  /** Methods of the program's classes and functions of global and loose code (of no class), as `(class, method)`. */
  lazy val methods: Vector[(String, JavaMethodDef[?])] =
    classes.flatMap(owner => owner.members.collect { case method: JavaMethodDef[?] => owner.name -> method }) ++
      (program.classDefinitions ++ program.globalCode).flatMap(_.statements.collect { case method: JavaMethodDef[?] => "" -> method })
}

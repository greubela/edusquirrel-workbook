package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.conversion.layer.Program

/** What a Java program (after [[MoveMainMethodsToGlobalCode]]) declares, for the lowering's lookups: its classes,
  * their fields and methods, and global code's variables and functions. Library classes (the generated `Turtle`, …) are
  * their dependencies' and not the program's. Each module's facts are its own declarations ([[of]]); a program's are
  * its modules' joined in module order ([[++]]), the whole-program facts each module is lowered with.
  *
  * @param classes every class the program defines itself, nested ones included
  * @param globalFields the variables of global code and the static fields of loose code (outside any class), by name
  * @param classFields the fields of the program's classes, by class and field name
  * @param methods methods of the program's classes and functions of global and loose code (of no class, `""`), as
  *   `(class, method, number of parameters, result type)`
  */
private[conversion] final case class JavaProgramFacts(classes: Vector[String], globalFields: Map[String, JavaType],
    classFields: Map[(String, String), JavaType], methods: Vector[(String, String, Int, Option[JavaType])]) {
  def isClass(name: String): Boolean = classes.contains(name)

  /** These facts, then `later`'s: a name both declare is `later`'s. */
  def ++(later: JavaProgramFacts): JavaProgramFacts =
    JavaProgramFacts(classes ++ later.classes, globalFields ++ later.globalFields, classFields ++ later.classFields, methods ++ later.methods)
}

private[conversion] object JavaProgramFacts {
  val empty: JavaProgramFacts = JavaProgramFacts(Vector.empty, Map.empty, Map.empty, Vector.empty)

  /** The declarations of `program`, a module or a whole program; `texts` recognize library classes. */
  def of(texts: Map[ModuleId, String], program: Program[JavaCompilationUnit[?]]): JavaProgramFacts = {
    def inside(statements: Seq[JavaStatement[?]]): Vector[JavaClassDef[?]] = statements.toVector.flatMap {
      case definition: JavaClassDef[?] if JavaLibraryClasses.isLibrary(texts)(definition) => Vector.empty
      case definition: JavaClassDef[?] => definition +: inside(definition.members)
      case _ => Vector.empty
    }
    val classes = inside(program.classDefinitions.flatMap(_.statements))
    JavaProgramFacts(classes.map(_.name),
      (program.globalCode.flatMap(_.statements.collect { case field: JavaVariableDeclaration[?] => field.name -> field.javaType }) ++
        program.classDefinitions.flatMap(_.statements.collect { case field: JavaVariableDeclaration[?] if field.isStatic => field.name -> field.javaType })).toMap,
      classes.flatMap(owner => owner.members.collect { case field: JavaVariableDeclaration[?] => (owner.name, field.name) -> field.javaType }).toMap,
      (classes.flatMap(owner => owner.members.collect { case method: JavaMethodDef[?] => (owner.name, method) }) ++
        (program.classDefinitions ++ program.globalCode).flatMap(_.statements.collect { case method: JavaMethodDef[?] => ("", method) }))
        .map((owner, method) => (owner, method.name, method.parameters.size, method.returnType)))
  }
}

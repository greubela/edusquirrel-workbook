package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.layer.{Lineage, Program}

/** What a Java program (after [[MoveMainMethodsToGlobalCode]]) declares, for the lowering's lookups: its classes,
  * their fields and methods, and global code's variables and functions. Library classes (the generated `Turtle`, …) are
  * their dependencies' and not the program's. Each module's facts are its own declarations ([[of]]); a program's are
  * its modules' joined in module order ([[++]]), the whole-program facts each module is lowered with.
  *
  * @param classes      every class the program defines itself, nested ones included
  * @param globalFields the variables of global code and the static fields of loose code (outside any class), by name
  * @param classFields  the fields of the program's classes, by class and field name
  * @param methods      methods of the program's classes and functions of global and loose code (of no class, `""`), as
  *                     `(class, method, number of parameters, result type)`
  * @param inheriting   what the program's classes hand on to the classes deriving from them, by name
  */
private[conversion] final case class JavaProgramFacts(classes: Vector[String], globalFields: Map[String, JavaType],
    classFields: Map[(String, String), JavaType], methods: Vector[(String, String, Int, Option[JavaType])],
    inheriting: Map[String, JavaInheritance]) {
  def isClass(name: String): Boolean = classes.contains(name)

  /** The class `name` and those it inherits from, nearest first. */
  def lineage(name: String): Vector[String] = Lineage.of(name, identity, inheriting.get(_).flatMap(_.superclass).toSeq)

  /** The type of the field `name` of the class `owner`, its own or an inherited one. */
  def fieldType(owner: String, name: String): Option[JavaType] = lineage(owner).flatMap(holder => classFields.get(holder -> name)).headOption

  /** These facts, then `later`'s: a name both declare is `later`'s. */
  def ++(later: JavaProgramFacts): JavaProgramFacts =
    JavaProgramFacts(classes ++ later.classes, globalFields ++ later.globalFields, classFields ++ later.classFields, methods ++ later.methods,
      inheriting ++ later.inheriting)
}

/** What a class hands on to a class deriving from it: its own superclass, and its members it hands on ([[Lineage.handsOn]]), each with
  * whether it is static, the methods by name and number of parameters.
  */
private[conversion] final case class JavaInheritance(superclass: Option[String], fields: Map[String, Boolean], methods: Map[(String, Int), Boolean])

private[conversion] object JavaInheritance {
  def of(owner: JavaClassDef[?]): JavaInheritance = JavaInheritance(owner.superclass,
    owner.members.collect { case field: JavaVariableDeclaration[?] if Lineage.handsOn(JavaModifier.visibility(field.modifiers)) => field.name -> field.isStatic }.toMap,
    owner.members.collect { case method: JavaMethodDef[?] if !method.isConstructor && Lineage.handsOn(JavaModifier.visibility(method.modifiers)) =>
      (method.name, method.parameters.size) -> method.isStatic
    }.toMap)
}

private[conversion] object JavaProgramFacts {
  val empty: JavaProgramFacts = JavaProgramFacts(Vector.empty, Map.empty, Map.empty, Vector.empty, Map.empty)

  /** The declarations of `program`, a module or a whole program, without its library classes. */
  def of(program: Program[JavaCompilationUnit[?]]): JavaProgramFacts = {
    def inside(statements: Seq[JavaStatement[?]]): Vector[JavaClassDef[?]] = statements.toVector.flatMap {
      case definition: JavaClassDef[?] if JavaLibraryClasses.isLibrary(definition) => Vector.empty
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
        .map((owner, method) => (owner, method.name, method.parameters.size, method.returnType)),
      classes.map(owner => owner.name -> JavaInheritance.of(owner)).toMap)
  }
}

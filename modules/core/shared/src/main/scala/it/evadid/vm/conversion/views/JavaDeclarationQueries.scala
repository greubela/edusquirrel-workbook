package it.evadid.vm.conversion.views

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.javacode.*
import it.evadid.vm.conversion.layer.*
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.neutral.NeutralType

/** Java's Parsed declaration instance; full syntax remains visible independently of executable support. Methods and
  * static fields outside classes (loose code, a `.jsh` module's module code) are the program's functions and
  * attributes; its other loose statements run in its start.
  */
private[conversion] object JavaDeclarationQueries extends Declarations[JavaAstElement[Parsed]] {
  private def flags(values: Vector[JavaModifier]): DeclarationModifiers = DeclarationModifiers(
    if values.contains(JavaModifier.Public) then BeVisibility.Public else if values.contains(JavaModifier.Private) then BeVisibility.Private
    else if values.contains(JavaModifier.Protected) then BeVisibility.Protected else BeVisibility.Package,
    values.contains(JavaModifier.Static), values.contains(JavaModifier.Abstract), values.contains(JavaModifier.Final))

  /** A declared type as the neutral layer reads it, generic classes as their class. */
  private def read(written: JavaType): NeutralType = JavaTypeLowering.erased(written)

  def apply(source: String, tree: JavaAstElement[Parsed]): ProgramDeclarations = {
    val lines = SourceLines(source)

    def parameter(value: JavaVariableDeclaration[Parsed]): ParameterDeclaration = ParameterDeclaration(value.name,
      Some(value.javaType.spelling + "[]" * value.bracketsAfterName + (if value.varargs then "..." else "")),
      Some(read(JavaType.arrayOf(value.javaType, value.bracketsAfterName + (if value.varargs then 1 else 0)))), value.span.text(source))

    def members(owner: JavaClassDef[Parsed], statement: JavaStatement[Parsed]): Vector[MemberDeclaration] =
      membersOf(Some(owner.name), owner.kind == JavaTypeKind.Interface, statement)

    def membersOf(ownerName: Option[String], isInterface: Boolean, statement: JavaStatement[Parsed]): Vector[MemberDeclaration] = {
      val span = statement.span
      val code = span.text(source)

      def field(value: JavaVariableDeclaration[Parsed]) = AttributeDeclaration(value.name, ownerName,
        flags(if isInterface then (value.modifiers ++ Vector(JavaModifier.Public, JavaModifier.Static, JavaModifier.Final)).distinct else value.modifiers),
        Some(value.javaType.spelling + "[]" * value.bracketsAfterName), Some(read(JavaType.arrayOf(value.javaType, value.bracketsAfterName))),
        value.value.map(_.span.text(source)), span, code)

      statement match {
        case method: JavaMethodDef[Parsed] => Vector(FunctionDeclaration(method.name, ownerName,
          flags(if isInterface then (method.modifiers ++ Vector(JavaModifier.Public) ++ Option.when(method.body.isEmpty)(JavaModifier.Abstract)).distinct else method.modifiers),
          method.returnType.map(_.spelling + "[]" * method.bracketsAfterName), method.returnType.map(returned => read(JavaType.arrayOf(returned, method.bracketsAfterName))),
          method.returnType.exists(_.spelling != "void"),
          method.parameters.map(parameter), method.body.nonEmpty,
          method.returnType.isEmpty, span, span, code, method.body.map(_.span)))
        case value: JavaVariableDeclaration[Parsed] => Vector(field(value))
        case JavaVariableDeclarations(_, values) => values.map(field)
        case _: JavaComment[Parsed] => Vector.empty
        case _ => Vector(OtherMemberDeclaration(ownerName, span, code))
      }
    }

    def classesIn(nodes: Seq[JavaAstElement[Parsed]], outer: Option[String]): Vector[ClassDeclaration] = nodes.toVector.flatMap {
      case owner: JavaClassDef[Parsed] if owner.kind == JavaTypeKind.Class || owner.kind == JavaTypeKind.Interface =>
        ClassDeclaration(owner.name, owner.span, lines.span(owner.body.span.start + 1, owner.body.span.end - 1), outer,
          owner.members.flatMap(members(owner, _)), flags(owner.modifiers).copy(isAbstract = owner.kind == JavaTypeKind.Interface || owner.modifiers.contains(JavaModifier.Abstract)),
          owner.kind == JavaTypeKind.Interface, outer.isEmpty && KnownDependencies.ofJavaClass(owner.name).nonEmpty,
          owner.extendsTypes.map(_.spelling), owner.implementsTypes.map(_.spelling), (owner.extendsTypes ++ owner.implementsTypes).map(read)) +:
          classesIn(owner.members, Some(owner.name))
      case _ => Vector.empty
    }

    val nodes = tree match {
      case unit: JavaCompilationUnit[Parsed] => unit.statements
      case node => Vector(node)
    }
    val loose = nodes.toVector.flatMap {
      case statement: (JavaMethodDef[Parsed] | JavaVariableDeclaration[Parsed] | JavaVariableDeclarations[Parsed]) =>
        membersOf(None, isInterface = false, statement)
      case _ => Vector.empty
    }
    ProgramDeclarations(classesIn(nodes, None), loose.collect { case function: FunctionDeclaration => function },
      loose.collect { case attribute: AttributeDeclaration if attribute.modifiers.isStatic => attribute }, preamble = nodes.collect {
        case declaration: JavaPackage[Parsed] => declaration.span
        case declaration: JavaImport[Parsed] => declaration.span
      })
  }
}

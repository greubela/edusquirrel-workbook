package it.evadid.vm.conversion.views

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.parsing.source.{SourceLines, SourceSpan}
import it.evadid.vm.conversion.javacode.*
import it.evadid.vm.conversion.layer.*
import it.evadid.vm.conversion.layer.Phase.Parsed

/** Java's Parsed declaration instance; full syntax remains visible independently of executable support. */
private[vm] object JavaDeclarationQueries extends Declarations[JavaAstElement[Parsed]] {
  private def flags(values: Vector[JavaModifier]): DeclarationModifiers = DeclarationModifiers(
    if values.contains(JavaModifier.Public) then BeVisibility.Public else if values.contains(JavaModifier.Private) then BeVisibility.Private
    else if values.contains(JavaModifier.Protected) then BeVisibility.Protected else BeVisibility.Package,
    values.contains(JavaModifier.Static), values.contains(JavaModifier.Abstract), values.contains(JavaModifier.Final))

  def apply(source: String, tree: JavaAstElement[Parsed]): ProgramDeclarations = {
    val lines = SourceLines(source)
    def parameter(value: JavaVariableDeclaration[Parsed]): ParameterDeclaration = ParameterDeclaration(value.name,
      Some(value.javaType.spelling + "[]" * value.bracketsAfterName + (if value.varargs then "..." else "")), value.span.text(source))
    def members(owner: JavaClassDef[Parsed], statement: JavaStatement[Parsed]): Vector[MemberDeclaration] = {
      val span = statement.span
      val code = span.text(source)
      val isInterface = owner.kind == JavaTypeKind.Interface
      def field(value: JavaVariableDeclaration[Parsed]) = AttributeDeclaration(value.name, Some(owner.name),
        flags(if isInterface then (value.modifiers ++ Vector(JavaModifier.Public, JavaModifier.Static, JavaModifier.Final)).distinct else value.modifiers),
        Some(value.javaType.spelling + "[]" * value.bracketsAfterName), value.value.map(_.span.text(source)), span, code)
      statement match {
        case method: JavaMethodDef[Parsed] => Vector(FunctionDeclaration(method.name, Some(owner.name),
          flags(if isInterface then (method.modifiers ++ Vector(JavaModifier.Public) ++ Option.when(method.body.isEmpty)(JavaModifier.Abstract)).distinct else method.modifiers),
          method.returnType.map(_.spelling + "[]" * method.bracketsAfterName), method.parameters.map(parameter), method.body.nonEmpty,
          method.returnType.isEmpty, span, span, code, method.body.map(_.span)))
        case value: JavaVariableDeclaration[Parsed] => Vector(field(value))
        case JavaVariableDeclarations(_, values) => values.map(field)
        case _: JavaComment[Parsed] => Vector.empty
        case _ => Vector(OtherMemberDeclaration(Some(owner.name), span, code))
      }
    }
    def classesIn(nodes: Seq[JavaAstElement[Parsed]], outer: Option[String]): Vector[ClassDeclaration] = nodes.toVector.flatMap {
      case owner: JavaClassDef[Parsed] if owner.kind == JavaTypeKind.Class || owner.kind == JavaTypeKind.Interface =>
        ClassDeclaration(owner.name, owner.span, lines.span(owner.body.span.start + 1, owner.body.span.end - 1), outer,
          owner.members.flatMap(members(owner, _)), flags(owner.modifiers).copy(isAbstract = owner.kind == JavaTypeKind.Interface || owner.modifiers.contains(JavaModifier.Abstract)),
          owner.kind == JavaTypeKind.Interface, KnownDependencies.isJavaDefinition(owner.span.text(source)),
          owner.extendsTypes.map(_.spelling), owner.implementsTypes.map(_.spelling)) +: classesIn(owner.members, Some(owner.name))
      case _ => Vector.empty
    }
    val nodes = tree match {
      case unit: JavaCompilationUnit[Parsed] => unit.statements
      case node => Vector(node)
    }
    ProgramDeclarations(classesIn(nodes, None), preamble = nodes.collect {
      case declaration: JavaPackage[Parsed] => declaration.span
      case declaration: JavaImport[Parsed] => declaration.span
    })
  }
}

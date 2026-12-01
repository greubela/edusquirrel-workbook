package it.evadid.vm.pipeline.javacode

import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.pipeline.ast.{Declaration, DeclaredParameter, DeclaredVisibility, StructureType, Supertype, SupertypeKind}
import it.evadid.vm.pipeline.javacode.JavaDeclarationOutline.{Annotated, Fields, Method, TypeDeclaration}

/** Java's declarations as written ([[Declaration]]): visibility from the modifiers (none is package visibility),
  * supertypes from `extends` and `implements`. Declarations the syntax tree has no form for (interfaces, annotated
  * ones) count through their outline ([[JavaDeclarationOutline]]).
  */
object JavaDeclarations {
  def of(statement: JavaStatement): Vector[Declaration] = statement match {
    case definition: JavaClassDef => Vector(Declaration(StructureType.Class, definition.name, definition.span, visibility(definition.modifiers),
      isStatic = definition.isStatic, isAbstract = definition.modifiers.contains(JavaModifier.Abstract),
      supertypes = supertypes(definition.extendsType.map(_.spelling).toVector, definition.implementsTypes.map(_.spelling)),
      members = definition.members))
    case method: JavaMethodDef => Vector(Declaration(StructureType.Function, method.name, method.span, visibility(method.modifiers),
      isStatic = method.isStatic, isAbstract = method.modifiers.contains(JavaModifier.Abstract), typeText = method.returnType.map(_.spelling),
      parameters = method.parameters.map(parameter => DeclaredParameter(parameter.name, Some(parameter.javaType.spelling)))))
    case variable: JavaVariableDeclaration => Vector(Declaration(StructureType.Variable, variable.name, variable.span,
      visibility(variable.modifiers), isStatic = variable.isStatic, typeText = Some(variable.javaType.spelling),
      typeReference = Some(JavaTypeReferences.of(variable.javaType))))
    case JavaUnsupportedStatement(span, _, Some(outline)) => outlined(span, outline)
    case _ => Vector.empty
  }

  private def outlined(span: SourceSpan, outline: JavaDeclarationOutline): Vector[Declaration] = outline match {
    case TypeDeclaration(keyword @ ("class" | "interface"), name, modifiers, extended, implemented, members) =>
      Vector(Declaration(StructureType.Class, name, span, visibility(modifiers), isStatic = modifiers.contains(JavaModifier.Static),
        isAbstract = modifiers.contains(JavaModifier.Abstract), isInterface = keyword == "interface",
        supertypes = supertypes(extended, implemented), members = members))
    case _: TypeDeclaration => Vector.empty
    case Fields(modifiers, typeText, names) => names.map(name => Declaration(StructureType.Variable, name, span, visibility(modifiers),
      isStatic = modifiers.contains(JavaModifier.Static), typeText = Some(typeText), typeReference = Some(JavaTypeReferences.ofText(typeText))))
    case Method(name, modifiers, returnType, parameters, hasBody) => Vector(Declaration(StructureType.Function, name, span,
      visibility(modifiers), isStatic = modifiers.contains(JavaModifier.Static), isAbstract = modifiers.contains(JavaModifier.Abstract),
      hasBody = hasBody, typeText = returnType, parameters = parameters.map(parameter => DeclaredParameter(parameter.name, Some(parameter.typeText)))))
    // The annotations belong to the declaration they precede.
    case Annotated(declaration) => of(declaration).map(_.copy(span = span))
  }

  private def supertypes(extended: Vector[String], implemented: Vector[String]): Vector[Supertype] =
    extended.map(Supertype(_, SupertypeKind.Extends)) ++ implemented.map(Supertype(_, SupertypeKind.Implements))

  private def visibility(modifiers: Vector[JavaModifier]): DeclaredVisibility =
    if modifiers.contains(JavaModifier.Public) then DeclaredVisibility.Public
    else if modifiers.contains(JavaModifier.Private) then DeclaredVisibility.Private
    else if modifiers.contains(JavaModifier.Protected) then DeclaredVisibility.Protected
    else DeclaredVisibility.Package
}

package it.evadid.vm.conversion.views

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.layer.*
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.scalacode.*

/** Scala's Parsed declaration instance: a class with its companion object, whose members are static, is one class; its
  * parameters are its constructor's, and those marked `val` or `var` also attributes. An object of its own is a class of
  * static members. Functions and variables outside classes are the module's.
  */
private[conversion] object ScalaDeclarationQueries extends Declarations[ScalaAstElement[Parsed]] {
  def apply(source: String, tree: ScalaAstElement[Parsed]): ProgramDeclarations = {
    val lines = SourceLines(source)

    def flags(modifiers: Vector[ScalaModifier], isStatic: Boolean, isFinal: Boolean = false) = DeclarationModifiers(ScalaProgramFacts.visibility(modifiers), isStatic,
      modifiers.contains(ScalaModifier.Abstract), isFinal || modifiers.contains(ScalaModifier.Final))

    // A constructor's `private var name: String` declares an attribute of its own; the constructor takes `name: String`.
    def signature(value: ScalaParameter[Parsed]): String =
      if value.attribute.isEmpty then value.span.text(source)
      else s"${value.name}: ${value.scalaType.spelling}" + value.default.fold("")(" = " + _.span.text(source))

    def parameter(value: ScalaParameter[Parsed]) = ParameterDeclaration(value.name, Some(value.scalaType.spelling + (if value.repeated then "*" else "")),
      Some(ScalaTypeLowering.erased(value.scalaType)), signature(value), hasDefault = value.default.nonEmpty)

    def function(value: ScalaFunctionDef[Parsed], owner: Option[String], isStatic: Boolean): FunctionDeclaration = FunctionDeclaration(value.name, owner,
      flags(value.modifiers, isStatic).copy(isAbstract = value.body.isEmpty), value.returnType.map(_.spelling), value.returnType.filter(_ != ScalaType.Unit).map(ScalaTypeLowering.erased),
      // Without a result type the last statement tells whether there is a result.
      value.returnType.fold(value.statements.filterNot(_.isTrivia).lastOption.exists(_.isInstanceOf[ScalaExpressionStatement[?]]))(_ != ScalaType.Unit),
      value.parameters.map(parameter), value.body.nonEmpty, value.name == "this", value.span, value.span, value.span.text(source), value.body.map(_.span),
      value.annotations.map("@" + _.name), value.statements.collect { case nested: ScalaFunctionDef[Parsed] => function(nested, None, isStatic = true) })

    def attribute(value: ScalaVariableDef[Parsed], owner: Option[String], isStatic: Boolean) = AttributeDeclaration(value.name, owner,
      flags(value.modifiers, isStatic, isFinal = !value.mutable), value.scalaType.map(_.spelling), value.scalaType.map(ScalaTypeLowering.erased),
      value.value.map(_.span.text(source)), value.span, value.span.text(source))

    def member(value: ScalaStatement[Parsed], owner: ScalaClassDef[Parsed]): Option[MemberDeclaration] = {
      val isStatic = owner.kind == ScalaClassKind.Object
      value match {
        case method: ScalaFunctionDef[Parsed] => Some(function(method, Some(owner.name), isStatic))
        case variable: ScalaVariableDef[Parsed] => Some(attribute(variable, Some(owner.name), isStatic))
        case _: ScalaComment[Parsed] => None
        case other => Some(OtherMemberDeclaration(Some(owner.name), other.span, other.span.text(source)))
      }
    }

    /** The constructor a class's parameters are, and the attributes among them, each declared by its parameter's text. */
    def constructor(owner: ScalaClassDef[Parsed]): Vector[MemberDeclaration] = owner.parameters.headOption.toVector.flatMap { first =>
      val span = lines.span(source.lastIndexOf('(', first.span.start), (source.indexOf(')', owner.parameters.last.span.end) max owner.parameters.last.span.end) + 1)
      owner.parameters.filter(_.attribute.nonEmpty).map(value => AttributeDeclaration(value.name, Some(owner.name),
        flags(value.modifiers, isStatic = false, isFinal = value.attribute.contains(false)), Some(value.scalaType.spelling), Some(ScalaTypeLowering.erased(value.scalaType)), None,
        value.span, value.span.text(source))) :+
        FunctionDeclaration(owner.name, Some(owner.name), DeclarationModifiers(BeVisibility.Public), None, None, returnsValue = false, owner.parameters.map(parameter),
          hasBody = false, isConstructor = true, span, span, span.text(source))
    }

    def members(owner: ScalaClassDef[Parsed]): Vector[MemberDeclaration] = constructor(owner) ++ owner.members.flatMap(member(_, owner))

    /** What stands between the braces of `owner`, or its indented lines. */
    def body(owner: ScalaClassDef[Parsed]): SourceSpan = {
      val end = owner.span.end
      val closed = end > owner.span.start && source(end - 1) == '}'
      val headerEnd = (owner.parameters.map(_.span.end) ++ owner.parents.map(_.span.end) :+ owner.span.start).max
      if closed then lines.span(source.indexOf('{', headerEnd).max(headerEnd) + 1, end - 1)
      else owner.members.headOption.fold(lines.span(end, end))(first => lines.span(first.span.start, end))
    }

    def classesIn(statements: Seq[ScalaStatement[Parsed]], outer: Option[String]): Vector[ClassDeclaration] = {
      val owners = statements.toVector.collect { case owner: ScalaClassDef[Parsed] => owner }

      def companion(owner: ScalaClassDef[Parsed]) = Option.when(owner.kind != ScalaClassKind.Object)(owners.find(other => other.kind == ScalaClassKind.Object && other.name == owner.name)).flatten

      val companions = owners.flatMap(companion)
      owners.filterNot(owner => companions.exists(_ eq owner)).flatMap { owner =>
        val (bases, interfaces) = owner.parents.map(_.scalaType).splitAt(1)
        ClassDeclaration(owner.name, owner.span, body(owner), outer, members(owner) ++ companion(owner).toVector.flatMap(members),
          flags(owner.modifiers, isStatic = owner.kind == ScalaClassKind.Object).copy(visibility = if owner.modifiers.contains(ScalaModifier.Private) then BeVisibility.Private else BeVisibility.Package,
            isAbstract = owner.kind == ScalaClassKind.Trait || owner.modifiers.contains(ScalaModifier.Abstract)),
          isInterface = owner.kind == ScalaClassKind.Trait, baseTypes = bases.map(_.spelling), interfaces = interfaces.map(_.spelling),
          supertypes = owner.parents.map(parent => ScalaTypeLowering.erased(parent.scalaType)),
          companion = companion(owner).map(found => CompanionDeclaration(found.span, body(found)))) +:
          classesIn(owner.members ++ companion(owner).toVector.flatMap(_.members), Some(owner.name))
      }
    }

    val statements = tree match {
      case unit: ScalaUnit[Parsed] => unit.statements
      case statement: ScalaStatement[Parsed] => Vector(statement)
      case _ => Vector.empty
    }
    ProgramDeclarations(classesIn(statements, None), statements.collect { case value: ScalaFunctionDef[Parsed] => function(value, None, isStatic = true) },
      statements.collect { case value: ScalaVariableDef[Parsed] => attribute(value, None, isStatic = true) }, preamble = statements.collect {
        case declaration: ScalaPackage[Parsed] => declaration.span
        case declaration: ScalaImport[Parsed] => declaration.span
      })
  }
}

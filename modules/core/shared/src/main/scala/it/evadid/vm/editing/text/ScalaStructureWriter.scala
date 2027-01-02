package it.evadid.vm.editing.text

import it.evadid.core.datastructures.language.AppLanguage.{ProgrammingLanguage, Scala}
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{AttributeDeclaration, ClassDeclaration, ParameterDeclaration, SourceLines, SourceSpan, SourceText}

import java.util.regex.Pattern

/** Scala's [[StructureWriter]]: members go at the end of their class, static ones of its companion `object`, which an
  * owner's text holds beside the class; module members go at the module code's end. A constructor is the class's
  * parameters, and an attribute it assigns is one of them (`class Dog(var name: String)`).
  */
object ScalaStructureWriter extends StructureWriter {
  override def language: ProgrammingLanguage = Scala

  override def typesRequired: Boolean = true

  override def visibilities: Vector[BeVisibility] = Vector(BeVisibility.Public, BeVisibility.Protected, BeVisibility.Private)

  override def staticAttributes: Boolean = true

  override def constructorAddsAttributes: Boolean = true

  override def newFunction: StructureEdits.Function = StructureEdits.Function("newFunction", returnType = "Unit")

  override def newAttribute: StructureEdits.Attribute = StructureEdits.Attribute("value", "Int")

  override def parametersExample: String = "count: Int, label: String"

  override def readable(code: String): Boolean = ProgrammingStateConverter.source(code, Scala).unreadable.isEmpty

  override def classSource(name: String): String = s"class $name {\n}\n"

  override def function(name: String, parameters: String, returnType: String, isStatic: Boolean, inModuleCode: Boolean): String =
    s"def $name($parameters): $returnType = {\n    \n}"

  override def keyword(visibility: BeVisibility): String = visibility match {
    case BeVisibility.Private => "private"
    case BeVisibility.Protected => "protected"
    case BeVisibility.Public | BeVisibility.Package => ""
  }

  /** `declaration` with the modifier of `visibility` before it. */
  private def visible(visibility: BeVisibility, declaration: String): String = s"${keyword(visibility)} $declaration".trim

  private def declared(value: StructureEdits.Attribute, mark: String, initializer: Option[String]): String =
    visible(value.visibility, s"$mark ${value.name}: ${value.typeText}") + initializer.fold("")(" = " + _)

  /** A `var` with a value: Scala declares none without. */
  override def attribute(value: StructureEdits.Attribute, inModuleCode: Boolean): String =
    declared(if inModuleCode then value.copy(visibility = BeVisibility.Public) else value, "var",
      Some(value.initializer).filter(_.nonEmpty).orElse(Some(startingValue(value.typeText))))

  /** What Scala starts a variable of the type written `typeText` with. */
  private def startingValue(typeText: String): String = typeText match {
    case "Int" | "Long" | "Short" | "Byte" => "0"
    case "Double" | "Float" => "0.0"
    case "Boolean" => "false"
    case "String" => "\"\""
    case "Char" => "' '"
    case _ => "null"
  }

  /** In place, as `val` or `var` and, where the class takes its value as a parameter, without one; a static attribute is
    * the companion's.
    */
  override def changed(before: AttributeDeclaration, after: StructureEdits.Attribute, inModuleCode: Boolean): Option[String] =
    Option.when(inModuleCode || before.modifiers.isStatic == after.isStatic) {
      if before.initializer.isEmpty && after.initializer.isEmpty then declared(after, mark(before), None)
      else if before.modifiers.isFinal then declared(after, "val", Some(after.initializer).filter(_.nonEmpty).orElse(before.initializer))
      else attribute(after, inModuleCode)
    }

  private def mark(attribute: AttributeDeclaration): String = if attribute.modifiers.isFinal then "val" else "var"

  override def assigns(parameter: ParameterDeclaration, attributes: Vector[AttributeDeclaration]): Boolean = true

  /** `ownerText` with the class taking `parameters`; an attribute of the class among the `assigned` ones is then declared
    * by its parameter, as it was. A class that takes parameters already has its constructor and stays as it is.
    */
  override def withConstructor(ownerText: String, className: String, parameters: String, assigned: Vector[String]): String =
    classOf(ownerText).fold(ownerText) { owner =>
      val header = (".*?\\bclass\\s+" + Pattern.quote(className)).r.findPrefixOf(ownerText.substring(owner.span.start, owner.body.start).replaceAll("\\s", " "))
      header.map(owner.span.start + _.length).fold(ownerText) { at =>
        val without = """^\s*\(\s*\)""".r.findFirstIn(ownerText.substring(at)).fold(0)(_.length)
        if ownerText.substring(at).stripLeading.startsWith("(") && without == 0 then ownerText
        else {
          val before = owner.attributes.filterNot(_.modifiers.isStatic)
          val taken = separate(parameters).map(text => assigned.find(name => text.takeWhile(_ != ':').trim == name).fold(text) { name =>
            before.find(_.name == name).fold(s"var $text")(attribute => visible(attribute.modifiers.visibility, s"${mark(attribute)} $text"))
          })
          val moved = before.filter(attribute => assigned.contains(attribute.name)).map { attribute =>
            val end = ownerText.indexOf('\n', attribute.span.end)
            (SourceLines.lineStart(ownerText, attribute.span.start), if end < 0 then attribute.span.end else end + 1, "")
          }
          SourceText.replaced(ownerText, (at, at + without, taken.mkString("(", ", ", ")")) +: moved)
        }
      }
    }

  /** The parameters written in `parameters`, as the class then declares them. */
  private def separate(parameters: String): Vector[String] = {
    val header = s"class Parameters($parameters)"
    val declared = ProgrammingStateConverter.source(header, Scala).declarations
    declared.allFunctions.find(_.isConstructor).fold(Vector(parameters))(_.parameters.map(parameter =>
      declared.topLevelClasses.flatMap(_.attributes).find(_.name == parameter.name).fold(parameter.text)(_.code)))
  }

  override def inserted(ownerText: String, declaration: String, isStatic: Boolean, inModuleCode: Boolean): String =
    if inModuleCode then (ownerText.stripTrailing + "\n\n" + declaration).trim + "\n"
    else classOf(ownerText).fold(ownerText) { owner =>
      if !isStatic || owner.modifiers.isStatic then atEnd(ownerText, owner.body, declaration)
      else owner.companion.fold(s"${ownerText.stripTrailing}\n\nobject ${owner.name} {\n${SourceText.indent(declaration)}\n}\n")(companion => atEnd(ownerText, companion.body, declaration))
    }

  private def classOf(ownerText: String): Option[ClassDeclaration] =
    ProgrammingStateConverter.source(ownerText, Scala).declarations.topLevelClasses.headOption

  /** `text` with `declaration` as the last member of the class whose `body` is its text between braces, its indented lines
    * or, for a class without members, empty.
    */
  private def atEnd(text: String, body: SourceSpan, declaration: String): String = {
    val (before, after) = (text.substring(0, body.end).stripTrailing, text.substring(body.end))
    val members = text.substring(body.start, body.end)
    val separator = if members.isBlank then "\n" else "\n\n"
    if after.startsWith("}") then before + separator + SourceText.indent(declaration) + "\n" + after
    else if members.isBlank then s"$before {\n${SourceText.indent(declaration)}\n}$after"
    else before + separator + SourceText.indent(declaration, body.start - SourceLines.lineStart(text, body.start)) + after
  }

  override def placeholder: Option[String] = None
}

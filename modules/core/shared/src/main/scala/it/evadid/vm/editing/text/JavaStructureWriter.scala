package it.evadid.vm.editing.text

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage}
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.{AttributeDeclaration, ClassDeclaration, ParameterDeclaration}

/** Java's [[StructureWriter]]: members go before their class's closing brace (a `.jsh` module's at its end). */
object JavaStructureWriter extends StructureWriter {
  override def language: ProgrammingLanguage = Java

  override def typesRequired: Boolean = true

  /** Stored under the first class it declares, unless `owner` or one of `others` already has that name (so an edited
    * declaration keeps its position under its new name).
    */
  override def ownerAfter(owner: BeEntityName, code: String, others: Seq[BeEntityName]): BeEntityName =
    ProgrammingStateConverter.source(code, Java).declarations.classes.headOption
      .map(declared => BeEntityName.fromCodeString(declared.name))
      .filterNot(name => (owner +: others).exists(ProgramOwners.sameName(_, name))).getOrElse(owner)

  override def readable(code: String): Boolean = JavaMethodEditing.parses(code)

  override def classSource(name: String): String = s"class $name {\n}\n"

  override def function(name: String, parameters: String, returnType: String, isStatic: Boolean, inModuleCode: Boolean): String =
    methodDeclaration(returnType, name, parameters, isStatic)

  override def constructor(className: String, parameters: String, assigned: Vector[String]): String =
    s"public $className($parameters) {\n${assigned.map(name => s"    this.$name = $name;").mkString("\n")}\n  }"

  override def assigns(parameter: ParameterDeclaration, attributes: Vector[AttributeDeclaration]): Boolean =
    attributes.exists(_.name == parameter.name)

  /** The modifier written for `visibility`; none for package visibility. */
  def keyword(visibility: BeVisibility): String = visibility match {
    case BeVisibility.Public => "public"
    case BeVisibility.Private => "private"
    case BeVisibility.Protected => "protected"
    case BeVisibility.Package => ""
  }

  override def attribute(value: StructureEdits.Attribute, inModuleCode: Boolean): String = {
    Seq(keyword(value.visibility), if value.isStatic then "static" else "", value.typeText, value.name).filter(_.nonEmpty).mkString(" ") +
      Option.when(value.initializer.nonEmpty)(s" = ${value.initializer}").getOrElse("") + ";"
  }

  override def inserted(ownerText: String, declaration: String, inModuleCode: Boolean): String =
    (if inModuleCode then JavaMethodEditing.discover(ownerText, PythonMethodEditing.module) else JavaMethodEditing.discover(ownerText))
      .headOption.fold(ownerText)(insertMethod(ownerText, _, declaration))

  override def placeholder: Option[String] = None

  def methodDeclaration(returnType: String, name: String, parameters: String, isStatic: Boolean): String = {
    val modifiers = if isStatic then "public static" else "public"
    s"$modifiers $returnType $name($parameters) {\n    \n  }"
  }

  /** `source` with `declaration` before the closing brace of `owner`, in the source's line separators. */
  def insertMethod(source: String, owner: ClassDeclaration, declaration: String): String = {
    val brace = owner.body.end
    val newline = "\r\n|\r|\n".r.findFirstIn(source).getOrElse("\n")
    val inserted = declaration.replaceAll("\r\n|\r|\n", newline)
    source.substring(0, brace) + s"$newline  $inserted$newline" + source.substring(brace)
  }
}

package it.evadid.vm.conversion.pythoncode

import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.binding.WrittenForms
import it.evadid.vm.conversion.layer.{PatternInfo, PipelineMessage}
import it.evadid.vm.conversion.neutral.NeutralCountingHead
import it.evadid.vm.types.BeDataType

/** The forms Python's writer writes otherwise than a Python source may, by the types binding knows: it writes every
  * type (a variable's where it is first assigned, a function's parameters and result, a class's attributes). Binding
  * reports each at the source it changes, so normalizing and converting say what they add.
  */
private[conversion] object PythonWrittenForms extends WrittenForms {
  val variableTypeWritten: PatternInfo = PatternInfo("python-variable-type-written", relevant = true,
    "A variable is written with its type where it is first assigned: x = 5 becomes x: int = 5.",
    "Eine Variable wird mit ihrem Typ geschrieben, wo sie zuerst zugewiesen wird: Aus x = 5 wird x: int = 5.",
    "Une variable est écrite avec son type là où elle est affectée pour la première fois : x = 5 devient x: int = 5.")

  val signatureTypesWritten: PatternInfo = PatternInfo("python-signature-types-written", relevant = true,
    "A function is written with the types of its parameters and result that its uses show: def area(w, h) becomes def area(w: int, h: int) -> int.",
    "Eine Funktion wird mit den Typen ihrer Parameter und ihres Ergebnisses geschrieben, die ihre Verwendung zeigt: Aus def area(w, h) wird def area(w: int, h: int) -> int.",
    "Une fonction est écrite avec les types de ses paramètres et de son résultat que ses usages montrent : def area(w, h) devient def area(w: int, h: int) -> int.")

  val attributeTypeWritten: PatternInfo = PatternInfo("python-attribute-type-written", relevant = true,
    "A class's attributes are declared with their types at the top of the class: self.name = name adds name: str.",
    "Die Attribute einer Klasse werden oben in der Klasse mit ihrem Typ deklariert: self.name = name ergänzt name: str.",
    "Les attributs d’une classe sont déclarés avec leur type en haut de la classe : self.name = name ajoute name: str.")

  override val patterns: Vector[PatternInfo] = Vector(variableTypeWritten, signatureTypesWritten, attributeTypeWritten)

  override def taken(value: BeExpression, wanted: BeDataType): Option[PatternInfo] = None

  override def loop(head: NeutralCountingHead, loop: BeExpression): Option[PatternInfo] = None

  override def division(dividend: BeExpression, divisor: BeExpression): Option[(BeExpression, BeExpression, Option[PatternInfo])] = None

  override def variableTyped(name: String, dataType: BeDataType): Option[PatternInfo] = typeName(dataType).map { spelled =>
    variableTypeWritten.copy(description = PipelineMessage(
      s"$name is written with its type where it is first assigned: $name: $spelled.",
      s"$name wird mit seinem Typ geschrieben, wo es zuerst zugewiesen wird: $name: $spelled.",
      s"$name est écrit avec son type là où il est affecté pour la première fois : $name: $spelled."))
  }

  override def signatureTyped(function: String, parameters: Seq[(String, BeDataType)], result: Option[BeDataType]): Option[PatternInfo] = {
    val typed = parameters.flatMap((name, dataType) => typeName(dataType).map(spelled => s"$name: $spelled")) ++
      result.flatMap(typeName).map(spelled => s"-> $spelled")
    Option.when(typed.nonEmpty)(signatureTypesWritten.copy(description = PipelineMessage(
      s"def $function is written with the types of its parameters and result: ${typed.mkString(", ")}.",
      s"def $function wird mit den Typen seiner Parameter und seines Ergebnisses geschrieben: ${typed.mkString(", ")}.",
      s"def $function est écrite avec les types de ses paramètres et de son résultat : ${typed.mkString(", ")}.")))
  }

  override def attributeTyped(owner: String, name: String, dataType: BeDataType, isStatic: Boolean): Option[PatternInfo] =
    typeName(dataType).map(spelled => if isStatic then s"ClassVar[$spelled]" else spelled).map { spelled =>
      attributeTypeWritten.copy(description = PipelineMessage(
        s"The attribute $name of $owner is declared with its type at the top of the class: $name: $spelled.",
        s"Das Attribut $name von $owner wird oben in der Klasse mit seinem Typ deklariert: $name: $spelled.",
        s"L’attribut $name de $owner est déclaré avec son type en haut de la classe : $name: $spelled."))
    }

  private val names = PythonNames(English)

  /** `dataType` as Python's annotations spell it (a value of any type as `Any`). */
  private def typeName(dataType: BeDataType): Option[String] = Some(names.typeName(dataType))
}

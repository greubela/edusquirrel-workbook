package it.evadid.vm.conversion.writing

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.conversion.layer.{PipelineDiagnostic, PipelineMessage}
import it.evadid.vm.naming.{BeEntityName, SourceNames}
import it.evadid.vm.code.usage.{BeAssignVariable, BeUseValue}
import it.evadid.vm.types.{BeDataType, BeUseValueReference}

/** A text writer's names that its language uses itself, keywords (`new`) and names of its own library (`Math`,
  * `print`), are written with a trailing underscore ([[SourceNames.identifier]]); the writer spells them so wherever it
  * writes them and reports each name once, as it writes (`messages`). Read back, the underscore is dropped again, so
  * the name is kept apart in this language only.
  */
private[conversion] final class NamesKeptApart(override val id: String, language: ProgrammingLanguage, languageName: String,
    keyword: String, libraryName: String) extends WritingPattern {
  override val relevant = true
  override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
    s"Names that are keywords in $languageName ($keyword) or that could otherwise hide a name of its own library ($libraryName) are renamed with a trailing underscore (${keyword}_, ${libraryName}_).",
    s"Namen, die in $languageName Schlüsselwörter sind ($keyword) oder sonst einen Namen der eigenen Bibliothek verdecken könnten ($libraryName), werden mit einem Unterstrich am Ende umbenannt (${keyword}_, ${libraryName}_).",
    s"Les noms qui sont des mots-clés en $languageName ($keyword) ou qui pourraient sinon masquer un nom de sa propre bibliothèque ($libraryName) sont renommés avec un tiret bas final (${keyword}_, ${libraryName}_).")

  /** One message per name of `expression`'s classes, functions and variables that is kept apart, in the order they
    * appear; `spelled` gives a function's or variable's name as the writer spells it before keeping it apart.
    */
  def messages(expression: BeExpression, spelled: BeEntityName => String): Vector[PipelineDiagnostic] = {
    val defined = expression.subtree.toVector.flatMap {
      case owner: BeDefineClass => BeDataType.ClassType(owner.name).capitalized +:
        ((owner.attributes ++ owner.staticAttributes).map(attribute => spelled(attribute.name)) ++
          owner.methods.flatMap(method => (method.functionTypeInfo.isNamed.filter(_ => method.functionTypeInfo.funcType != BeDefineFunction.Constructor) ++
            method.inputs.map(_.name)).map(spelled)))
      case function: BeDefineFunction => (function.functionTypeInfo.isNamed.filter(_ => function.functionTypeInfo.funcType != BeDefineFunction.Constructor) ++
        function.inputs.map(_.name)).map(spelled)
      case variable: BeDefineVariable => Seq(spelled(variable.name))
      case BeAssignVariable(variable, _) => Seq(spelled(variable.name))
      case BeUseValue(BeUseValueReference(variable), _) => Seq(spelled(variable.name))
      case _ => Nil
    }.distinct
    defined.flatMap(name => SourceNames.keptApart(name, language).map { reason =>
      val written = SourceNames.identifier(name, language)
      applied(reason match {
        case SourceNames.KeptApart.Keyword => PipelineMessage(
          s"$name is renamed to $written, also where it is used, because $name is a keyword in $languageName.",
          s"$name wird in $written umbenannt, auch wo es verwendet wird, weil $name in $languageName ein Schlüsselwort ist.",
          s"$name est renommé en $written, aussi là où il est utilisé, car $name est un mot-clé en $languageName.")
        case SourceNames.KeptApart.LibraryName => PipelineMessage(
          s"$name is renamed to $written, also where it is used, because it could otherwise hide $languageName's own $name.",
          s"$name wird in $written umbenannt, auch wo es verwendet wird, weil es sonst ${languageName}s eigenes $name verdecken könnte.",
          s"$name est renommé en $written, aussi là où il est utilisé, car il pourrait sinon masquer le $name propre à $languageName.")
      })
    })
  }
}

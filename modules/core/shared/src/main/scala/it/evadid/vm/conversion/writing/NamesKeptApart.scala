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
    s"Names $languageName uses itself, its keywords ($keyword) and the names of its own library ($libraryName), are written with a trailing underscore (${keyword}_, ${libraryName}_).",
    s"Namen, die $languageName selbst verwendet, also Schlüsselwörter ($keyword) und Namen der eigenen Bibliothek ($libraryName), werden mit einem Unterstrich am Ende geschrieben (${keyword}_, ${libraryName}_).",
    s"Les noms que $languageName utilise lui-même, ses mots-clés ($keyword) et les noms de sa propre bibliothèque ($libraryName), s’écrivent avec un tiret bas final (${keyword}_, ${libraryName}_).")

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
          s"$name is a keyword in $languageName: the program's $name is written as $written, also where it is used.",
          s"$name ist in $languageName ein Schlüsselwort: Im Programm wird es als $written geschrieben, auch wo es verwendet wird.",
          s"$name est un mot-clé en $languageName : celui du programme s’écrit $written, aussi là où il est utilisé.")
        case SourceNames.KeptApart.LibraryName => PipelineMessage(
          s"The name $name belongs to $languageName's own library: the program's $name is written as $written, also where it is used.",
          s"Der Name $name gehört in $languageName zur eigenen Bibliothek: Im Programm wird er als $written geschrieben, auch wo er verwendet wird.",
          s"Le nom $name appartient à la bibliothèque propre de $languageName : celui du programme s’écrit $written, aussi là où il est utilisé.")
      })
    })
  }
}

package it.evadid.vm.conversion.writing

import it.evadid.vm.diagnostics.Diagnostic
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.conversion.layer.{Messages}
import it.evadid.vm.naming.{BeEntityName, SourceNames}
import it.evadid.vm.code.usage.{BeAssignVariable, BeUseValue}
import it.evadid.vm.types.{BeDataType, BeUseValueReference}

/** A text writer's names that its language uses itself, keywords (`new`) and names of its own library (`Math`,
  * `print`), are written with a trailing underscore ([[SourceNames.identifier]]); the writer spells them so wherever it
  * writes them and reports each name once, as it writes (`messages`). Read back, the underscore is dropped again, so
  * the name is kept apart in this language only. Each language's writer names its own pattern (`id`), described by its
  * entry `Message-Pattern-<id>`.
  */
private[conversion] abstract class NamesKeptApart(language: ProgrammingLanguage, languageName: String) extends WritingPattern {
  override val relevant = true

  /** One message per name of `expression`'s classes, functions and variables that is kept apart, in the order they
    * appear; `spelled` gives a function's or variable's name as the writer spells it before keeping it apart.
    */
  def messages(expression: BeExpression, spelled: BeEntityName => String): Vector[Diagnostic] = {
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
        case SourceNames.KeptApart.Keyword =>
          Messages("NameKeptApartKeyword", Messages.code(name), Messages.code(written), Messages.code(name), Messages.code(languageName))
        case SourceNames.KeptApart.LibraryName =>
          Messages("NameKeptApartLibraryName", Messages.code(name), Messages.code(written), Messages.code(name), Messages.code(languageName))
      })
    })
  }
}

package it.evadid.vm.conversion.pythoncode

import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.usage.{BeCallTarget, BeFunctionCall}
import it.evadid.vm.conversion.layer.{PipelineDiagnostic, PipelineMessage}
import it.evadid.vm.naming.BeEntityName

/** Python defines one function per name in a module or class, while the shared tree tells overloads apart by their
  * number of parameters. The writer names them apart: of the functions (or one class's methods) of one name, the one
  * with the fewest parameters keeps it, each other one is `name_<count>` (a name the program does not use otherwise).
  * The module meta information records these names ([[it.evadid.vm.conversion.project.ModuleMeta.overloads]]), and
  * reading names them as before ([[it.evadid.vm.conversion.neutral.NeutralTree.withFunctionNames]]).
  */
private[conversion] object PythonOverloads {
  /** One overload written under another name. */
  final case class Renamed(definition: BeDefineFunction, spelled: String, written: String)

  /** The overloads of `expression` Python writes under other names, names spelled in `humanLanguage`. */
  def renamed(expression: BeExpression, humanLanguage: HumanLanguage): Vector[Renamed] = {
    val names = PythonNames(humanLanguage)
    def spelled(definition: BeDefineFunction) = names.entityName(definition.functionTypeInfo.displayName)
    val definitions = expression.subtree.collect {
      case definition: BeDefineFunction if definition.functionTypeInfo.isNamed.nonEmpty &&
        definition.functionTypeInfo.funcType != BeDefineFunction.Constructor => definition
    }
    val used = expression.subtree.flatMap {
      case definition: BeDefineFunction => definition.functionTypeInfo.isNamed.toSeq
      case variable: BeDefineVariable => Seq(variable.name)
      case owner: BeDefineClass => Seq(owner.name)
      case call: BeFunctionCall => call.funcDef.functionTypeInfo.isNamed.toSeq
      case _ => Nil
    }.map(names.entityName).toSet
    val overloads = definitions.groupBy(definition => owner(definition) -> spelled(definition)).toVector.sortBy(group => definitions.indexOf(group._2.head))
      .flatMap((_, group) => group.sortBy(_.inputs.size).dropWhile(_.inputs.size == group.map(_.inputs.size).min))
    overloads.foldLeft((Vector.empty[Renamed], used)) { case ((done, taken), definition) =>
      val base = s"${spelled(definition)}_${definition.inputs.size}"
      val written = (Iterator.single(base) ++ Iterator.from(2).map(index => s"${base}_$index")).find(!taken(_)).get
      (done :+ Renamed(definition, spelled(definition), written), taken + written)
    }._1
  }

  /** `expression` with the overloads `renamed` names under their written names, their calls too. */
  def named(expression: BeExpression, renamed: Vector[Renamed]): BeExpression = if renamed.isEmpty then expression else {
    val written = renamed.map(overload => key(overload.definition) -> BeEntityName.fromCodeString(overload.written)).toMap
    def rename(definition: BeDefineFunction) = written.get(key(definition)).fold(definition)(name =>
      definition.copy(functionTypeInfo = definition.functionTypeInfo.copy(isNamed = Some(name))))
    def rewrite(node: BeExpression): BeExpression = BeExpression.rewritten(node) {
      case definition: BeDefineFunction if written.contains(key(definition)) =>
        rename(definition).copy(body = rewrite(definition.body).asInstanceOf[BeSequence])
      case BeFunctionCall(target, arguments) if written.contains(key(target.definition)) =>
        val definition = rename(target.definition)
        BeFunctionCall(target match {
          case BeCallTarget.Function(_) => BeCallTarget.Function(definition)
          case BeCallTarget.InstanceMethod(instance, _) => BeCallTarget.InstanceMethod(rewrite(instance), definition)
          case BeCallTarget.StaticMethod(_) => BeCallTarget.StaticMethod(definition)
          case BeCallTarget.Constructor(_) => BeCallTarget.Constructor(definition)
        }, arguments.map((parameter, value) => parameter -> rewrite(value)))
    }
    rewrite(expression)
  }

  /** What the module meta information records: each written name with the name it overloads. */
  def names(renamed: Vector[Renamed]): Map[String, String] = renamed.map(overload => overload.written -> overload.spelled).toMap

  /** A note for each renamed overload: Python shows it under another name. */
  def diagnostics(expression: BeExpression): Vector[PipelineDiagnostic] = renamed(expression, English).map { overload =>
    val parameters = overload.definition.inputs.map(input => PythonNames(English).entityName(input.name)).mkString(", ")
    val signature = s"${owner(overload.definition).fold("")(_ + ".")}${overload.spelled}($parameters)"
    PipelineDiagnostic(PipelineMessage(s"Python defines one function per name: the overload $signature is named ${overload.written}.",
      s"Python definiert eine Funktion je Namen: die Überladung $signature heißt ${overload.written}."))
  }

  private def owner(definition: BeDefineFunction): Option[String] =
    definition.functionTypeInfo.isMethodInClass.map(owner => PythonNames(English).className(owner.name))

  /** An overload's identity: its class, its name and its number of parameters. */
  private def key(definition: BeDefineFunction): (Option[String], String, Int) =
    (definition.functionTypeInfo.isMethodInClass.map(_.name.universalInterpretation()),
      definition.functionTypeInfo.displayName.universalInterpretation(), definition.inputs.size)
}

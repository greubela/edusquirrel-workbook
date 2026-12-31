package it.evadid.vm.live

import it.evadid.vm.conversion.layer.ParameterDeclaration
import it.evadid.vm.uml.UmlMember

/** A call the live mode offers, `callee` as the program writes it: a class (`Point`), an object's method (`abc.move`),
  * a static method (`Point.origin`) or a function (`square`). `label` names it in a menu, `declared` are the parameters
  * it declares and `gives` what it leaves.
  */
final case class LiveCall(callee: String, label: String, declared: Vector[ParameterDeclaration], gives: LiveCall.Gives) {
  /** The parameters a call passes: the declared ones without markers such as a lone `*`. */
  val parameters: Vector[ParameterDeclaration] = declared.filterNot(_.isMarker)

  /** Whether `parameter` takes any number of values (`*args`), so everything before it must be passed by position too. */
  private def takesRest(parameter: ParameterDeclaration): Boolean = parameter.text.startsWith("*") && !parameter.text.startsWith("**")

  /** The parameters `arguments` (expressions by parameter, empty where none was entered) must still give: those without
    * default value, and all before a `*args` that got a value.
    */
  def missing(arguments: Seq[String]): Vector[ParameterDeclaration] = {
    val passed = parameters.zipWithIndex.map((parameter, index) => parameter -> arguments.lift(index).exists(!_.isBlank))
    val byPosition = passed.lastIndexWhere((parameter, entered) => entered && takesRest(parameter))
    passed.zipWithIndex.collect { case ((parameter, false), index)
      if !parameter.text.startsWith("*") && (!parameter.hasDefault || index < byPosition) => parameter
    }
  }

  /** The line of the program that makes this call with `arguments`, by parameter: arguments left out keep their
    * defaults; those after one, and those Python takes only so, are passed by name. With a `name` the line keeps the
    * result in that variable; without one it prints a value the call returns.
    */
  def line(arguments: Seq[String], name: Option[String]): String = {
    val passed = parameters.zip(arguments.map(_.trim))
    val byName = passed.dropWhile(_._2.nonEmpty).map(_._1).toSet ++ declared.dropWhile(!_.text.startsWith("*"))
    val call = passed.collect {
      case (parameter, argument) if argument.nonEmpty =>
        if byName(parameter) && !parameter.text.startsWith("*") then s"${parameter.name}=$argument" else argument
    }.mkString(s"$callee(", ", ", ")")
    name.fold(if gives == LiveCall.Gives.Nothing then call else s"print($call)")(variable => s"$variable = $call")
  }
}

object LiveCall {
  /** What a call leaves: a new object, which needs a name, a value it returns, which may get one, or nothing. */
  enum Gives {
    case Object, Value, Nothing
  }

  /** The call of the function `member`, written `callee`. */
  private[live] def of(callee: String, member: UmlMember): LiveCall =
    LiveCall(callee, member.label.stripPrefix(member.visibility.symbol), member.parameters,
      if member.returnsValue then Gives.Value else Gives.Nothing)
}

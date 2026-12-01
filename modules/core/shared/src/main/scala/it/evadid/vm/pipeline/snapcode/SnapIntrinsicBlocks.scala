package it.evadid.vm.pipeline.snapcode

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.workbook.interactions.programming.state.snap.SnapNodes.*
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel.{Node, SnapElement}

/** Small native Snap reporters for shared operations with no primitive block. No XML is read by the writer. */
private[snapcode] object SnapIntrinsicBlocks {
  private def literal(value: String) = element("l")(text(value)*)
  private def block(selector: String)(inputs: Node*) = element("block", "s" -> selector)(inputs*)
  private def variable(name: String) = emptyElement("block", "var" -> name)
  private def variadic(selector: String)(values: Node*) = block(selector)(element("list")(values*))
  private def length(value: Node) = block("reportTextAttribute")(element("l")(element("option")(text("length")*)), value)
  private def report(value: Node) = block("doReport")(value)
  private def assign(name: String, value: Node) = block("doSetVar")(literal(name), value)
  private def increment(name: String, amount: String) = block("doChangeVar")(literal(name), literal(amount))
  private def until(condition: Node, statements: Node*) = block("doUntil")(condition, element("script")(statements*))

  private final case class Reporter(spec: String, parameters: Seq[String], predicate: Boolean, statements: Vector[Node]) {
    def definition: SnapElement = element("block-definition", "s" -> spec,
      "type" -> (if predicate then "predicate" else "reporter"), "category" -> "operators")(
      element("inputs")(parameters.map(_ => element("input", "type" -> "%s")())*), element("script")(statements*))
  }
  private val contains = Reporter("text contains %'text' %'part'", Seq("text", "part"), true, Vector(
    report(variadic("reportVariadicOr")(
      variadic("reportVariadicEquals")(variable("part"), literal("")),
      variadic("reportVariadicGreaterThan")(
        block("reportListAttribute")(element("l")(element("option")(text("length")*)),
          block("reportTextSplit")(variable("text"), variable("part"))), literal("1"))))))

  private def whitespace(index: String) = block("reportListContainsItem")(
    block("reportNewList")(element("list")(Seq(" ", "\t", "\r", "\n").map(literal)*)),
    block("reportLetter")(variable(index), variable("text")))
  private val trim = Reporter("text trim %'text'", Seq("text"), false, Vector(
    block("doDeclareVariables")(element("list")(Seq("first", "last", "result").map(literal)*)),
    assign("first", literal("1")), assign("last", length(variable("text"))),
    until(variadic("reportVariadicOr")(
      variadic("reportVariadicGreaterThan")(variable("first"), variable("last")), block("reportNot")(whitespace("first"))),
      increment("first", "1")),
    until(variadic("reportVariadicOr")(
      variadic("reportVariadicLessThan")(variable("last"), variable("first")), block("reportNot")(whitespace("last"))),
      increment("last", "-1")),
    assign("result", literal("")),
    until(variadic("reportVariadicGreaterThan")(variable("first"), variable("last")),
      assign("result", block("reportJoinWords")(element("list")(variable("result"),
        block("reportLetter")(variable("first"), variable("text"))))), increment("first", "1")),
    report(variable("result"))))
  private val pi = Reporter("pi", Nil, false, Vector(report(literal(math.Pi.toString))))

  private val reporters = Map(BeIntrinsic.TextTrim -> trim, BeIntrinsic.TextContains -> contains, BeIntrinsic.Pi -> pi)
  def owns(spec: String): Boolean = reporters.values.exists(_.spec == spec)
  def definitions(program: BeExpression): Vector[Node] = program.subtree.collect {
    case call: BeFunctionCall => call.funcDef.intrinsic.flatMap(reporters.get)
  }.flatten.toVector.distinct.map(_.definition)
  def call(intrinsic: BeIntrinsic, arguments: Seq[Node]): SnapElement =
    element("custom-block", "s" -> reporters(intrinsic).spec.replaceAll("%'[^']+'", "%s"))(arguments*)
}

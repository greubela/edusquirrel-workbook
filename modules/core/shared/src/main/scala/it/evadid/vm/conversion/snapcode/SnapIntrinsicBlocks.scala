package it.evadid.vm.conversion.snapcode

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.intrinsics.SharedOperations
import it.evadid.vm.state.snap.SnapNodes.*
import it.evadid.vm.state.snap.SnapScalaModel.{Node, SnapElement}

/** Small native Snap reporters for shared operations with no primitive block. No XML is read by the writer. */
private[snapcode] object SnapIntrinsicBlocks {
  private def literal(value: String) = element("l")(text(value) *)

  private def block(selector: String)(inputs: Node*) = element("block", "s" -> selector)(inputs *)

  private def variable(name: String) = emptyElement("block", "var" -> name)

  private def variadic(selector: String)(values: Node*) = block(selector)(element("list")(values *))

  private def length(value: Node) = block("reportTextAttribute")(element("l")(element("option")(text("length") *)), value)

  private def report(value: Node) = block("doReport")(value)

  private def assign(name: String, value: Node) = block("doSetVar")(literal(name), value)

  private def increment(name: String, amount: String) = block("doChangeVar")(literal(name), literal(amount))

  private def until(condition: Node, statements: Node*) = block("doUntil")(condition, element("script")(statements *))

  private final case class Reporter(spec: String, parameters: Seq[String], predicate: Boolean, statements: Vector[Node]) {
    def definition: SnapElement = element("block-definition", "s" -> spec,
      "type" -> (if predicate then "predicate" else "reporter"), "category" -> "operators")(
      element("inputs")(parameters.map(_ => element("input", "type" -> "%s")()) *), element("script")(statements *))
  }

  private def sum(left: Node, right: Node) = variadic("reportVariadicSum")(left, right)

  private def equal(left: Node, right: Node) = variadic("reportVariadicEquals")(left, right)

  private def greater(left: Node, right: Node) = variadic("reportVariadicGreaterThan")(left, right)

  private def join(left: Node, right: Node) = block("reportJoinWords")(element("list")(left, right))

  private def custom(spec: String, arguments: Node*) = element("custom-block", "s" -> spec)(arguments *)

  // Snap's primitive split treats words such as "line" and "csv" as modes. This reporter always uses a literal separator.
  private val split = Reporter("text split %'text' %'separator'", Seq("text", "separator"), false, Vector(
    block("doDeclareVariables")(element("list")(Seq("parts", "part", "index", "offset", "matches").map(literal) *)),
    assign("parts", block("reportNewList")(element("list")())), assign("part", literal("")), assign("index", literal("1")),
    // A nonempty separator is the shared operation's precondition; stop on invalid input too.
    block("doIf")(equal(length(variable("separator")), literal("0")), element("script")(report(variable("parts")))),
    until(greater(variable("index"), length(variable("text"))),
      assign("offset", literal("1")), assign("matches", element("bool")(text("true") *)),
      until(variadic("reportVariadicOr")(greater(variable("offset"), length(variable("separator"))), block("reportNot")(variable("matches"))),
        assign("matches", block("reportIsIdentical")(
          block("reportLetter")(block("reportDifference")(sum(variable("index"), variable("offset")), literal("1")), variable("text")),
          block("reportLetter")(variable("offset"), variable("separator")))), increment("offset", "1")),
      block("doIfElse")(variable("matches"),
        element("script")(block("doAddToList")(variable("part"), variable("parts")), assign("part", literal("")),
          assign("index", sum(variable("index"), length(variable("separator"))))),
        element("script")(assign("part", join(variable("part"), block("reportLetter")(variable("index"), variable("text")))), increment("index", "1")))),
    block("doAddToList")(variable("part"), variable("parts")), report(variable("parts"))))

  private val removeAt = Reporter("list remove at %'items' %'index'", Seq("items", "index"), false, Vector(
    block("doDeclareVariables")(element("list")(literal("removed"))),
    assign("removed", block("reportListItem")(sum(variable("index"), literal("1")), variable("items"))),
    block("doDeleteFromList")(sum(variable("index"), literal("1")), variable("items")), report(variable("removed"))))

  // Positions count from 0 and the end is exclusive, as in the shared operation.
  private val slice = Reporter("list slice %'items' %'start' %'end'", Seq("items", "start", "end"), false, Vector(
    block("doDeclareVariables")(element("list")(Seq("part", "index").map(literal) *)),
    assign("part", block("reportNewList")(element("list")())), assign("index", variable("start")),
    until(block("reportNot")(variadic("reportVariadicLessThan")(variable("index"), variable("end"))),
      block("doAddToList")(block("reportListItem")(sum(variable("index"), literal("1")), variable("items")), variable("part")),
      increment("index", "1")),
    report(variable("part"))))

  private val textSlice = Reporter("text slice %'text' %'start' %'end'", Seq("text", "start", "end"), false, Vector(
    block("doDeclareVariables")(element("list")(Seq("part", "index").map(literal) *)),
    assign("part", literal("")), assign("index", variable("start")),
    until(block("reportNot")(variadic("reportVariadicLessThan")(variable("index"), variable("end"))),
      assign("part", join(variable("part"), block("reportLetter")(sum(variable("index"), literal("1")), variable("text")))),
      increment("index", "1")),
    report(variable("part"))))

  private val contains = Reporter("text contains %'text' %'part'", Seq("text", "part"), true, Vector(
    report(variadic("reportVariadicOr")(
      variadic("reportVariadicEquals")(variable("part"), literal("")),
      variadic("reportVariadicGreaterThan")(
        block("reportListAttribute")(element("l")(element("option")(text("length") *)),
          custom("text split %s %s", variable("text"), variable("part"))), literal("1"))))))

  private def whitespace(index: String) = block("reportListContainsItem")(
    block("reportNewList")(element("list")(Seq(" ", "\t", "\r", "\n").map(literal) *)),
    block("reportLetter")(variable(index), variable("text")))

  private val trim = Reporter("text trim %'text'", Seq("text"), false, Vector(
    block("doDeclareVariables")(element("list")(Seq("first", "last", "result").map(literal) *)),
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
  /** A decimal shown as text ([[it.evadid.vm.conversion.snapcode.SnapControlFlow.shownWidening]]); Snap's numbers
    * are the same.
    */
  private val float = Reporter("float %'value'", Seq("value"), false, Vector(report(variable("value"))))

  private val reporters = Map(BeIntrinsic.TextTrim -> trim, BeIntrinsic.TextContains -> contains, BeIntrinsic.TextSplit -> split, BeIntrinsic.ListRemoveAt -> removeAt,
    BeIntrinsic.ListSlice -> slice, BeIntrinsic.TextSlice -> textSlice, BeIntrinsic.Pi -> pi, BeIntrinsic.ToNumber -> float)

  def owns(spec: String): Boolean = reporters.values.exists(_.spec == spec)

  /** The path the neutral layer calls a library block by, whose function is named `name`: its operation's (`math.pi`). */
  def path(name: String): Option[Seq[String]] = reporters.collectFirst {
    case (intrinsic, reporter) if SnapCustomBlockRules.functionName(reporter.spec) == name => SharedOperations.of(intrinsic).flatMap(_.path)
  }.flatten

  def definitions(program: BeExpression): Vector[Node] = program.subtree.collect {
    case call: BeFunctionCall if call.arguments.exists(SnapControlFlow.shownWidening(call, _)) => Some(float)
    case call: BeFunctionCall if !call.signature.intrinsic.contains(BeIntrinsic.ToNumber) => call.signature.intrinsic.flatMap(reporters.get)
  }.flatten.toVector.flatMap(reporter => if reporter == contains then Vector(split, reporter) else Vector(reporter)).distinct.map(_.definition)

  def call(intrinsic: BeIntrinsic, arguments: Seq[Node]): SnapElement =
    custom(reporters(intrinsic).spec.replaceAll("%'[^']+'", "%s"), arguments *)
}

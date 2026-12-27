package it.evadid.vm.analysis

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.{FlowKind, FlowStatement, ProgrammingStateConverter}

import scala.collection.mutable

/** A line-addressed flowchart for an editor gutter, independent of the source language: the statements
  * [[ProgrammingStateConverter.controlFlow]] places on source lines, as a graph; source is never rewritten. The chart
  * stays empty unless it describes the source exactly: every statement is supported and no two charted statements share
  * a line. Library definitions are not charted.
  *
  * Python is read with its program's dependencies, since reading to the shared tree decides support (a library's typed
  * results make calls on them supported); the Parsed tree supplies the statements, their lines and their code as written
  * (comments aside). Java decides support by its syntax alone (try, break, continue and unparsable syntax are not
  * supported), so dependencies do not change it; each method is its own graph.
  */
object FlowchartGutter {
  case class Node(line: Int, kind: FlowKind, depth: Int, label: String) derives upickle.default.ReadWriter

  /** How control passes along an edge: on to the next statement, into a decision's or loop's yes or no path, or, for a
    * path without a statement, to the end of its structure (`YesEnd`, `NoEnd`).
    */
  enum EdgeKind derives upickle.default.ReadWriter {
    case Next, Yes, No, YesEnd, NoEnd
  }

  case class Edge(from: Int, to: Int, kind: EdgeKind = EdgeKind.Next) derives upickle.default.ReadWriter

  /** What a row of a flow plan draws. A graph runs from `Start` to `Stop`; a decision opens with `If`, an else if
    * widens it to three columns (`ElseIf`) and later ones split again in them (`NextElseIf`); `EndIf` and `EndElseIf`
    * close them, `EndLoop` closes a `Loop`. `Gap` and `After` are rows the editor's gutter adds for source lines
    * without rows of their own, inside a graph and after it.
    */
  enum RowKind derives upickle.default.ReadWriter {
    case Start, Stop, Process, Output, Return, If, Else, ElseIf, NextElseIf, EndIf, EndElseIf, Loop, EndLoop, Gap, After
  }

  /** A row of a flow plan; a `fixed` closing row lies on its structure's closing brace and stays there. */
  case class FlowLine(line: Int, kind: RowKind, fixed: Boolean = false) derives upickle.default.ReadWriter

  case class Chart(nodes: List[Node], edges: List[Edge], entries: List[Int],
      flow: List[List[FlowLine]] = Nil) derives upickle.default.ReadWriter

  val empty: Chart = Chart(Nil, Nil, Nil)

  /** The chart of `source` in `language`, a program depending on `dependencies`; empty where the language has no
    * gutter or the source is unsupported.
    */
  def of(language: ProgrammingLanguage, source: String, dependencies: Set[BeDependency] = Set.empty): Chart = language match {
    case Python => chart(ProgrammingStateConverter.controlFlow(source, Python, dependencies))
    case Java => chart(ProgrammingStateConverter.controlFlow(source, Java))
    case _ => empty
  }

  /** Whether `item` is a `return` statement (Java's or Python's, with or without a value). */
  private def returns(item: FlowStatement): Boolean = "return\\b".r.findPrefixOf(item.text).nonEmpty

  /** Whether `item` is a statement printing to the console (Python's `print(…)`, Java's `System.out.print(…)` or
    * `println(…)`), which the gutter marks as output: otherwise it looks like any other call.
    */
  private def prints(item: FlowStatement): Boolean =
    item.kind == FlowKind.Process && "(print|System\\.out\\.print(ln)?)\\s*\\(".r.findPrefixOf(item.text).nonEmpty

  /** The kind of `item`'s node and row: a decision's or loop's own, else `return`, `output` or `process`. */
  private def kindOf(item: FlowStatement): FlowKind =
    if returns(item) then FlowKind.Return else if prints(item) then FlowKind.Output else item.kind

  /** The chart of a source's `statements`; empty without them or when two share a line, as the chart would not
    * describe the source exactly.
    */
  def chart(statements: Option[List[FlowStatement]]): Chart = statements.filter { found =>
    def lines(items: List[FlowStatement]): List[Int] = items.flatMap(item => item.line :: lines(item.body) ::: lines(item.otherwise))

    val all = lines(found)
    all.distinct.size == all.size
  }.fold(empty)(build)

  /** The graph and flow plan of positioned statements: each declaration body is its own graph. */
  private def build(statements: List[FlowStatement]): Chart = {
    val nodes = mutable.ListBuffer.empty[Node]
    val edges = mutable.ListBuffer.empty[Edge]
    val entries = mutable.ListBuffer.empty[Int]

    def edge(from: Int, to: Option[Int], kind: EdgeKind = EdgeKind.Next): Unit =
      (to, kind) match {
        case (Some(target), _) => edges += Edge(from, target, kind)
        case (None, EdgeKind.Yes) => edges += Edge(from, from, EdgeKind.YesEnd)
        case (None, EdgeKind.No) => edges += Edge(from, from, EdgeKind.NoEnd)
        case _ => ()
      }

    def append(items: List[FlowStatement], next: Option[Int]): Option[Int] =
      items.foldRight(next) { (item, continuation) =>
        if (item.text.startsWith("#") || item.text == "pass" ||
          Set("from typing import Any", "from typing import ClassVar", "from datetime import date").contains(item.text)) continuation
        else {
          val kind = kindOf(item)
          nodes += Node(item.line, kind, item.depth, item.text)
          kind match {
            case FlowKind.Decision =>
              edge(item.line, append(item.body, continuation), EdgeKind.Yes)
              edge(item.line, append(item.otherwise, continuation), EdgeKind.No)
            case FlowKind.Loop =>
              edge(item.line, append(item.body, Some(item.line)), EdgeKind.Yes)
              edge(item.line, continuation, EdgeKind.No)
            case FlowKind.Function | FlowKind.Class =>
              // A declaration falls through; its body is a separate graph,
              // never an execution path from the declaration or a call site.
              append(item.body, None).foreach(entries += _)
              edge(item.line, continuation)
            case FlowKind.Return => ()
            case _ => edge(item.line, continuation)
          }
          Some(item.line)
        }
      }

    append(statements, None).foreach(entries += _)
    // Drop statements after unconditional returns from each execution graph.
    val outgoing = edges.toList.groupBy(_.from)
    val reachable = mutable.Set.empty[Int]
    val pending = mutable.Queue.from(entries)
    while (pending.nonEmpty) {
      val line = pending.dequeue()
      if (reachable.add(line)) outgoing.getOrElse(line, Nil).foreach(edge => pending.enqueue(edge.to))
    }
    val visible = nodes.filter(n => reachable(n.line)).sortBy(_.line).toList
    Chart(visible, edges.filter(e => reachable(e.from)).toList, entries.toList,
      flowPlan(statements, visible.map(_.line).toSet))
  }

  /** Structural rows consumed by the existing nested-block flow renderer.
    * Closing rows share a physical source line; they never insert editor lines.
    */
  private def flowPlan(statements: List[FlowStatement], visible: Set[Int]): List[List[FlowLine]] = {
    def rows(items: List[FlowStatement]): List[FlowLine] = items.filter(item => visible(item.line)).flatMap { item =>
      item.kind match {
        case FlowKind.Decision =>
          val branches = chain(item, RowKind.If)
          // A chain with an else if ends in one union of its three columns.
          val end = if branches.exists(_.kind == RowKind.ElseIf) then RowKind.EndElseIf else RowKind.EndIf
          branches ::: List(closing(item, branches.last.line, end))
        case FlowKind.Loop =>
          val body = rows(item.body)
          FlowLine(item.line, RowKind.Loop) :: body ::: List(closing(item, body.lastOption.map(_.line).getOrElse(item.line), RowKind.EndLoop))
        case FlowKind.Function | FlowKind.Class => Nil
        case _ => List(FlowLine(item.line, kindOf(item) match {
          case FlowKind.Return => RowKind.Return
          case FlowKind.Output => RowKind.Output
          case _ => RowKind.Process
        }))
      }
    }

    // A structure ends on its last line (Java's closing brace, Python's last statement) where it knows it, otherwise
    // on its last row.
    def closing(item: FlowStatement, last: Int, kind: RowKind) =
      item.endLine.filter(_ >= last).fold(FlowLine(last, kind))(FlowLine(_, kind, fixed = true))

    // A decision's rows with those of the else ifs following it. Only an else branch swaps the last paths.
    def chain(item: FlowStatement, kind: RowKind): List[FlowLine] = {
      val head = FlowLine(item.line, kind) :: rows(item.body)
      (item.elseLine, item.otherwise) match {
        case (None, List(nested)) if nested.kind == FlowKind.Decision && visible(nested.line) =>
          head ::: chain(nested, if kind == RowKind.If then RowKind.ElseIf else RowKind.NextElseIf)
        case _ =>
          val otherwise = rows(item.otherwise)
          head ::: item.elseLine.orElse(otherwise.headOption.map(_.line)).map(FlowLine(_, RowKind.Else)).toList ::: otherwise
      }
    }

    def group(items: List[FlowStatement]): List[FlowLine] = rows(items) match {
      case Nil => Nil
      case result => FlowLine(result.head.line, RowKind.Start) :: result ::: List(FlowLine(result.last.line, RowKind.Stop))
    }

    // A function's rows skip nested declarations, which have graphs of their own beside it.
    def declarations(items: List[FlowStatement]): List[List[FlowLine]] = items.flatMap { item =>
      val own = if item.kind == FlowKind.Function then {
        val bodyRows = rows(item.body)
        val last = bodyRows.lastOption.map(_.line).orElse(item.body.lastOption.map(_.line)).getOrElse(item.line)
        List(FlowLine(item.line, RowKind.Start) :: bodyRows ::: List(closing(item, last, RowKind.Stop)))
      } else Nil
      own ::: declarations(item.body) ::: declarations(item.otherwise)
    }

    val functions = declarations(statements)
    if functions.nonEmpty then functions else List(group(statements)).filter(_.nonEmpty)
  }

}

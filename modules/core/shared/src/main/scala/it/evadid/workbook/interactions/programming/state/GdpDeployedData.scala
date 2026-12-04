package it.evadid.workbook.interactions.programming.state

import it.evadid.core.datastructures.chat.ChatParticipant
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineVariable, BeDependency}
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.conversion.snapexpression.SnapMetaHeader
import it.evadid.vm.conversion.snapmodelxml.SnapModelToXml.*
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.simulation.python.{ProgramLogEvent, ProgramTrace}
import it.evadid.vm.types.BeDataType
import it.evadid.workbook.abstractions.StateReference
import it.evadid.workbook.abstractions.annotation.AnnotationRecord
import it.evadid.workbook.interactions.programming.ProgramTraceAnnotator
import it.evadid.workbook.interactions.programming.state.snap.{SnapScalaModel, SnapTurtleCatalog}
import it.evadid.workbook.session.{AllWorkbookInfo, SessionData, WorkbookConfig}
import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.core.datastructures.storage.{AsyncDataCache, SyncCacheFunction}
import it.evadid.util.logging.derived.ConsoleLogger
import it.evadid.vm.conversion.layer.StructurePath
import upickle.default.*

import scala.concurrent.ExecutionContext

/** Data written by the version deployed for the GdP course (branch `DEPLOYED_FOR_GDP_DO_NOT_CHANGE`, commit 9df5fe916):
  * the single exception to the persisted-data policy. Each reader here runs only after the current reader of its record
  * failed. An answer is read in the deployed schema, taken to its plain program text (Java's classes and Python's
  * module as that version joined them, Snap's project XML with its type headers as meta information) and libraries, and
  * built anew by the current raw-to-state converter ([[ProgrammingState.fromRaw]]): the program text is kept, and the
  * current construction decides its structure (owners, main method), not that version's layout. A block program's tree
  * is read by the current tree codec, whose schema extends the deployed one. A run keeps its log ([[programTrace]]), and
  * its history names the main method it ran, the program's start ([[annotation]]). Deployed feedback refers to its
  * answer by the reference the deployed version derived from it ([[programReference]], [[writtenReference]]), which the
  * converted answer's event keeps ([[it.evadid.workbook.history.events.AnswerChangedEvent.gdpDeployedReference]]). A
  * message names its author by JSON text inside a string ([[chatParticipant]]). A session file is continued in the
  * current definition of its workbook ([[session]]).
  */
object GdpDeployedData {
  /** The current answer state of a deployed answer `json`; `None` for any other JSON. An answer is converted once,
    * however often its records are read ([[converted]]).
    */
  def programmingState(json: ujson.Value): Option[ProgrammingState] =
    deployed(json).map(answer => converted.tryLoadingSync(answer)(using ExecutionContext.global).get)

  /** Converted answers per deployed answer. */
  private val converted = AsyncDataCache[Payload, ProgrammingState](ConsoleLogger("GdP deployed answers"),
    SyncCacheFunction(_.state), capacity = Some(4096))

  /** Where a plain Run of a converted answer starts, per answer: a history resolves its deployed runs ([[annotation]])
    * whenever it derives their answers' feedback.
    */
  private val starts = AsyncDataCache[ProgrammingState, Option[StructurePath]](ConsoleLogger("GdP deployed runs"),
    SyncCacheFunction(ProgramTraceAnnotator.startMain), capacity = Some(4096))

  /** The fingerprint the deployed version derived from the answer `json`, which its feedback references hash; `None`
    * for any other JSON.
    */
  def fingerprint(json: ujson.Value): Option[String] = deployed(json).map(_.fingerprint)

  /** The reference deployed feedback uses for a program the deployed version wrote as `json`: the key of its
    * [[fingerprint]], as that version derived it; `None` for a program in the current schema, written as `current`.
    */
  def programReference(json: ujson.Value, current: => ujson.Value): Option[StateReference] =
    fingerprint(json).map(text => deployedKey(ujson.Str(text)))

  /** The reference deployed feedback uses for an answer of another format the deployed version wrote as `json`, where
    * the current codec writes it otherwise, as `current`: that version named the answer by the key of its JSON as
    * written, which lists a set (a slideshow's events, a floor's people) in the order that version kept it, while the
    * current codecs write sets in one order. `None` where the two agree but for the order of object members, as for
    * every answer the current version wrote.
    */
  def writtenReference(json: ujson.Value, current: => ujson.Value): Option[StateReference] =
    Option.when(json != current)(deployedKey(json))

  // The deployed version's key of JSON: computed in the browser, whose number notation the canonical text follows.
  private def deployedKey(json: ujson.Value): StateReference = StateReference(ContentIdentity.key(json))

  /** A deployed run `json`: its log, without the main method it ran, which that version did not record ([[annotation]]
    * names it); `None` for any other JSON.
    */
  def programTrace(json: ujson.Value): Option[ProgramTrace] =
    scala.util.Try(read[DeployedTrace](json)).toOption.map(trace => ProgramTrace(trace.entries, trace.omitted, None))

  /** `record`, which deployed feedback holds for its answer `answer` (as converted), with what that version did not
    * record: a run started at the program's start, the main method a plain Run starts at
    * ([[ProgramTraceAnnotator.startMain]]); none for a program without main methods.
    */
  def annotation[A](record: AnnotationRecord[A], answer: Any): AnnotationRecord[A] = (record.value, answer) match {
    // The record's format determines its value's type.
    case (trace: ProgramTrace, state: ProgrammingState) =>
      record.copy(value = trace.copy(main = starts.tryLoadingSync(state)(using ExecutionContext.global).get).asInstanceOf[A])
    case _ => record
  }

  private final case class DeployedTrace(entries: Vector[ProgramLogEvent], omitted: Int) derives ReadWriter

  /** A deployed message author `json` (in chats and in the transcripts of LLM feedback): that version wrote its
    * [[ChatParticipant.BasicPerson]] as JSON text inside a string; `None` for any other JSON.
    */
  def chatParticipant(json: ujson.Value): Option[ChatParticipant] =
    json.strOpt.flatMap(text => scala.util.Try(read[ChatParticipant.BasicPerson](text)).toOption)

  /** A session file `json` the deployed version wrote, continued in the current definition of its workbook (`workbook`,
    * by its id): its histories (whose answers and runs this exception reads), user, configuration, open section and
    * durations. The deployed copy of the workbook's definition is not read: it defined exercises by the libraries and
    * test worlds of that version. `None` for any other file, or a workbook without a current definition.
    */
  def session(json: String, workbook: String => Option[AllWorkbookInfo]): Option[SessionData] = scala.util.Try {
    val saved = ujson.read(json)
    val info = saved("workbookInfo")
    workbook(info("loadedWorkbook")("rootId").str).map { current =>
      val section = info("config")("activeSection").objOpt.map(_("rootId").str)
      SessionData(read[java.time.Instant](saved("timestampStorage")),
        read[Map[it.evadid.workbook.sync.SyncContext, it.evadid.workbook.sync.model.InteractionHistoryJson]](saved("knownUsageData")),
        read[it.evadid.core.datastructures.user.User](saved("userInfo")),
        read[Option[it.evadid.core.datastructures.user.UserConfig]](saved("userConfig")),
        AllWorkbookInfo(current.loadedWorkbook, WorkbookConfig(section.flatMap(id => current.loadedWorkbook.sections.find(_.elementId == id))),
          read[Map[String, Double]](info("estimatedDurations"))))
    }
  }.toOption.flatten

  // Deployed answers saved their libraries as `usesDependencies`, which no current schema has.
  private def deployed(json: ujson.Value): Option[Payload] =
    Option.when(json.objOpt.flatMap(_.get("value")).flatMap(_.objOpt).exists(_.contains("usesDependencies")))(read[Payload](json))

  private enum Payload derives ReadWriter {
    @upickle.implicits.key("SnapModel")
    case SnapModel(value: Saved.Snap)
    @upickle.implicits.key("JavaStructured")
    case JavaStructured(value: Saved.Java)
    @upickle.implicits.key("PythonStructured")
    case PythonStructured(value: Saved.Python)
    @upickle.implicits.key("Expression")
    case Expression(value: Saved.Expression)

    /** Java's classes and Python's classes and module code as the deployed version joined them, which it ran and
      * fingerprinted.
      */
    private def text(classes: Seq[(ujson.Value, String)], module: String = ""): String =
      (classes.map(_._2) :+ module).filter(_.nonEmpty).mkString("\n\n")

    def fingerprint: String = this match {
      case SnapModel(value) => s"snap:${value.model.withoutGeneratedImages.toXml}"
      case JavaStructured(value) => s"java:${text(value.definedClasses)}"
      case PythonStructured(value) => s"python:${text(value.definedClasses, value.mainScript)}"
      case Expression(value) => s"expression:${DeployedTreeText(value.expression)}"
    }

    def state: ProgrammingState = this match {
      case SnapModel(value) => ProgrammingState.fromRaw(SnapHeaders.converted(value.model.withoutGeneratedImages, value.usesDependencies).toXml,
        SnapLanguage, value.usesDependencies)
      case JavaStructured(value) => ProgrammingState.fromRaw(text(value.definedClasses), Java, value.usesDependencies)
      case PythonStructured(value) => ProgrammingState.fromRaw(text(value.definedClasses, value.mainScript), Python, value.usesDependencies)
      case Expression(value) => ProgrammingStateBeExpression.of(value.expression, value.usesDependencies)
    }
  }
  private sealed trait Saved
  private object Saved {
    // Saved without a type tag, unlike the other states. Classes are kept in their saved order, the order the deployed
    // version joined them in.
    final case class Snap(model: SnapScalaModel.Document, usesDependencies: Set[BeDependency]) derives ReadWriter
    @upickle.implicits.key("ProgrammingStateJavaStructured")
    final case class Java(definedClasses: Seq[(ujson.Value, String)], usesDependencies: Set[BeDependency]) extends Saved derives ReadWriter
    @upickle.implicits.key("ProgrammingStatePythonStructured")
    final case class Python(definedClasses: Seq[(ujson.Value, String)], mainScript: String, usesDependencies: Set[BeDependency])
        extends Saved derives ReadWriter
    @upickle.implicits.key("ProgrammingStateBeExpression")
    final case class Expression(expression: BeExpression, usesDependencies: Set[BeDependency]) extends Saved derives ReadWriter
  }

  /** The text the deployed version printed for a block program's tree, in the browser: each case class as
    * `Name(field,field)` without the fields added since (visibilities, static attributes), a variable definition as
    * `BeDefineVariable(name: type)`, collections as `List(a, b)` and `Map(k -> v)`, and function values as
    * `<function1>`, alike on every platform. That version printed unordered collections of more than four elements in
    * its hash order, which is not known; they are printed sorted.
    */
  private object DeployedTreeText {
    private val added: Map[String, Set[String]] =
      Map("BeDefineFunction" -> Set("visibility"), "BeDefineClass" -> Set("staticAttributes", "visibility"))

    def apply(value: Any): String = value match {
      case text: String => text
      case variable: BeDefineVariable =>
        s"BeDefineVariable(${apply(variable.name)}: ${apply(variable.staticInformationExpression.staticType)})"
      case _: BeEntityName | _: LanguageMap[?] => value.toString
      case number: Double if number.isWhole && number.abs < 1e21 => BigDecimal(number).toBigInt.toString
      // Collections are functions too.
      case map: scala.collection.Map[?, ?] =>
        collection(map, map.iterator.map((key, entry) => s"${apply(key)} -> ${apply(entry)}").toSeq, map.isInstanceOf[scala.collection.SeqMap[?, ?]])
      case set: scala.collection.Set[?] => collection(set, set.iterator.map(apply).toSeq, false)
      case iterable: Iterable[?] => collection(iterable, iterable.iterator.map(apply).toSeq, true)
      case product: Product if product.productArity == 0 => product.toString
      case product: Product if product.productPrefix.startsWith("Tuple") => product.productIterator.map(apply).mkString("(", ",", ")")
      case product: Product =>
        val omitted = added.getOrElse(product.productPrefix, Set.empty)
        product.productElementNames.zip(product.productIterator).collect { case (name, element) if !omitted(name) => apply(element) }
          .mkString(product.productPrefix + "(", ",", ")")
      case _: Function0[?] => "<function0>"
      case _: Function1[?, ?] => "<function1>"
      case _: Function2[?, ?, ?] => "<function2>"
      case other => other.toString
    }

    private def collection(iterable: Iterable[?], elements: Seq[String], ordered: Boolean): String =
      (if ordered || elements.size <= 4 then elements else elements.sorted).mkString(iterable.empty.toString.stripSuffix("()") + "(", ", ", ")")
  }

  /** The deployed Snap type headers: the scene header `variables` held a `name: type` line per program variable, and a
    * block's `<header>` its signature (`def koch(laenge: float, tiefe: int):`), types spelled as in Python. They become
    * the project's meta information header.
    */
  private object SnapHeaders {
    private val spellings: Seq[(BeDataType, String)] =
      Seq(BeDataType.Int -> "int", BeDataType.Numeric -> "float", BeDataType.Boolean -> "bool", BeDataType.String -> "str")
    private val ListSpelling = "list\\[(.+)\\]".r
    private def dataType(spelling: String): Option[BeDataType] = spelling.trim match {
      case ListSpelling(item) => dataType(item).map(BeDataType.ListType(_))
      case name => spellings.collectFirst { case (dataType, `name`) => dataType }
    }
    private val identifier = "[A-Za-z_][A-Za-z0-9_]*"
    private val typeSpelling = "[A-Za-z_][A-Za-z0-9_\\[\\]]*"
    private val Signature = s"\\s*def\\s+$identifier\\s*\\((.*)\\)\\s*(?:->\\s*($typeSpelling)\\s*)?:\\s*".r
    private val Typed = s"\\s*($identifier)\\s*:\\s*($typeSpelling)\\s*".r
    private def typed(entries: Seq[String]): Seq[(String, BeDataType)] =
      entries.collect { case Typed(name, spelled) => dataType(spelled).map(name -> _) }.flatten

    private def isTag(tag: String)(node: SnapScalaModel.Node): Boolean = node match {
      case element: SnapScalaModel.SnapElement => element.element.tag == tag
      case _ => false
    }

    /** `document` with its deployed headers replaced by the meta information they held, with `dependencies`. */
    def converted(document: SnapScalaModel.Document, dependencies: Set[BeDependency]): SnapScalaModel.Document = {
      val elements = document.root.descendants
      val variables = typed(elements.filter(_.element.tag == "headers").flatMap(_.element.named("variables"))
        .flatMap(_.element.text.split("[\r\n]+"))).map((name, dataType) =>
        name -> VariableConfig(BeEntityName.fromCodeString(name), dataType, VariablePosition.Program)).toMap
      val functions = elements.filter(_.element.tag == "block-definition").flatMap { definition =>
        definition.element.attribute("s").zip(definition.element.named("header").headOption.map(_.element.text)).collect {
          case (spec, Signature(parameters, result)) => SnapTurtleCatalog.pythonNameFromCustomSpec(spec) ->
            FunctionConfig(typed(parameters.split(",").toSeq).toMap, Option(result).flatMap(dataType))
        }
      }.toMap
      val withoutHeaders = document.transform { node =>
        if node.element.tag == "headers" then SnapScalaModel.classify(node.element.copy(children = node.element.children.filterNot(isTag("variables"))))
        else if node.element.tag == "block-definition" then SnapScalaModel.classify(node.element.copy(children = node.element.children.map {
          case header: SnapScalaModel.SnapElement if header.element.tag == "header" => SnapScalaModel.classify(header.element.copy(children = Vector.empty))
          case other => other
        }))
        else node
      }
      SnapMetaHeader.withMeta(withoutHeaders, SnapStateMetaInformation(dependencies, variables, functions))
    }
  }
}

package it.evadid.workbook.interactions.programming

import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.state.*
import it.evadid.core.util.io.JsonText
import it.evadid.workbook.interactions.gpt.chat.ChatParticipant
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMap}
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
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleStitchRecreateShapeInteractionLegacy
import it.evadid.vm.state.snap.{SnapScalaModel, SnapBlockCatalog}
import it.evadid.workbook.session.{AllWorkbookInfo, SessionData, WorkbookConfig}
import it.evadid.workbook.interactions.slideshow.SlideshowState
import it.evadid.workbook.serialization.WorkbookElementReference
import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.core.datastructures.storage.{EvaDataCache, SyncCacheFunction}
import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.vm.conversion.layer.StructurePath
import upickle.default.*

import scala.concurrent.ExecutionContext
import it.evadid.workbook.session.user.{User, UserConfig}
import it.evadid.workbook.sync.SyncContext
import it.evadid.workbook.sync.model.InteractionHistoryJson
import java.time.Instant
import scala.collection.SeqMap
import scala.util.Try

/** Data written by the version deployed for the GdP course (branch `DEPLOYED_FOR_GDP_DO_NOT_CHANGE`, commit 9df5fe916):
  * the single exception to the persisted-data policy. Each reader here runs only after the current reader of its record
  * failed. An answer is held unconverted, a [[PseudoProgrammingState]] of a [[DeployedAnswer]] identified by the
  * fingerprint the deployed version derived from it, which its feedback references hash, so they find it directly. It
  * is converted only when the student asks (Eva's dialog, a save): the conversion pipeline
  * ([[it.evadid.vm.conversion.ProgrammingStateConverter.convert]]) reads its plain program text (Java's classes and
  * Python's module as that version joined them, Snap's project XML with its type headers as meta information) with its
  * libraries, so the program text is kept and the current construction decides its structure; a block program's tree
  * is read by the current tree codec, whose schema extends the deployed one. Reading it meanwhile (graders, runs) reads
  * that conversion. A run keeps its log ([[programTrace]]), and its history names the main method it ran, the
  * program's start ([[annotation]]). Answers of other formats keep the reference that version's feedback uses
  * ([[writtenReference]], [[it.evadid.workbook.history.events.AnswerChangedEvent.gdpDeployedReference]]); a slideshow's
  * answer is the slide it showed ([[slideshowState]]). A message
  * names its author by JSON text inside a string ([[chatParticipant]]). A session file is continued in the current
  * definition of its workbook ([[session]]).
  */
object GdpDeployedData {
  /** A deployed answer `json` held as a pseudo state; `None` for any other JSON. */
  def programmingState(json: ujson.Value): Option[ProgrammingState] =
    deployed(json).orElse(turtleStitchProject(json)).map(answer => PseudoProgrammingState.of(answer))

  /** A TurtleStitch upload (`TurtleProjectFormat`) the deployed version saved as its project's XML (`programXml`, none
    * before an upload): the XML as a Snap answer, read with every library an upload is read with, under the key of its
    * JSON, which that version's references hash. `None` for any other JSON.
    */
  private def turtleStitchProject(json: ujson.Value): Option[DeployedAnswer] =
    json.objOpt.filter(_.keySet.subsetOf(Set("programXml"))).flatMap(fields => fields.get("programXml") match {
      case None | Some(ujson.Null) => Some("")
      case Some(ujson.Str(xml)) => Some(xml)
      case _ => None
    }).map(xml => DeployedAnswer(ConvertibleToProgrammingState.LegacySource.Text(xml, SnapLanguage),
      TurtleStitchRecreateShapeInteractionLegacy.dependencies,
      deployedKey(json).fingerprint))

  /** Where a plain Run of a deployed answer starts, per answer: a history resolves its deployed runs ([[annotation]])
    * whenever it derives their answers' feedback.
    */
  private val starts = EvaDataCache[ProgrammingState, Option[StructurePath]](ConsoleLogger("GdP deployed runs"),
    SyncCacheFunction(ProgramAnalysis.startMain), capacity = Some(4096))

  /** The fingerprint the deployed version derived from the answer `json`, which its feedback references hash; `None`
    * for any other JSON.
    */
  def fingerprint(json: ujson.Value): Option[String] = payload(json).map(_.fingerprint)

  /** Whether `answer` is an answer written by the deployed version. */
  def isDeployed(answer: Any): Boolean = answer match {
    case PseudoProgrammingState(_: DeployedAnswer, _) => true
    case _ => false
  }

  /** An answer the deployed version wrote: its plain text or tree and libraries, which the conversion reads
    * ([[ConvertibleToProgrammingState.LegacySource]]), and the fingerprint that version's feedback hashes. Written again
    * in the current format (key `GdpDeployedAnswer`): the source, the libraries by name and the fingerprint's hash.
    */
  final case class DeployedAnswer(source: ConvertibleToProgrammingState.LegacySource, availableDependencies: Set[BeDependency],
      hash: String) extends ConvertibleToProgrammingState.LegacyProgrammingState

  object DeployedAnswer {
    private enum SavedSource derives ReadWriter {
      @upickle.implicits.key("Text")
      case Text(text: String, language: AppLanguage.ProgrammingLanguage)
      @upickle.implicits.key("Tree")
      case Tree(expression: BeExpression)
    }

    private final case class Saved(source: SavedSource, dependencies: Set[BeDependency], hash: String) derives ReadWriter

    given ReadWriter[DeployedAnswer] = readwriter[Saved].bimap(
      answer => Saved(answer.source match {
        case ConvertibleToProgrammingState.LegacySource.Text(text, language) => SavedSource.Text(text, language)
        case ConvertibleToProgrammingState.LegacySource.Tree(expression) => SavedSource.Tree(expression)
      }, answer.availableDependencies, answer.hash),
      saved => DeployedAnswer(saved.source match {
        case SavedSource.Text(text, language) => ConvertibleToProgrammingState.LegacySource.Text(text, language)
        case SavedSource.Tree(expression) => ConvertibleToProgrammingState.LegacySource.Tree(expression)
      }, saved.dependencies, saved.hash))
  }

  /** The reference deployed feedback uses for an answer of another format the deployed version wrote as `json`, where
    * the current codec writes it otherwise, as `current`: that version named the answer by the key of its JSON as
    * written, which lists a set (a floor's people) in the order that version kept it, while the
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
    Try(JsonText.read[DeployedTrace](json)).toOption.map(trace => ProgramTrace(trace.entries, trace.omitted, None))

  /** `record`, which deployed feedback holds for its answer `answer` (as converted), with what that version did not
    * record: a run started at the program's start, the main method a plain Run starts at
    * ([[ProgramAnalysis.startMain]]); none for a program without main methods.
    */
  def annotation[A](record: AnnotationRecord[A], answer: Any): AnnotationRecord[A] = (record.value, answer) match {
    // The record's format determines its value's type.
    // Later runs of the same (unconverted) answer name their main method; a run without one is the deployed one's, or
    // one of a program without main methods, for which the start is none as well.
    case (trace: ProgramTrace, state: PseudoProgrammingState) if isDeployed(state) && trace.main.isEmpty =>
      record.copy(value = trace.copy(main = starts.tryLoadingSync(state)(using ExecutionContext.global).get).asInstanceOf[A])
    case _ => record
  }

  private final case class DeployedTrace(entries: Vector[ProgramLogEvent], omitted: Int) derives ReadWriter

  /** A slideshow answer `json` the deployed version wrote: its slides and the navigation recorded up to it
    * (`allPanels`, `events` of `oldPanel`, `newPanel` and `proceededAt`), read as the slide it showed, the latest
    * navigation's target, or its first slide before any. Each navigation wrote a new answer, so the history keeps every
    * slide shown, which [[it.evadid.workbook.interactions.slideshow.SlideshowGrader]] reads. `None` for any other JSON.
    */
  def slideshowState(json: ujson.Value): Option[SlideshowState] =
    Try(JsonText.read[DeployedSlideshow](json)).toOption.flatMap(deployed =>
      deployed.events.maxByOption(_.proceededAt).map(_.newPanel).orElse(deployed.allPanels.headOption)).map(SlideshowState(_))

  private final case class DeployedSlideshowEvent(oldPanel: WorkbookElementReference, newPanel: WorkbookElementReference,
      proceededAt: Instant) derives ReadWriter

  private final case class DeployedSlideshow(allPanels: Seq[WorkbookElementReference], events: Seq[DeployedSlideshowEvent])
    derives ReadWriter

  /** A deployed message author `json` (in chats and in the transcripts of LLM feedback): that version wrote its
    * [[ChatParticipant.BasicPerson]] as JSON text inside a string; `None` for any other JSON.
    */
  def chatParticipant(json: ujson.Value): Option[ChatParticipant] =
    json.strOpt.flatMap(text => Try(JsonText.read[ChatParticipant.BasicPerson](text)).toOption)

  /** A session file `json` the deployed version wrote, continued in the current definition of its workbook (`workbook`,
    * by its id; that version served the Monks workbook, `MonksWorkbook`): its histories (whose answers and runs this exception reads), user, configuration, open section and
    * durations. The deployed copy of the workbook's definition is not read: it defined exercises by the libraries and
    * test worlds of that version. `None` for any other file, or a workbook without a current definition.
    */
  def session(json: String, workbook: String => Option[AllWorkbookInfo]): Option[SessionData] = Try {
    val saved = JsonText.parse(json)
    val info = saved("workbookInfo")
    workbook(info("loadedWorkbook")("rootId").str).map { current =>
      val section = info("config")("activeSection").objOpt.map(_("rootId").str)
      SessionData(JsonText.read[Instant](saved("timestampStorage")),
        JsonText.read[Map[SyncContext, InteractionHistoryJson]](saved("knownUsageData")),
        JsonText.read[User](saved("userInfo")),
        JsonText.read[Option[UserConfig]](saved("userConfig")),
        AllWorkbookInfo(current.loadedWorkbook, WorkbookConfig(section.flatMap(id => current.loadedWorkbook.sections.find(_.elementId == id))),
          JsonText.read[Map[String, Double]](info("estimatedDurations"))))
    }
  }.toOption.flatten

  // Deployed answers saved their libraries as `usesDependencies`, which no current schema has.
  private def payload(json: ujson.Value): Option[Payload] =
    Option.when(json.objOpt.flatMap(_.get("value")).flatMap(_.objOpt).exists(_.contains("usesDependencies")))(
      JsonText.read[Payload](json))

  private def deployed(json: ujson.Value): Option[DeployedAnswer] = payload(json).map(found =>
    DeployedAnswer(found.source, found.dependencies, deployedKey(ujson.Str(found.fingerprint)).fingerprint))

  private[GdpDeployedData] enum Payload derives ReadWriter {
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

    def source: ConvertibleToProgrammingState.LegacySource = this match {
      case SnapModel(value) => ConvertibleToProgrammingState.LegacySource.Text(
        SnapHeaders.converted(value.model.withoutGeneratedImages, value.usesDependencies).toXml, SnapLanguage)
      case JavaStructured(value) => ConvertibleToProgrammingState.LegacySource.Text(text(value.definedClasses), Java)
      case PythonStructured(value) => ConvertibleToProgrammingState.LegacySource.Text(text(value.definedClasses, value.mainScript), Python)
      case Expression(value) => ConvertibleToProgrammingState.LegacySource.Tree(value.expression)
    }

    def dependencies: Set[BeDependency] = this match {
      case SnapModel(value) => value.usesDependencies
      case JavaStructured(value) => value.usesDependencies
      case PythonStructured(value) => value.usesDependencies
      case Expression(value) => value.usesDependencies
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
        collection(map, map.iterator.map((key, entry) => s"${apply(key)} -> ${apply(entry)}").toSeq, map.isInstanceOf[SeqMap[?, ?]])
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
          case (spec, Signature(parameters, result)) => SnapBlockCatalog.pythonNameFromCustomSpec(spec) ->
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

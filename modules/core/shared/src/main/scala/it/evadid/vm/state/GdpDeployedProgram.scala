package it.evadid.vm.state

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.core.util.io.JsonText
import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.conversion.snapcode.SnapMetaHeader
import it.evadid.vm.conversion.snapcode.SnapModelToXml.*
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.snapcode.SnapCustomBlockRules
import it.evadid.vm.state.snap.SnapScalaModel
import it.evadid.vm.types.BeDataType
import upickle.default.*

/** The programs and runs written by the version deployed for the GdP course, the single exception to the persisted-data
  * policy: an answer is held unconverted as a [[PseudoProgrammingState]] of a [[DeployedAnswer]], identified by the
  * fingerprint that version derived from it. The readers run only after the current reader failed. Records of other
  * formats and sessions are read by
  * [[it.evadid.workbook.interactions.programming.GdpDeployedData]].
  */
object GdpDeployedProgram {
  /** A deployed answer `json` held as a pseudo state; `None` for any other JSON. */
  def programmingState(json: ujson.Value): Option[ProgrammingState] =
    deployed(json).map(answer => PseudoProgrammingState.of(answer))

  /** The fingerprint the deployed version derived from the answer `json`, which its feedback references hash; `None`
    * for any other JSON.
    */
  def fingerprint(json: ujson.Value): Option[String] = payload(json).map(_.fingerprint)

  /** Whether `answer` is an answer written by the deployed version. */
  def isDeployed(answer: Any): Boolean = answer match {
    case PseudoProgrammingState(_: DeployedAnswer, _) => true
    case _ => false
  }

  /** An answer the deployed version wrote: its plain text, which the conversion reads, its language and libraries, and the
    * fingerprint that version's feedback hashes. Written again in the current format (key `GdpDeployedAnswer`): the
    * source, the libraries by name and the fingerprint's hash.
    */
  final case class DeployedAnswer(text: String, associatedLanguage: AppLanguage.ProgrammingLanguage,
      availableDependencies: Set[BeDependency], hash: String) extends ConvertibleToProgrammingState.LegacyProgrammingState

  object DeployedAnswer {
    /** The source with its key `Text`, as saved answers hold it. */
    private enum SavedSource derives ReadWriter {
      @upickle.implicits.key("Text")
      case Text(text: String, language: AppLanguage.ProgrammingLanguage)
    }

    private final case class Saved(source: SavedSource, dependencies: Set[BeDependency], hash: String) derives ReadWriter

    given ReadWriter[DeployedAnswer] = readwriter[Saved].bimap(
      answer => Saved(SavedSource.Text(answer.text, answer.associatedLanguage), answer.availableDependencies, answer.hash),
      saved => saved.source match {
        case SavedSource.Text(text, language) => DeployedAnswer(text, language, saved.dependencies, saved.hash)
      })
  }

  // Deployed answers saved their libraries as `usesDependencies`, which no current schema has.
  private def payload(json: ujson.Value): Option[Payload] =
    Option.when(json.objOpt.flatMap(_.get("value")).flatMap(_.objOpt).exists(_.contains("usesDependencies")))(
      JsonText.read[Payload](json))

  private def deployed(json: ujson.Value): Option[DeployedAnswer] = payload(json).map { found =>
    val (text, language) = found.source
    DeployedAnswer(text, language, found.dependencies, ContentIdentity.key(ujson.Str(found.fingerprint)))
  }

  private[GdpDeployedProgram] enum Payload derives ReadWriter {
    @upickle.implicits.key("SnapModel")
    case SnapModel(value: Saved.Snap)
    @upickle.implicits.key("JavaStructured")
    case JavaStructured(value: Saved.Java)
    @upickle.implicits.key("PythonStructured")
    case PythonStructured(value: Saved.Python)

    /** Java's classes and Python's classes and module code as the deployed version joined them, which it ran and
      * fingerprinted.
      */
    private def text(classes: Seq[(ujson.Value, String)], module: String = ""): String =
      (classes.map(_._2) :+ module).filter(_.nonEmpty).mkString("\n\n")

    def fingerprint: String = this match {
      case SnapModel(value) => s"snap:${value.model.withoutGeneratedImages.toXml}"
      case JavaStructured(value) => s"java:${text(value.definedClasses)}"
      case PythonStructured(value) => s"python:${text(value.definedClasses, value.mainScript)}"
    }

    /** Its plain text and that text's language. */
    def source: (String, AppLanguage.ProgrammingLanguage) = this match {
      case SnapModel(value) => SnapHeaders.converted(value.model.withoutGeneratedImages, value.usesDependencies).toXml -> SnapLanguage
      case JavaStructured(value) => text(value.definedClasses) -> Java
      case PythonStructured(value) => text(value.definedClasses, value.mainScript) -> Python
    }

    def dependencies: Set[BeDependency] = this match {
      case SnapModel(value) => value.usesDependencies
      case JavaStructured(value) => value.usesDependencies
      case PythonStructured(value) => value.usesDependencies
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
          case (spec, Signature(parameters, result)) => SnapCustomBlockRules.functionName(spec) ->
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

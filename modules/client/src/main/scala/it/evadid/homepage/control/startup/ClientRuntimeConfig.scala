package it.evadid.homepage.control.startup

import it.evadid.distribution.clients.RemoteExecutionConfig
import it.evadid.core.util.browser.FetchFromRemote
import it.evadid.homepage.control.info.HomepageLoggerInfo
import it.evadid.core.util.logging.Logger
import org.scalajs.dom
import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.timers.{clearTimeout, setTimeout}
import scala.util.Try

object ClientRuntimeConfig {
  private val defaults = Map("EDUSQUIRREL_BACKEND_MODULE_WORKERS" -> "1")

  private def logger: Logger = HomepageLoggerInfo.singleton.contentControlLogger

  private def supplied: Map[String, String] =
    settingsFrom(dom.window.asInstanceOf[js.Dynamic].selectDynamic("EDUSQUIRREL_CLIENT_CONFIG"), logger)

  /** The settings a page supplies as an object of texts, numbers or flags; any other value or entry is ignored with a
    * warning.
    */
  private[startup] def settingsFrom(value: js.Dynamic, logger: Logger): Map[String, String] =
    if js.isUndefined(value) || value == null then Map.empty
    else if js.typeOf(value) != "object" || js.Array.isArray(value) then {
      logger.logExceptionWarn("Ignored the supplied client configuration",
        IllegalArgumentException(s"EDUSQUIRREL_CLIENT_CONFIG is ${js.typeOf(value)}, not an object of settings"))
      Map.empty
    } else js.Object.keys(value.asInstanceOf[js.Object]).iterator.flatMap { key =>
      val setting = value.selectDynamic(key)
      if Set("string", "number", "boolean").contains(js.typeOf(setting)) then Some(key -> setting.toString)
      else {
        logger.logExceptionWarn(s"Ignored the client setting $key",
          IllegalArgumentException(s"$key is ${if setting == null then "null" else js.typeOf(setting)}, not a text"))
        None
      }
    }.toMap

  /** The defaults with the page's settings or, as in [[settings]], without them the ones it has read from `.env`. */
  def current: Map[String, String] = defaults ++ Some(supplied).filter(_.nonEmpty).getOrElse(loaded)

  /** The settings once [[settings]] has completed; empty before. */
  private def loaded: Map[String, String] = settings.value.flatMap(_.toOption).getOrElse(Map.empty)

  private[startup] def parseEnv(text: String): Map[String, String] = text.linesIterator.flatMap { line =>
    val trimmed = line.trim
    val separator = trimmed.indexOf('=')
    Option.when(!trimmed.startsWith("#") && separator > 0) {
      val raw = trimmed.substring(separator + 1).trim
      val quoted = raw.length >= 2 && ((raw.head == '"' && raw.last == '"') || (raw.head == '\'' && raw.last == '\''))
      trimmed.substring(0, separator).trim -> (if quoted then raw.substring(1, raw.length - 1) else raw)
    }
  }.toMap

  /** The defaults with the page's settings or, without them, the ones read from `deployment/client/.env`; the defaults
    * alone when that file is missing, unreadable or slower than 1.5 s. Read once per page.
    */
  lazy val settings: Future[Map[String, String]] = {
    val explicit = supplied
    if explicit.nonEmpty then Future.successful(defaults ++ explicit)
    else {
      val result = Promise[Map[String, String]]()
      val url = new dom.URL("deployment/client/.env", FetchFromRemote.siteRoot).href
      val timeout = setTimeout(1500) {
        result.trySuccess(defaults)
      }
      Try(dom.fetch(url).toFuture.flatMap(response =>
        if response.ok then response.text().toFuture.map(text => defaults ++ parseEnv(text))
        else Future.successful(defaults))).fold(Future.failed, identity)
        .recover { case error =>
          logger.logExceptionWarn("Ignored the unreadable runtime configuration; using the defaults", error)
          defaults
        }.onComplete(result.tryComplete)
      result.future.onComplete(_ => clearTimeout(timeout))
      result.future
    }
  }

  /** The production backend, used unless `EDUSQUIRREL_BACKEND_URL` names another `http(s)://host[:port]`. */
  private[startup] val productionBackend: RemoteExecutionConfig = RemoteExecutionConfig("ypcgzj23.trafficplex.cloud", 443)

  private[startup] def backendFrom(config: Map[String, String]): RemoteExecutionConfig =
    config.get("EDUSQUIRREL_BACKEND_URL").map(_.trim).filter(_.nonEmpty).fold(productionBackend)(RemoteExecutionConfig.fromUrl)

  /** The configured backend once the runtime configuration has loaded; an invalid address fails every backend command. */
  lazy val backend: Future[RemoteExecutionConfig] = settings.map(backendFrom)

  def workerUrl: String = current.get("EDUSQUIRREL_BACKEND_MODULE_WORKER_SCRIPT")
    .filter(_.nonEmpty).map(path => new dom.URL(path, dom.document.baseURI).href).getOrElse(FetchFromRemote.workerUrl)
}

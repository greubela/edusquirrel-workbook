package it.evadid.homepage.control.singletons

import it.evadid.workbook.registry.Commands.given
import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.workbook.session.user.UserTokenInfo.SignedToken
import it.evadid.distribution.clients.{ExecutionClient, RemoteExecutionConfig}
import it.evadid.homepage.control.startup.ClientRuntimeConfig

/** Page-independent defaults: languages and the backend address. */
case class HomepageDefaults() {

  lazy val defaultLanguagesAvailable: Seq[HumanLanguage] = List(German, English)

  /** Commands wait for the runtime configuration, which may name another backend (see `ClientRuntimeConfig.backend`). */
  def backendExecutorWithCredentials(signedToken: Option[SignedToken]): ExecutionClient =
    RemoteExecutionConfig.deferredExecutor(ClientRuntimeConfig.backend, signedToken.map(_.authorization))
}

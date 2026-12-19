package it.evadid.workbook.session.user

import it.evadid.workbook.session.user.User.SingleAccessToken
import it.evadid.workbook.session.user.UserTokenInfo.SignedToken
import it.evadid.workbook.interactions.gpt.LlmConfiguration
import it.evadid.workbook.sync.destination.DatabaseConfigWithCredentials
import upickle.default.*

/** Client credentials cached in IndexedDB. Never include them in server account preferences or exported sessions. */
case class UserCredentials(signedBackendToken: Option[SignedToken] = None,
    singleAccessToken: Option[SingleAccessToken] = None,
    llmApiConfig: Option[LlmConfiguration] = None,
    databaseConfig: Option[DatabaseConfigWithCredentials] = None) derives ReadWriter {
  override def toString: String = "UserCredentials(redacted)"
}

case class SavedUserPreferences(user: User, config: UserConfig) derives ReadWriter

package it.evadid.workbook.session.user


import it.evadid.core.util.io.JsonText
import it.evadid.distribution.clients.Authorization
import java.time.Instant

import upickle.default.*
import it.evadid.core.util.io.serializer.DefaultSerializer.given


object UserTokenInfo {

  case class SignedToken(info: UserTokenInfo, tokenStringWithSignature: String) derives ReadWriter {
    lazy val toJson: String = JsonText.write(this)

    /** The credential backend requests carry. */
    def authorization: Authorization = Authorization(toJson, info.expiresAt)
  }

  object SignedToken {
    val cookieKey: String = Authorization.headerName
  }

}

/** The claims of a signed login token: the account, when the token was issued and until when it is valid, and the
  * account's verification as the backend database recorded it at issue ([[AccountStatus]]). The flags default to
  * false, so tokens issued without them stay readable.
  */
case class UserTokenInfo(user: User, createdAt: Instant, expiresAt: Instant, mailVerified: Boolean = false,
    teacherVerified: Boolean = false) derives ReadWriter {
  lazy val toJson: String = JsonText.write(this)
}

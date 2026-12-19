package it.evadid.distribution.clients

import java.time.Instant

/** The credential a backend request carries in its `Authorization` header and cookie, valid until `expiresAt`. The
  * transport passes it on and sends no login-only command once it has expired; the session layer decides what it holds
  * (`UserTokenInfo.SignedToken.authorization`).
  */
final case class Authorization(value: String, expiresAt: Instant)

object Authorization {
  val headerName: String = "Authorization"
}

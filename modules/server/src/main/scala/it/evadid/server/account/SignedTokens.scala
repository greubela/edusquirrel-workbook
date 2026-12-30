package it.evadid.server.account

import it.evadid.core.util.io.JsonText
import it.evadid.workbook.session.user.UserTokenInfo.SignedToken
import it.evadid.workbook.session.user.UserTokenInfo
import it.evadid.workbook.session.user.User.UserInDatabase
import it.evadid.core.util.io.Serializer
import it.evadid.core.util.logging.Logger
import pdi.jwt.*
import play.api.mvc.{Cookies, Headers}

import java.time.{Instant, ZoneOffset}
import scala.util.{Failure, Success}

/** Issues and verifies the HS256-signed login tokens; `secret` comes from the validated [[it.evadid.server.ServerConfig]]. */
final class SignedTokens(secret: String) {
  require(secret.trim.nonEmpty, "Login tokens require a non-blank signing secret")
  private val algorithm = JwtAlgorithm.HS256

  def isTokenValid(logger: Logger, givenToken: SignedToken): Boolean =
    JwtJson.decodeJson(givenToken.tokenStringWithSignature, secret, Seq(algorithm)) match {
      case Success(jsonClaims) => try {
        val parsedUserInfo = JsonText.read[UserTokenInfo](jsonClaims.toString)
        // The claims must match the signed ones first, so the expiry checked below is the signed one.
        if parsedUserInfo != givenToken.info then {
          logger.logWarn("Dismissed token because claimed info does not match actual info")
          false
        } else if !givenToken.authorization.isValidAt(Instant.now()) then {
          logger.logWarn(s"Dismissed token because it expired at ${parsedUserInfo.expiresAt}!")
          false
        } else true
      } catch {
        case e: Exception =>
          logger.logExceptionWarn("Dismissed token because of deserialization or logic error", e)
          false
      }
      case Failure(exception) =>
        logger.logExceptionWarn("Dismissed token because cryptographic signature verification failed", exception)
        false
    }

  /** A token for `account` valid for a year, claiming its verification as stored now. */
  def createToken(account: UserInDatabase): SignedToken = {
    val now = Instant.now()
    val tokenInfo = UserTokenInfo(account.user, now, now.atOffset(ZoneOffset.UTC).plusYears(1).toInstant,
      account.mailVerified, account.teacherVerified)
    SignedToken(tokenInfo, JwtJson.encode(tokenInfo.toJson, secret, algorithm))
  }

  /** The first claimed token from the request's cookies or header that verifies. */
  def verifiedToken(cookies: Cookies, headers: Headers, logger: Logger): Option[SignedToken] =
    SignedTokens.claimedTokens(cookies, headers).find(isTokenValid(logger, _))
}

object SignedTokens {
  /** Tokens claimed in the auth cookie or header; unreadable claims are skipped. */
  def claimedTokens(cookies: Cookies, headers: Headers): Seq[SignedToken] = {
    val claimed = cookies.filter(_.name == SignedToken.cookieKey).map(_.value).toList ++ headers.toSimpleMap.get(SignedToken.cookieKey).toList
    Serializer.fromUpickleJson[SignedToken].tryDeserializeAll(claimed).inputAfterOperation.toList
  }
}

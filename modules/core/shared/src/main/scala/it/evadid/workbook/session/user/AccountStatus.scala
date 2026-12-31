package it.evadid.workbook.session.user

import it.evadid.workbook.session.user.UserTokenInfo.SignedToken

import java.time.Instant

/** How far a profile is connected to its backend account, which the account page shows and offers the next step for.
  * Derived only by [[AccountStatus.of]] from the profile and its login token; the backend database records the
  * verification ([[User.UserInDatabase]]), the token carries it ([[UserTokenInfo]]).
  */
enum AccountStatus {
  /** A local profile, kept only in this browser (`UserConfig.isOnlineAccount = false`). */
  case Offline

  /** An online account without a live login token, e.g. one whose token expired during work. Never stored. */
  case LoggedOut

  /** Signed in; access to the mail address is not proven. */
  case Registered

  /** Signed in; the account logged in with a code mailed to its current address at least once. */
  case Verified
}

object AccountStatus {
  def of(info: AllUserInfo, now: Instant): AccountStatus =
    if !info.config.isOnlineAccount then Offline
    else liveToken(info, now).fold(LoggedOut)(token => if token.info.mailVerified then Verified else Registered)

  /** Whether the signed-in account was confirmed as a teacher; independent of the mail address's verification. */
  def isVerifiedTeacher(info: AllUserInfo, now: Instant): Boolean =
    info.config.isOnlineAccount && liveToken(info, now).exists(_.info.teacherVerified)

  /** Whether the workbook shows its material for teachers: to a confirmed teacher who has not switched the teacher mode
    * off ([[UserConfig.teacherMode]]).
    */
  def usesTeacherMode(info: AllUserInfo, now: Instant): Boolean =
    info.config.teacherMode && isVerifiedTeacher(info, now)

  private def liveToken(info: AllUserInfo, now: Instant): Option[SignedToken] =
    info.credentials.signedBackendToken.filter(_.authorization.isValidAt(now))
}

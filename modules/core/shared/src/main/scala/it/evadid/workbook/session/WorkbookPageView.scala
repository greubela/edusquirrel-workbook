package it.evadid.workbook.session

import it.evadid.workbook.session.user.User

/** What the workbook page shows. Which page the address opens is [[it.evadid.workbook.content.SiteRoute]]'s; this is
  * the catalogue's and a workbook's state within it.
  */
enum WorkbookPageView {
  /** No workbook: the catalogue. */
  case Catalogue
  /** A workbook while the automatic login runs: its title and a status, not the login page, which would show only to
    * vanish when the login succeeds.
    */
  case SigningIn(workbook: AllWorkbookInfo)
  /** A workbook without a user: the login page. */
  case Login(workbook: AllWorkbookInfo)
  /** A workbook and who works in it. */
  case Working(workbook: AllWorkbookInfo, user: User)

  /** The workbook shown, none in the catalogue. */
  def shownWorkbook: Option[AllWorkbookInfo] = this match {
    case Catalogue => None
    case SigningIn(info) => Some(info)
    case Login(info) => Some(info)
    case Working(info, _) => Some(info)
  }
}

object WorkbookPageView {
  /** The view of `workbook` for the signed-in `user`, `signingIn` while the automatic login runs. */
  def of(workbook: Option[AllWorkbookInfo], user: Option[User], signingIn: Boolean): WorkbookPageView =
    (workbook, user) match {
      case (None, _) => Catalogue
      case (Some(info), Some(signedIn)) => Working(info, signedIn)
      case (Some(info), None) => if signingIn then SigningIn(info) else Login(info)
    }
}

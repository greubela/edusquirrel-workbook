# Workbook registration and login

Account commands travel through the authenticated backend transport. Server handlers are
[`AccountCommands`](../../modules/server/src/main/scala/it/evadid/server/account/AccountCommands.scala) and
[`AccountRows`](../../modules/server/src/main/scala/it/evadid/server/account/AccountRows.scala) (their database contracts:
[backend server](backend-server.md#contracts)); the login form is
[`HtmlLoginElement`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/controlElements/HtmlLoginElement.scala),
the account page is
[`AccountPage`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/controlElements/AccountPage.scala)
(both build on `LoginFormControls`), account transitions are
[`UserSessionControl`](../../modules/client/src/main/scala/it/evadid/homepage/control/change/UserSessionControl.scala).

## Contracts

- **Registration and login.** Registration creates an account and returns a signed session token; duplicate addresses
  or user IDs are rejected. Existing users request a login code and log in with address and code. Only that explicit
  request sends mail; a failed login sends none and issues no token. An unknown address is reported as such without
  SMTP; a delivery failure shows a server error and allows retry. Missing or invalid stored codes are discarded, and a
  request creates a new one. Creation and updates are distinct commands; updates require the authenticated user's ID.
  SMTP runs after the database connection is released.
- **Verified mail and teachers.** `user.mailVerified` starts at 0; only logging in with a mailed code sets it
  (`AccountRows.markMailVerified`), signed-token logins leave it, and changing the address resets it.
  `user.teacherVerified` is set by hand by the operator; a mail change keeps it, since the same person proved access to
  the previous address.
- **Signed tokens.** A token (`UserTokenInfo`) claims the account and both flags as stored when it was issued, and is
  valid for a year. Every accepted login, also with a signed token on each visit, issues a new token, so changed flags
  reach the client on its next visit; account creation and updates return one too.
- **Account status.** [`AccountStatus.of`](../../modules/core/shared/src/main/scala/it/evadid/workbook/session/user/AccountStatus.scala)
  is the one derivation: `Offline` for a local profile, `LoggedOut` for an online one without a live token (e.g. it
  expired during work; startup still shows the login page then), else `Registered` or `Verified` by the token's
  `mailVerified`. Being a confirmed teacher (`AccountStatus.isVerifiedTeacher`) is separate from the status; the account
  page shows it only for `Verified` accounts ("Confirmed (as teacher)"), so after a mail change a teacher sees
  "Registered (Unconfirmed)" until the new address is confirmed. Only a confirmed teacher has the teacher mode,
  which shows the material for teachers and can be switched off on the settings page (`UserConfig.teacherMode`,
  `AccountStatus.usesTeacherMode`; what it shows: [workbook boxes](../lookandfeel/workbook-boxes.md),
  [task chat](../project/interaction-consolidation.md)).
- **Account page.** Shows the status, derived when the page opens and whenever the profile changes (not on a timer), and its next step. An offline profile registers under its own ID with a name
  and address and may add the server destinations (`UserConfig.online`); the existing synchronization then sends the
  open workbook's answers and those of other workbooks when they are opened, there is no bulk upload. Logging in again
  and verifying use the login page's code login with the account's address. Signed-in accounts change their address at
  once through `update-account`; the server mails a notice to the previous address with the new one in CC, for a
  confirmed teacher also the operator (`TEACHER_VERIFICATION_MAIL`). A failed notice does not undo the change. Verified
  accounts that are no teachers yet send a description and optional attachments (`teacher-verification-request`) to
  the operator with their own address in CC; the server refuses accounts without a verified address. Only the
  server's own mails carry CC (`MailSender.send`); `send-mail-request` from browsers reaches only the sender's address.
- **Same person.** A user change keeps the answers and downloads no session file when the account ID stays, e.g. after
  verifying, logging in again, changing the address or registering an offline profile; another person or a logout
  downloads the previous user's session first.
- **Preferences.** Identity and preferences are separate: invalid database preferences are replaced by
  `UserConfig.defaults(isLocalAccount = false)` and never block code delivery or account lookup.
- **Form.** It keeps entered or restored details, normalizes addresses, trims pasted codes, ignores repeated
  submissions while one is pending and shows asynchronous failures as translated feedback (login language maps; styles in
  `homepage/css/workbook/workbook-structure.css`).
- **Browser storage.** localStorage holds only `user` and `config`. `AllUserInfo`, with backend/login tokens and custom
  database/LLM credentials, is cached as `edusquirrel-session` in IndexedDB (`EvaDidCacheDb`, `cache`); reload
  validates its token, logout removes it. Credentials never reach server preferences, localStorage or exported
  sessions. Storage failures do not stop login or logout from updating the in-memory session. Only the current schema
  is read: unreadable login records are discarded, other saved data is left intact.
- **Startup.** A local profile is restored; an online account signs in if the backend accepts its cached token.
  Otherwise the cached login is cleared and the login page shows, pre-filled with the last recognized name and address
  (`UserSessionControl.loginIdentity`). While this is decided, a workbook page shows only its title and "please wait"
  (`WorkbookPageView.SigningIn`), not the login page, which would show only to vanish. "Start locally" without a name
  creates `Anonymous` / `anonymous@evadid.it` (`User.createAnonymous`), saved and restored like a named local profile until logout. Local accounts are recognized
  only by `UserConfig.isOnlineAccount = false`, never by name or mail; an online account loaded from a session file is
  never continued as a local one.

## Diagnosing failures

SMTP failures distinguish rejected authentication/delivery, DNS, connection, TLS and timeouts (10 s connect, 15 s
read/write) without echoing message contents or codes. Browser request errors name the command and tell the 60-second
backend timeout from cancellation or network failure. A command-pool error is a summary: inspect the underlying server
exception, and check the submitted identity, backend configuration and token expiry before changing client behavior.
Fixes reach a running installation only through [deployment](../workflow/deployment.md).

## Verification

```sh
sbt 'server/test ; client/test ; buildJS'
npm run test:workbooks -- account-session
```

Unit tests use JDBC doubles and intercepted backend requests, creating no accounts and sending no mail.
`sbt 'server / MysqlIntegration / test'` runs the real account handlers and `AccountRows` queries against MySQL (`MYSQL_IMAGE` of [common.sh](../../deployment/lib/common.sh))
from `deployment/database/setup.sql` (duplicates, normalization, Unicode, isolation, token expiry and ownership,
malformed preferences), never calling SMTP; run it locally as the [test guide](../workflow/tests.md#run-tests)
describes. Account and log tables: [database guide](database-setup-and-connections.md).

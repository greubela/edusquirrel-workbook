# Workbook registration and login

Account commands travel through the authenticated backend transport. Server handlers are
[`AccountCommands`](../../modules/server/src/main/scala/it/evadid/server/account/AccountCommands.scala) and
[`AccountRows`](../../modules/server/src/main/scala/it/evadid/server/account/AccountRows.scala) (their database contracts:
[backend server](backend-server.md#contracts)); the login form is
[`HtmlLoginElement`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/controlElements/HtmlLoginElement.scala),
account transitions are
[`UserSessionControl`](../../modules/client/src/main/scala/it/evadid/homepage/control/change/UserSessionControl.scala).

## Contracts

- **Registration and login.** Registration creates an account and returns a signed session token; duplicate addresses
  or user IDs are rejected. Existing users request a login code and log in with address and code. Only that explicit
  request sends mail; a failed login sends none and issues no token. An unknown address is reported as such without
  SMTP; a delivery failure shows a server error and allows retry. Missing or invalid stored codes are discarded, and a
  request creates a new one. Creation and updates are distinct commands; updates require the authenticated user's ID.
  SMTP runs after the database connection is released.
- **Verified mail.** `user.mailVerified` starts at 0; only logging in with a mailed code sets it
  (`AccountRows.markMailVerified`), signed-token logins leave it, and changing the address resets it.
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
  (`UserSessionControl.loginIdentity`). "Start locally" without a name creates `Anonymous` / `anonymous@evadid.it`
  (`User.createAnonymous`), saved and restored like a named local profile until logout. Local accounts are recognized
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
`sbt 'server / MysqlIntegration / test'` runs the real account handlers and `AccountRows` queries against MySQL 8.4
from `deployment/database/setup.sql` (duplicates, normalization, Unicode, isolation, token expiry and ownership,
malformed preferences), never calling SMTP; run it locally as the [test guide](../workflow/tests.md#run-tests)
describes. Account and log tables: [database guide](database-setup-and-connections.md).

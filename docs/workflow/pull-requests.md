# Pull requests

How to prepare, open and finish a pull request.

## Rules

- **Up to date first.** Before working on a branch, fetch it and its base (`git fetch origin <branch> <base>`) and merge what you lack (the base too, before opening or updating a pull request).
- **One merge brings everything in.** Work that builds on an unmerged pull request branches from it, targets the base branch, and closes the earlier pull request with a link to the new one; leave no pull requests that must be merged in order. Never push to a merged pull request's branch for new work: open a new pull request.
- **Local tests: only the affected ones.** An up-to-date branch's tests are assumed to pass. Run locally only the tests dedicated to your change, building only the half it needs: shared core on the JVM (`coreJVM/test`); `coreJS` and `client` only for client, facade and browser-platform code. CI runs the full suites.
- **Draft while in development.** Open a pull request as a draft and keep it a draft as long as work on it goes on
  (open design decisions, missing commits, red CI), so that it is not reviewed or merged by mistake. Mark it ready for
  review only when the work is finished and CI is green on the head; turn it back into a draft when new work starts on
  it.
- **Finish on green CI.** Push the final state, get notified when CI completes (in cloud sessions
  `subscribe_pr_activity`, elsewhere a scheduled check-in), and fix what fails until CI is green on the head.
- Fill in the [pull request template](../../.github/pull_request_template.md). Its Tests section names the tests run
  locally ([tests](tests.md)).
- **Related functionality: one pull request, several commits.** Functionality that belongs together lands in one
  pull request, split into commits by step, so that one review sees all of it. Split it into several pull requests
  only when the parts are independent in content (each is useful and reviewable without the others), or when projects
  running in parallel depend on a part and need it merged first.

## Screenshots for UI changes

A pull request that changes what users see (pages, editors, dialogs, styles, texts) is presented with screenshots in
the chat, not in the pull request: before → after, or at least after. Show them before reporting the pull request
ready for review, so that the user sees them before merging. Take them with Playwright at `deviceScaleFactor: 2`,
cropped to the changed area (`locator.screenshot()`); take "before" from a build of the base branch. Attach them to
the chat message; commit none to the branch.


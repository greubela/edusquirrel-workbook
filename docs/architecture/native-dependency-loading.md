# Native dependency loading

Snap, CodeMirror and Pyodide reach their native runtimes through one path, `FetchFromRemote.getAsResource`; no loader
keeps a cache of its own. Untyped `js.Dynamic` access in the Snap client and Snap's own flush-on-leave are separate
topics.

**One loader.** `FetchFromRemote` (core/js) brings anything from a URL into the page: bytes, and native code the page
runs ([`NativeResource`](../../modules/core/js/src/main/scala/it/evadid/core/util/browser/FetchFromRemote.scala): a classic `Script`
or an ES `Module`, each with a deadline). `getAsResource` runs one through an `EvaDataCache` (one run per URL, shared; a failed run is retried by the next
call and a failed script removed). A caller waits at most the deadline, but the run goes on, so a slow resource is
never inserted twice and the next call gets it at once; `whenRun` waits without deadline. `getAsResources` hints all and runs them in
order; `hint` only lets the browser fetch early (workers). `siteRoot`, `resourceUrl` and `workerUrl` live in its
companion. `DownloadTo` hands files out.

**Facades declare their runtime.** A
[`NativeRuntime`](../../modules/core/js/src/main/scala/it/evadid/facades/EvaExternalDependency.scala) is a facade's
resources, its `available` check and an idempotent `install` of the results (Snap's serializer patch and asset folder,
CodeMirror's library publication); `runtime.dependency(create)` is the `ExternalDependency` of its handles. A Snap
language is a runtime of its own: Snap's scripts plus `lang-xx.js`, with no availability shortcut (Snap lists every
language in its dictionary before loading one). Pyodide imports its module through
`getAsResource` and creates each interpreter from the namespace.

**The Snap client awaits Futures like CodeMirror.** `SnapCodeEditorImpl.ready(language)` and
`readyToPreview(language)` (in the preview turn) return `Future[Unit]`. Editor and previews await them with
`SnapCodeEditorImpl.whileMounted`, outside any Airstream transaction (a Var set inside one reads back only after it,
and the native session's language must be set before it draws); unmounting drops a late result, and the editor shows
only the language still requested.

## Rules

- `getAsResource` lives only on `FetchFromRemote` (core/js), not on the shared `FetchFrom`: running a script or
  importing a module exists only in the browser.
- Each resource has a deadline, 30 s by default and 15 s for CodeMirror. A runtime whose resources arrive after the
  deadline is still installed when they do (`NativeRuntime.loaded`: CodeMirror still publishes a late module). Snap
  previews wait passively without deadline (`Snap.loadedLanguage`) and draw once the runtime has loaded; they fail
  only when loading fails.

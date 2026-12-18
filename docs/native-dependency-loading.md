# Native dependency loading (design)

**Status: design, agreed and implemented.** Review finding R5: Snap and CodeMirror reached their native runtimes in
different ways. Untyped `js.Dynamic` access in the Snap client and Snap's own flush-on-leave are out of scope (see the
to-do list).

## Before

Five loaders, four of them with a hand-made cache (against the cache rule): `BrowserLoading.load`/`ordered` (classic
scripts), `Snap.load` on top of it, `CodeMirror.loadModules` and `PyodideLoader.module` (ES modules), next to
`FetchFromRemote.fetch` (file bytes, `EvaDataCache`). The Snap client took `render`/`onError` callbacks
(`whenReady`, `whenReadyToPreview`) and guarded late results with request tokens and `active` Vars, while
`CodeMirrorEditor` awaited a `Future`.

## Design

**One loader.** `FetchFromRemote` (core/js) brings anything from a URL into the page: bytes, and native code the page
runs ([`NativeResource`](../modules/core/js/src/main/scala/it/evadid/util/FetchFromRemote.scala): a classic `Script`
or an ES `Module`, each with a deadline). `getAsResource` runs one through an `EvaDataCache` (shared, failures and
missed deadlines retried by the next call; a failed script is removed); `getAsResources` hints all and runs them in
order; `hint` only lets the browser fetch early (workers). `siteRoot`, `resourceUrl` and `workerUrl` live in its
companion. `DownloadTo` is unchanged: it hands files out.

**Facades declare their runtime.** A
[`NativeRuntime`](../modules/core/js/src/main/scala/it/evadid/facades/EvaExternalDependency.scala) is a facade's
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

## Decisions

- **D1** `getAsResource` lives only on `FetchFromRemote` (core/js), not on the shared `FetchFrom`: running a script or
  importing a module exists only in the browser (Andre, 2026-12-18).
- **D2** Each resource has a deadline, 30 s by default and 15 s for CodeMirror. A module that arrives after its
  deadline is not installed by itself; the browser keeps it, so the next request installs it at once.

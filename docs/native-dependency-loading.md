# Native dependency loading (design)

**Status: design agreed (Andre, 2026-12-18), being implemented.** Review finding R5: Snap and CodeMirror reach their native runtimes in different
ways. This document proposes one loading path. Untyped `js.Dynamic` access in the Snap client and Snap's own
flush-on-leave are out of scope (see the to-do list).

## Today

Five loaders, four of them with a hand-made cache (against the cache rule):

| Loader | What it loads | Own cache |
| --- | --- | --- |
| `BrowserLoading.load`/`ordered` | classic scripts (Snap, JSXGraph, Algebrite, Snap languages) | `loads: Var[Map]` |
| `Snap.load` | on top of `BrowserLoading.ordered` | `pending: Var` |
| `CodeMirror.loadModules` | one ES module, 15 s deadline | `pending: Var` |
| `PyodideLoader.module` | one ES module | `imported: Var` |
| `FetchFromRemote.fetch` | file bytes | `EvaDataCache` |

The facades all expose `ExternalDependency`, but the Snap client does not use it: `SnapMorphicSession.whenReady`/
`whenReadyToPreview` take `render`/`onError` callbacks, and `SnapCodeEditor`, `SnapPreviewEditor` and
`SnapBlockPicker` guard late results with request tokens and `active` Vars. `CodeMirrorEditor` awaits a `Future` from
`createInstance()` and drops it after unmount.

## Proposal

### 1. `FetchFromRemote.getAsResource`

`FetchFromRemote` (core/js) becomes the one place that brings anything from a URL into the page: bytes (as today) and
native resources the page runs.

```scala
/** Code the page runs rather than reads. */
enum NativeResource:
  case Script(url: String) // a classic <script>: defines globals
  case Module(url: String) // an ES module: yields its namespace

/** Runs `resource` once per page and shares it; a failure (or the deadline) is retried by the next call. */
def getAsResource(resource: NativeResource, deadlineMillis: Double = 30000): Future[js.Any]

/** Fetches all at once (preload hints) and runs them in order; stops at the first failure. */
def getAsResources(resources: Seq[NativeResource]): Future[Seq[js.Any]]

def resourceUrl(path: String): String // was BrowserLoading.resource; siteRoot and worker move along
```

Loads go through an `EvaDataCache[NativeResource, js.Any]` like `fetch`. `BrowserLoading` is removed; its
callers (`UiIcon`, `ClientRuntimeConfig`, `Workers`) use `FetchFromRemote`.

`DownloadTo`/`DownloadToDisc` stay as they are: they hand files out, nothing is loaded through them.

### 2. `ExternalDependency` on top of it

```scala
final class ExternalDependency[T](resources: Seq[NativeResource], available: () => Boolean,
    install: Seq[js.Any] => Unit, create: () => T)
```

`preload()` is `getAsResources(resources)` followed by `install` (idempotent: Snap's serializer patch, CodeMirror's
publication of its libraries), unless `available()`. The facade caches `Snap.pending`, `CodeMirror.pending` and
`PyodideLoader.imported` go away; Pyodide's interpreter is created from the module namespace `install` receives.
A Snap language is a dependency of its own: Snap's scripts plus `lang-xx.js`.

### 3. Snap client like CodeMirror

`SnapCodeEditorImpl.whenReady(…, render, onError)` and `whenReadyToPreview` become `ready(language): Future[Unit]`
and `readyToPreview(language): Future[Unit]` (the preview turn stays: it is scheduling, not loading). The editor and
the previews follow the language with `flatMapSwitch` over `EventStream.fromFuture`, so a stale result is dropped by
the switch instead of by request tokens and `active` Vars.

## Decisions

- **D1 Where `getAsResource` lives.** Proposed: only on `FetchFromRemote` (core/js), because running a script or
  importing a module exists only in the browser. Alternative: an abstract `getAsResource` on the shared `FetchFrom`,
  which a JVM implementation would have to answer with bytes. *Agreed: only on `FetchFromRemote`.*
- **D2 Deadline.** Proposed: one default of 30 s per resource; CodeMirror keeps its 15 s and still publishes a module
  that arrives late. *Taken as proposed.*

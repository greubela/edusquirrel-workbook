# Performanz-Analyse und Caches außerhalb von EvaDataCache

Stand: 14.12.2026. Es handelt sich um eine statische Code-Analyse von `greubela/edusquirrel-workbook`. Die Messwerte stammen aus `langsamkeit-analyse/`.

## Caches außerhalb von EvaDataCache

| Stelle | Art | Status |
| --- | --- | --- |
| `FeedbackControl` (pending/computed für Bewertungen, Hinweise und Annotationen) | Eigene, unbegrenzte Maps pro Antwort | **Behoben** in [PR 879](https://github.com/greubela/edusquirrel-workbook/pull/879): läuft jetzt über `EvaDataCacheWithContext`, 1024 Einträge pro Aufgabe und Feedback-Art |
| `FunctionalUtility.withCacheAndResolvedDependencies` (über `Tree.mapWithStructure`) | `mutable.Map`-Memo, gilt nur für einen Aufruf | Bleibt so (Entscheidung „So lassen“) |
| eva2: `FloorMatrix.reachableNeighbourCache`, `EvaMapDrawer.imgCache`, `ControllableHtmlFloorMap.tileCache`, `ImageDrawer.cachedImages` | Unbegrenzte `mutable.HashMap` | Bleibt so |
| `CachedPathfinding`, `ReveresedCachedPathfinding`, `CachedObjectPoolFactoryMap` | Toter Code, nirgends benutzt | Offen: könnten gelöscht werden |
| `lazy val`s auf unveränderlichen Werten, `BrowserLoading.loads`, Snaps `paletteCache`, IndexedDB-Speicher für Sprache und Login | Abgeleitete Werte bzw. Persistenz | Okay |

## Performanz-Engpässe

Messwert aus dem früheren Stresstest: Der Input-Median steigt auch nach dem IndexedDB-Fix noch von 9 auf 18 ms, wenn die Zahl der Events von 149 auf 4149 wächst.

1. **Projektionen pro Änderung** (`core/js/.../InteractionSignals.scala:23`): Bei jeder Änderung irgendwo auf der Seite rechnet jede gemountete Aufgabe ihre Projektionen neu. Das sind `navigationSignal` (`AnswerNavigation.of` sortiert alle Antwort-Events), `answerSignal` (`latestAnswer` ist ein `def` und läuft jedes Mal über alle Events) und `reportSignal`. Der Aufwand wächst mit der Summe der Events auf der ganzen Seite.
   *Abhilfe:* erst den Eintrag der Aufgabe projizieren und mit `distinct` filtern, dann daraus ableiten. Oder `latestAnswer` und die Navigation als `lazy val` an die History hängen.
2. **Jede neue History prüft alles neu:** Der Konstruktor von `InteractionEvents` prüft jedes Event mit `requireComplete` (Reflection), und `addState` vergleicht linear alle Zustände. Pro Änderung kostet das O(n).
3. **Fingerprint-Cache:** Er fasst 4096 Einträge pro Format. Darüber hinaus wird bei jeder neuen History jeder Fingerprint neu serialisiert und gehasht. Bei Programmen ist das teuer.
4. **`ensureSynced` alle 10 s:** `cleanWithStrategy` läuft pro History und Ziel.

Status: Die Punkte 1 bis 3 sind in [PR 889](https://github.com/greubela/edusquirrel-workbook/pull/889) umgesetzt (noch nicht gemergt). Danach bleiben offen: `ensureSynced` alle 10 s, das Fingerprinting aller Antworten bei Stores mit SYNC_LAST/SYNC_MAJOR, die Kapazität 4096 des Fingerprint-Caches und der tote Evakuierungs-Code.

## Neuladen bei Programmieraufgaben

Programmieraufgaben laden nicht regelmäßig neu. Der Code-Editor hält Entwürfe intern und schreibt die zentrale Antwort nur beim Commit (MINOR) oder beim Verlassen (TEMPORARY). Ändert sich eine andere Aufgabe, bekommt der Editor über `answerSignal` nichts Neues, weil `distinct` das abfängt. Es wird nur neu *berechnet* (siehe Punkt 1, `navigationSignal` in `WorkbookEvaEditor.scala:32`), nicht neu geladen.

## Nachtrag: Programmiereditor mit langer History (Messung 14.12.)

Messung lokal (Dev-Build, Chromium headless, Python/Turtle-Aufgabe). Die History der Aufgabe wurde in IndexedDB mit N zusätzlichen Antwortständen (Programme mit 10–50 Zeilen) aufgebläht, danach neu geladen, Editor geöffnet und 19 Zeichen getippt.

| N Zustände | Record | Laden | Editor öffnen | Tippen Median / Max | Längster Long Task | Heap |
|---|---|---|---|---|---|---|
| 0 | 3 KB | 7,5 s | 216 ms | 56 / 68 ms | – | 109 MB |
| 300 | 417 KB | 7,6 s | 227 ms | 53 / 66 ms | – | 287 MB |
| 1000 | 1,4 MB | 7,3 s | 248 ms | 54 / 63 ms | 253 ms | 153 MB |
| 5000 | 7,3 MB | 9,3 s | 218 ms | 23 / 63 ms | 1164 ms | 375 MB |

(Heap schwankt stark mit GC-Zeitpunkt; nur als Größenordnung.)

**Ergebnis:** Tippen und Öffnen des Editors hängen nicht von der Länge der History ab. Teuer ist das lokale Speichern nach jedem Commit (Tipp-Pause):
`SyncDestinationHistoryHandler.storeHistory` (LocalIndexedDbStorageSyncHandler.updateElementRaw) liest den gesamten Record, mergt die neuen Events hinein und **serialisiert die komplette History neu** (`merged.serialized`, upickle `writeJs` + `mkString`), dann `put` des ganzen Strings. Kosten O(Länge der History) pro Commit: ~250 ms bei 1000, ~1,2 s bei 5000 Zuständen, als ein Long Task, der den Main-Thread blockiert (Tastendruck in dem Moment wartet so lange). Im Profil fast vollständig Serialisierung (upickle/ujson, mkString), IndexedDB selbst kaum.

Server-Sync ist nicht betroffen: `RemoteHistoryCache.send` schickt nur die Deltas.

**Möglichkeiten:**
1. Ohne Formatänderung: den zuletzt geschriebenen Record-Text pro Schlüssel merken und neue Events textuell anhängen statt alles neu zu serialisieren (bzw. die schon geschriebenen Event-JSONs wiederverwenden). Erwartet: Großteil der Serialisierungszeit fällt weg, übrig bleibt Konkatenation + `put`.
2. Mit Formatänderung (nur mit Andres OK): History pro Aufgabe in Chunks/Einzel-Events in IndexedDB ablegen (append-only), dann kostet ein Commit O(Delta).
3. Zusätzlich Laden: +2 s bei 5000 Zuständen durch Dekodieren der vollständigen Histories beim Start.

## Nachtrag: Neumessung nach nativem JSON (15.12.)

Gemessen auf main `b1de4653` (nach PR 897/898/899) und zum Vergleich auf `6347fd93` (Stand direkt vor PR 897), gleiche Maschine, abwechselnd, je 2 Durchläufe, Mittelwerte. Dev-Build, Chromium headless, Turtle-Aufgabe `einstieg-t1-s0`, N zusätzliche Antwortstände mit verschiedenen Programmen (10–50 Zeilen). Skripte und Rohdaten: `history-ladezeit/`.

| N | Record | Laden bis Abschnitt (vor 897 → main) | Main-Thread-Long-Tasks beim Laden | Editor öffnen | Tippen Median / Max | Commit (längster Long Task) |
|---|---|---|---|---|---|---|
| 0 | 2 KB | 5,7 → 4,8 s | 2,8 → 2,3 s | 0,37 → 0,36 s | 16/38 → 13/51 ms | 62 → 60 ms |
| 300 | 406 KB | 5,1 → 5,5 s | 2,6 → 2,7 s | 0,34 → 0,35 s | 14/34 → 14/28 ms | 162 → 67 ms |
| 1000 | 1,4 MB | 6,2 → 5,2 s | 3,5 → 2,7 s | 0,36 → 0,35 s | 14/26 → 15/27 ms | 452 → 159 ms |
| 5000 | 6,9 MB | 6,1 → 5,5 s | 3,5 → 3,1 s | 0,28 → 0,41 s | 16/28 → 14/30 ms | 2189 → 681 ms |

Die Ladezeit streut zwischen Durchläufen um etwa ±0,6 s.

- **Laden:** Bei 5000 Zuständen kostet das Laden auf main etwa 0,7–1,0 s mehr Main-Thread-Zeit als bei 0 (CPU-Profil: +1,0 s). Davon entfallen ~0,8 s auf `InteractionHistoryJson.deserialize`: `JSON.parse` selbst nur ~0,1 s, ~0,7 s auf `toTyped` (upickle liest den Baum in die Event-Objekte). Die früher genannten +2 s ließen sich hier auch mit dem alten Stand nicht reproduzieren (dort ebenfalls ~+0,5–0,7 s); das native JSON ändert am Laden wenig, weil das Textparsen nie der Hauptanteil war. Der längste einzelne Long Task beim Laden steigt nur von ~0,6 auf ~0,8 s.
- **Commit:** Hier wirkt das native JSON deutlich: bei 5000 Zuständen ~0,7 s statt ~2,2 s, bei 1000 ~0,16 s statt ~0,45 s. Es bleibt O(Länge der History) pro Commit.
- **Editor öffnen und Tippen** hängen weiterhin nicht von der History-Länge ab.
- **`ensureSynced`** läuft seit PR 891 (Commit `359a1d56`) alle 120 s, nicht mehr alle 10 s (`HtmlWorkbookDomElement.scala:27`).

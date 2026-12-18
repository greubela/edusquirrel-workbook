# deployAll profilieren – Zwischenstand (18.12.2026)

## Was deployAll tut
`project/BuildCommands.scala`: `Def.sequential(buildClientDeploy, buildWorkerDeploy, buildServerDeploy)`
- client: `client/fullLinkJS` (Scala.js-Optimizer, kein Closure; ~34 MB JS + 22 MB Source Map)
- worker: `worker/fullLinkJS` (~23 MB JS + 15 MB Source Map)
- server: `server/assembly`
Danach je ein SHA-256-Vergleich und ggf. Kopie nach newest/stable/history (Millisekunden).
Absichtlich sequentiell (Kommentar: sonst Konkurrenz um den Heap).

## Messung im Cloud-Container (Linux, 4 Kerne, 15 GB, -Xmx8G, sbt 2.1.3)
Nach warmem Compile, jeweils frische sbt-JVM:
| Schritt | Dauer |
|---|---|
| buildClientDeploy (fullLinkJS client) | 32 s (37 s inkl. sbt-Start) |
| buildWorkerDeploy (fullLinkJS worker) | 24 s (28 s) |
| buildServerDeploy (assembly) | 12 s (16 s) |
| deployAll ohne Änderung | 7 s (12 s), Cache 100 % |
| Kalt-Compile client+worker+server | 5 min 20 s |

## Andres Läufe (Windows, IntelliJ-sbt-Shell)
- 340 s, Cache 85 %, 6 onsite tasks, 2 errors – ohne Änderung an den Artefakten (alles „Kept“).
- 979 s, Cache 64 %, 15 onsite tasks, 2 errors – nach Änderung an 2 Core-Dateien:
  coreJS-Compile → Full optimizing client → Full optimizing worker → coreJVM-Compile → assembly.
- Heap der IntelliJ-Shell: max 4 GB (nicht die 8 GB aus `.jvmopts`); GC nur 2,1 %, also nicht der Engpass.
- Älterer deploy.sh-Lauf (sbt 1.13, 28.11.): Build in ~10 s, weil alles aktuell war.

## Bisherige Einordnung
- Dieselben Schritte dauern hier ~70 s; bei Andre 340–979 s. Der Unterschied liegt also eher an der
  Umgebung (Windows, Defender-Scan der großen JS/Map-Dateien und von target/, Pfad mit „é“,
  IntelliJ-Shell mit 4 GB) oder an Recompiles, die der Log nicht zeigt, als am Linker selbst.
- Was im 340-s-Lauf die Zeit braucht, ist aus dem Log nicht zu sehen (nur das Ende ist sichtbar).
- „2 errors“: Ursache noch offen.

## Offene nächste Schritte
1. Lauf mit Änderung an einer Core-Datei hier nachstellen (Recompile-Kaskade messen).
2. Bei Andre: vollständigen Log des 340-s-Laufs, bzw. `deployAll` einmal mit
   `sbt -Dsbt.task.timings=true` oder per `last` die Fehler und Task-Zeiten ansehen.
3. Kandidaten: client- und worker-Link parallel (Heap 8 GB reicht hier), Defender-Ausnahme
   für das Repo / target, IntelliJ-sbt-Shell-Heap auf 8 GB, Source Maps im Deploy prüfen.

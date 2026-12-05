# Phreox – Technische Gesamtanalyse (Desktop, Web, Mobile)

> [!NOTE]
> Stand der Analyse: Ursprungsstand `Phreox/phreox@40d1667` — **Abarbeitungsstand aktualisiert:** Sämtliche behebbaren Kritisch-, Fehler- und Hygiene-Punkte über Desktop, Web und Mobile (Android) wurden umgesetzt und plattformübergreifend verifiziert.
>
> **Bewusst offen (Architektur-/Infrastruktur-Roadmap, erfordert externe Infrastruktur oder eigene Großprojekte):**
> - Kryptographische Binary-Signaturprüfung (Authenticode / `codesign` / Signaturschlüssel-Infrastruktur in CI; SHA-256-Checksummen werden ab sofort hart erzwungen).
> - Web E2EE-DMs (MLS in WASM), Browser-Voice/Calls und DOM-Canvas-Stream-Viewer (`phreox-browser-media` `codecs.js`/`events.js` gehärtet).
> - macOS Screen-/Audio-Streaming & VideoToolbox-Hardware-Decoding.
> - Android 1:1-/Gruppenanrufe (`/calls/*`), In-App-Videowiedergabe ohne GStreamer (System-Player via `ScratchFileProvider` + `ACTION_VIEW` jetzt aktiv) sowie ein eigenes iOS-Target.
> - Web Bearer-Token-Migration auf HttpOnly-Cookies (Server-Architekturänderung; CSP/HSTS/Permissions-Policy, Service-URL-Allowlist & `noopener,noreferrer` sind jetzt aktiv).

## Kurzüberblick der Varianten

| Variante | Tech-Stack | Reifegrad | Kritisch | Fehler | Hauptengpass |
| :--- | :--- | :--- | :---: | :---: | :--- |
| **Desktop** | `phreox-app` (Rust/Dioxus-Native/Blitz) + `phreox-backend` (Java 25 + Rust MLS FFI) | Hoch (Produktionsnah) | 7 | 15 | Windows Single-Instance, Updater-Signatur, native/FFM-Teardown-Races |
| **Web** | `phreox-web` (Rust/WASM) + `PageBridge` + `pterodactyl/web-server.mjs` | Basis / Vorschau | 5 | 10 | Fehlende Anhänge/Uploads, keine E2EE-DMs/Voice/Calls/Streams, `localStorage`-Token ohne CSP |
| **Mobile (Android)** | `phreox-android` (Rust `NativeActivity`/Blitz) + `phreox-chat` (MLS) + Java-Helfer | Mittel (Beta) | 8 | 12 | 30/s JNI-Local-Ref-Leak auf `android_main`, kein Sound-Output, keine SAF-Dateipicker, kein iOS-Target |

---

# 1. Desktop

## Kritisch

> [!CAUTION]
> Die folgenden Punkte können zu Prozess-Abstürzen, doppelten Instanzen mit DB-Konflikten, dauerhaftem E2EE-Ausfall oder Ausführung unverifizierter Binaries führen.

1. **Single-Instance-Lock & Deep-Link-Übergabe auf Windows komplett defekt**
   - `phreox-frontend/crates/phreox-platform/src/single_instance/mod.rs:80-88`, `phreox-frontend/crates/phreox-platform/src/platform.rs:702-710`
   - Unter Windows liefert `CreateNamedPipeW` mit `FILE_FLAG_FIRST_PIPE_INSTANCE` bei bereits laufender Instanz `ERROR_ACCESS_DENIED` (`PermissionDenied`), nicht `AddrInUse`. Zeile 82 bricht bei allem `!= AddrInUse` ab, ohne `hand_over()` aufzurufen; `platform.rs` fängt den Fehler ab und startet eine zweite Vollinstanz inkl. zweitem Java-Backend auf derselben SQLite-DB.
2. **Auto-Updater installiert Binaries ohne Signaturprüfung und bei fehlender Checksumme unverifiziert**
   - `phreox-frontend/crates/phreox-platform/src/updater/download.rs:189-204`, `phreox-frontend/crates/phreox-app/src/ui/startup_update.rs:111-113`, `phreox-frontend/crates/phreox-platform/src/updater/apply/linux.rs:34-62`, `phreox-frontend/crates/phreox-platform/src/updater/apply/windows.rs:26-35`, `phreox-frontend/crates/phreox-platform/src/updater/apply/macos.rs:10-40`
   - Fehlt `expected` SHA-256 (`None`), gibt `verify()` nur eine Warnung aus und liefert `Ok(())`. Keiner der Plattform-Applier prüft Authenticode, `codesign` oder eine kryptographische Signatur; gleichzeitig startet `startup_update.rs` Updates beim App-Start automatisch.
3. **`MlsClient` lässt natives Handle nach fehlgeschlagenem Persist/Reload auf `null` → dauerhafte `NullPointerException`**
   - `phreox-backend/src/main/java/talk/phreox/backend/mls/MlsClient.java:216-221`, `phreox-backend/src/main/java/talk/phreox/backend/mls/MlsClient.java:247-264`
   - Schlägt `store.save(...)` fehl, ruft `rebuildQuietly()` `release()` (`handle = null`) auf und fängt einen erneuten Fehler in `store.load()` ab. Da keine der öffentlichen Methoden `handle != null` prüft, werfen alle nachfolgenden E2EE-Aufrufe `NullPointerException` bis zum Backend-Neustart.
4. **Wayland Use-After-Free beim Beenden in `window/activation.rs`**
   - `phreox-frontend/crates/phreox-app/src/window/activation.rs:47-63`, `phreox-frontend/crates/phreox-app/src/app.rs:167`
   - `BINDING` (`thread_local!`) hält einen per `Backend::from_foreign_display` geliehenen `wl_display*`. `EventLoop` wird am Ende von `run_window()` gedroppt (`wl_display_disconnect`), der TLS-Destruktor läuft aber erst beim Thread-Exit danach gegen den freigegebenen Display-Pointer.
5. **Offene Pop-Out-Fenster werden in `ShellApp::leave()` vor `event_loop.exit()` nicht geschlossen**
   - `phreox-frontend/crates/phreox-app/src/shell/handler.rs:197-213`
   - `leave()` schließt nur das Hauptfenster (bei geschlossenem Tray-Fenster sogar gar keines) und ignoriert offene Stream-/Watch-Pop-Outs in `self.popouts`, wodurch eine GPU-Surface auf Wayland den Event-Loop überleben und crashen kann.
6. **SSE-Keep-Alive-Heartbeat im Java-Backend stirbt dauerhaft beim ersten Client-Fehler**
   - `phreox-backend/src/main/java/talk/phreox/backend/bridge/FrontendBridge.java:95`
   - `heartbeat.scheduleWithFixedDelay(...)` hat kein `try/catch`. Eine einzige `RuntimeException` eines getrennten `SseClient` beendet den `ScheduledExecutorService`-Task dauerhaft für alle aktiven und künftigen SSE-Streams.
7. **Data-Race auf `VoiceSession.closed` & nativer Libopus-Leak bei parallelem Teardown**
   - `phreox-backend/src/main/java/talk/phreox/backend/voice/VoiceSession.java:78`, `126-140`, `245-281`
   - `closed` ist nicht `volatile`; `receive()` (unsynchronisiert) kann gleichzeitig zu `close()`/`release()` laufen und nach `streams.clear()` noch neue `RemoteStream`-/native `OpusDecoderHandle`-Instanzen anlegen, die nie geschlossen werden.

## Fehler

1. **Sauberes `"shutdown"`-RPC an `phreox-presence` wird nie gesendet:** `phreox-frontend/crates/phreox-platform/src/presence/supervisor.rs:136-141` ruft `detach()` (setzt `stdin = None`) **vor** `link.notify("shutdown")` auf.
2. **`StreamSound` erholt sich nicht nach Verlust des Audiogeräts:** `phreox-frontend/crates/phreox-media/src/sound/player.rs:118-301` prüft `playing.output.lost()` nie (anders als `effects/worker.rs`); Kopfhörerwechsel/PipeWire-Restart schalten Stream-Ton dauerhaft stumm.
3. **`StreamEngine` Watch-Race & `RejectedExecutionException` beim Shutdown:** `phreox-backend/src/main/java/talk/phreox/backend/stream/StreamEngine.java:87-93` überschreibt bei parallelen `watch()`-Calls den ersten `IncomingStream` ohne `stop()`; `onServiceEvent()` fängt nach `close()` kein `RejectedExecutionException`.
4. **`FrameSocket.Forward` unsynchronisierte Cross-Thread-Writes & Backlog-Stall:** `phreox-backend/src/main/java/talk/phreox/backend/stream/api/FrameSocket.java:52-61` mischt blockierendes `context.send` mit asynchronem `sendBinary` über Video-/Audio-Threads; ein synchroner Fehler leakt `pending`-Bytes bis zum dauerhaften Video-Freeze; `subscribe()` vor `subscriptions.put()` leakt Listener bei sofortigem `onClose`.
5. **`ServiceEventStream` ohne Header-Timeout vor Watchdog-Start:** `phreox-backend/src/main/java/talk/phreox/backend/service/ServiceEventStream.java:123-144` blockiert endlos ohne Failover, wenn ein Knoten TCP/TLS akzeptiert und keine HTTP-Header sendet.
6. **`SettingsSync` verwirft gesamten Dirty-Batch bei einem einzelnen HTTP 400:** `phreox-backend/src/main/java/talk/phreox/backend/settings/SettingsSync.java:150-160` setzt `dirty = false` für alle Einträge des Batches.
7. **`VoiceEngine.joinChannel()` meldet `CONNECTED` vor Verbindungsaufbau & NPE nach `close()`:** `phreox-backend/src/main/java/talk/phreox/backend/voice/VoiceEngine.java:109-152` ruft `open()` vor `link.connect()` auf; `open()` prüft `closed` nicht (`devices == null`).
8. **GPU-only-Build verliert Wayland-Eckenradius:** `phreox-frontend/crates/phreox-app/src/window/geometry.rs:173-186` schachtelt `#[cfg(feature = "gpu-renderer")]` fälschlich in `#[cfg(feature = "cpu-renderer")]`.
9. **VDOM-Panic-Recovery greift nicht bei `ResourceLoad`/`ResumeReady`:** `phreox-frontend/vendor/dioxus-native/src/dioxus_application.rs:107-115` setzt `active_window` nur für `Poll` und `CreateHeadElement`.
10. **Linux Late-Panel-Tray verpasst `StatusNotifierHostRegistered`:** `phreox-frontend/crates/phreox-platform/src/tray/host.rs:43-61` wartet nur auf `NameOwnerChanged` des Watchers, nicht auf nachträgliche Panel-Registrierung.
11. **Wayland `wl-copy` Zombie-Prozess bei Write-Fehler & blockierendes `write_all` ohne Timeout:** `phreox-frontend/crates/phreox-platform/src/shell/clipboard_linux.rs:82-113`.
12. **800-ms-Kill-Timer in `AppWindow::exit()` kann Cleanup abbrechen:** `phreox-frontend/crates/phreox-app/src/window/control.rs:237-253` ruft nach 800 ms hart `std::process::exit(0)` auf, auch wenn Storage-Flush/Runtime-Shutdown noch laufen.
13. **`restart_for_update()` lässt App bei `finish(plan)`-Fehler im toten Zustand stehen:** `phreox-frontend/crates/phreox-platform/src/platform.rs:549-566` fährt Backend, Tray und Services irreversibel herunter, bevor `finish(plan)` fehlschlagen kann.
14. **Klingelton-Sturm nach System-Suspend in `EffectsPlayer`:** `phreox-frontend/crates/phreox-media/src/effects/worker.rs:158-172` addiert fix 3 s auf `next_at` und holt verpasste Ringe im 5-ms-Takt gleichzeitig nach (starkes Clipping).
15. **Mehrfacher Prozess-globaler GLib-Init in `FilePlayer::open()`:** `phreox-frontend/crates/phreox-media/src/file_player/playbin.rs:45-46` ruft `set_application_name`/`set_prgname` bei jedem Öffnen statt einmalig (`Once`) auf.

## Auffälligkeiten

- **Corner-Radius-Leaks & unnötiger Per-Frame-Aufwand in `softbuffer`/`dioxus-native`:** `phreox-frontend/vendor/softbuffer/src/corners.rs:25-54` und `phreox-frontend/vendor/dioxus-native/src/hybrid.rs:46-59` räumen geschlossene Fenster-IDs nie auf; Wayland-CPU scannt pro Frame jeden Pixel auch bei `radius == 0`; `HybridRenderer` allokiert pro Frame eine neue `Scene` und pusht auch bei `radius == 0` einen Full-Window-Clip-Layer; X11 fordert `CompositeAlphaMode::Transparent` an und scheitert ohne SHAPE-Extension bei jedem Frame.
- **Wayland-Clipboard blockiert Main-UI-Thread synchron:** `phreox-frontend/crates/phreox-platform/src/shell/clipboard_linux.rs:129-136` spawnt beim Einfügen zwei `wl-paste`-Subprozesse mit 5-ms-Busy-Wait und bis zu 3 s Blockierzeit auf dem Event-Loop-Thread.
- **Plattform-Ungleichheiten (Linux / Windows / macOS):**
  - macOS: Screen-/Audio-Streaming deaktiviert (`phreox-backend/src/main/java/talk/phreox/backend/stream/StreamEngine.java:98-100`), kein VideoToolbox-HW-Decoding (`phreox-frontend/crates/phreox-media/src/video/decoders/gstreamer.rs:24-25`), Tray-Main-Thread-Prüfung per Thread-Name (`"main"`) statt `pthread_main_np()` (`phreox-frontend/crates/phreox-platform/src/tray/mod.rs:69-72`), fehlendes Parent-Death-Signal für Child-Prozesse, In-Place-App-Ersetzung in `/Applications` schlägt für Nicht-Admins fehl.
  - Windows: Notifications ignorieren `notification.silent` und rufen WinRT synchron auf Tokio-Workern auf (`phreox-frontend/crates/phreox-platform/src/notify/windows.rs:25`); Taskbar-Overlay erzeugt bei jedem Badge-Wechsel COM-Instanz + DIB + `HICON` neu (`phreox-frontend/crates/phreox-platform/src/window/taskbar_windows.rs:71-126`).
- **Dauerhafte Hintergrund-Wakeups:** Idle-Watcher fragt bei aktiver Nutzung 4×/s D-Bus/X11 ab (`phreox-frontend/crates/phreox-platform/src/idle/watch.rs:121-135`); `phreox-watchdog` weckt auch den im Tray schlafenden Event-Loop alle 3 s (`phreox-frontend/crates/phreox-app/src/window/watchdog.rs:16-45`); animierte GIFs erzwingen volle 60/120 FPS statt nächster Frame-Deadline (`phreox-frontend/vendor/blitz-dom/src/animation.rs:205-256`).
- **Security-Hygiene im lokalen Backend:** `PHREOX_LOCAL_KEY` und `PHREOX_BRIDGE_TOKEN` laufen über Environment-Variablen (`phreox-frontend/crates/phreox-platform/src/backend/launch.rs:105-123`); `DEFAULT_ORIGINS = "http://localhost:5173"` bleibt auch in gepackten Builds aktiv (`phreox-backend/src/main/java/talk/phreox/backend/bridge/BridgeConfig.java:24`); `?token=` wird auf allen HTTP-Routen akzeptiert statt nur auf WebSockets (`phreox-backend/src/main/java/talk/phreox/backend/bridge/BridgeGuard.java:48-50`).
- **Grobe Locks & pauschales 5-s-Timeout im Backend:** `ChatSync.sync()` und `SettingsSync.sync()` halten `synchronized`-Locks über Netzwerk-I/O; `ServiceClient` nutzt 5 s Timeout auch für 800-KB-Base64-File-Chunks (`phreox-backend/src/main/java/talk/phreox/backend/service/ServiceClient.java:27`).
- **PulseAudio-Blocking ohne Timeouts & `thread.join()` auf Tokio-Worker:** `phreox-frontend/crates/phreox-media/src/sound/pulse.rs:31-62`, `phreox-frontend/crates/phreox-app/src/session/mod.rs:220`.
- **Toter Code:** `AppWindow::hide()` (`phreox-frontend/crates/phreox-app/src/window/apply.rs:104-116`) und `kwin-hide.js` werden seit dem echten Close-to-Tray nicht mehr genutzt; `SessionPersistenceTest` schlägt wegen fehlendem Registrierungstoken fehl (Altlast aus Einführung von Registrierungstokens).

## Anmerkungen

- **Starke Architektur-Basis:** Saubere Trennung von `phreox-app`, `phreox-platform`, `phreox-media` und `phreox-backend`; solide FFI-Sicherheit in `phreox-mls` (`catch_unwind`, `zeroize`), dokumentierte Lock-Reihenfolge in `MlsChannel`, sauberes AES-256-GCM mit AAD in `LocalCrypto`, Constant-Time-Token-Vergleich in `BridgeGuard`, `0o700`-Updater-Tempdirs sowie praxiserprobte JVM-Flags (`ZGC`, `-Xmx256m`, `MALLOC_ARENA_MAX=2`).
- **Kleine Wartungspunkte:** `bigBodies`-Semaphore in `FrontendBridge.java:110-130` auch bei abgebrochenen Uploads/Early-Skips absichern; doppelte `ObjectMapper` durch `SharedJson.MAPPER` ersetzen; unbegrenzte IPC-`read_line`-Aufrufe in `single_instance` & `phreox-remote` mit `.take(...)` kappen; `SessionVault.load()` sollte bei transienten Fehlern nicht sofort `clear()` (Logout) ausführen.

---

# 2. Web

## Kritisch

> [!CAUTION]
> Im Web fehlen zentrale Sicherheitsheader bei Klartext-Tokens im `localStorage`, und Kernfunktionen (Dateien, E2EE-DMs, Voice, Calls, Streams) sind derzeit nicht funktionsfähig.

1. **Bearer-Session-Token im Klartext in `localStorage`, fehlender CSP & unvalidierte Service-Umleitung**
   - `phreox-frontend/crates/phreox-web/src/bridge.rs:26`, `phreox-frontend/crates/phreox-web/src/desktop.rs:17-23`, `pterodactyl/web-server.mjs:138-182`
   - `"web.session"` speichert das komplette Bearer-Token ungeschützt in `localStorage`; `"phreox.web.service"` wird ungeprüft gelesen (ermöglicht Token-Exfiltration durch Umleitung). `web-server.mjs` setzt weder `Content-Security-Policy` noch `Strict-Transport-Security` noch `Permissions-Policy` — auf `/svc/*`-Proxy-Antworten fehlen sogar `nosniff` und `X-Frame-Options`.
2. **Sämtliche Dateianhänge (Anzeige, Download & Upload) komplett defekt**
   - `phreox-frontend/crates/phreox-ui/src/chat/files/attachment.rs:68-80`, `phreox-frontend/crates/phreox-platform/src/web/shell.rs:138-183`, `phreox-frontend/crates/phreox-ui/src/chat/composer/attach/drop.rs:23`
   - Chat-Anhänge werden im Web zwar geladen (Bilder `<= 15 MB` sogar automatisch beim Mount!), scheitern danach aber immer an `scratch::folder()`/`scratch::write()` (`ErrorKind::Unsupported`). Alle `Dialogs::pick_*`/`save_file` und `NoHost::pick_image()` sind Stubs; Drag-and-Drop hängt an winit-Events und öffnet im Browser stattdessen die Datei im Tab.
3. **E2EE-DMs/Gruppen-Chats, Voice, Anrufe und Streams komplett nicht verfügbar (501-Stubs)**
   - `phreox-frontend/crates/phreox-web/src/bridge.rs:429-437`, `phreox-frontend/crates/phreox-media/src/viewer/web.rs:25-42`
   - Alle DM-/Gruppen-Nachrichten, `/calls*` und `/voice*` antworten mit `501`. `StreamViewer::connect()` liefert sofort `NoApi`, obwohl `phreox-browser-media` (`player.rs`, `codecs.js`, `crypto.js`) bereits WebCodecs/WebAudio & E2EE-Entschlüsselung mitbringt, aber nicht verdrahtet ist.
4. **Reverse Tabnabbing in `open_external()` & möglicher WASM-Trap in `Clipboard::set_text()`**
   - `phreox-frontend/crates/phreox-platform/src/web/shell.rs:23-35`, `101-107`
   - `window.open(url, "_blank")` fehlt `"noopener,noreferrer"` (`window.opener` bleibt offen). `navigator.clipboard.write_text` wirft in unsicheren HTTP-Kontexten eine ungefangene JS-Exception/WASM-Panic.
5. **Restriktive CORS-Konfiguration blockiert direkten Service-Zugriff (`phreox.web.service`) & Dev/Subdomain-Deployments**
   - `phreox-server-common/src/main/java/talk/phreox/common/http/ServerHttp.java:24-53`, `phreox-service/src/main/java/talk/phreox/service/ServiceRuntime.java:455`
   - `ServiceRuntime` übergibt kein `extraOrigins`, sodass nur exakt 4 Origins (`http://localhost`, `https://localhost`, `capacitor://localhost`, `https://phreox.talk` — ohne Ports/Subdomains) erlaubt sind.

## Fehler

1. **`POST /dms` & `POST /groups` in `PageBridge` defekt:** `phreox-frontend/crates/phreox-web/src/bridge.rs:415-416` matcht alle Methoden auf `kind_of()` (liefert ein Array statt `ConversationView`) → Deserialisierungsfehler beim Erstellen neuer DMs/Gruppen.
2. **Fehlende Local-API-Routen fallen mit 404 durch an `phreox-service`:** `PUT /groups/{id}/meta`, `POST/DELETE /groups/{id}/members*`, alle `/stream/*`, `PUT /connections/service/preferred` sowie `/conversations/*/encryption` und `/safety-number` (`phreox-frontend/crates/phreox-web/src/bridge.rs:438-449`).
3. **SSE/`EventHub` bleibt dauerhaft auf `Connecting`, kein Reconnect-Resync & 401-Endlosschleife:** `phreox-frontend/crates/phreox-client/src/events/socket_web.rs:13-21` setzt nie `Connection::Connected` und leakt Listener; `ready`-Events werden nicht als `frontend.connected` übersetzt; `events.js` pollt bei 401 endlos weiter; `/sync/status` prüft kein `valid_session()`.
4. **`window_focused` bleibt im Web immer `true`:** `phreox-frontend/crates/phreox-ui/src/app.rs:25-35`, `phreox-frontend/crates/phreox-ui/src/runtime/window_events.rs:7-16` haben keinen Browser-`visibilitychange`/`focus`/`blur`-Listener → Unread-/Favicon-Badges, Desktop-Notifications, Fokus-Minuten und „Bei Fokus“-Animationen reagieren nie auf Tab-Wechsel.
5. **Alle `host.copy_text()`-Buttons wirkungslos:** `phreox-web` stellt kein `Arc<dyn AppHost>` bereit (`phreox-frontend/crates/phreox-web/src/desktop.rs:93-116`), weshalb IDs, Bot-Tokens, Invites und Fehlerdetails nicht kopierbar sind.
6. **Externe `<a>`-Links navigieren aus dem Phreox-Tab weg:** `phreox-frontend/crates/phreox-ui/src/markdown/render.rs:178-181`, `phreox-frontend/crates/phreox-ui/src/profile/links.rs:26-45`, `phreox-frontend/crates/phreox-ui/src/spaces/lobby/body.rs:241` fehlen `target="_blank" rel="noopener noreferrer"`.
7. **`SecretInput` (Passwortfelder) bricht Passwortmanager & verfälscht Edits mitten im Text:** `phreox-frontend/crates/phreox-ui/src/widgets/form/secret.rs:35-57` nutzt `type="text" autocomplete="off"` und Blitz-`NodeHandle`-Downcasts; Löschen mitten im Passwort entfernt im Web stattdessen das letzte Zeichen.
8. **Blitz-`NodeHandle`-Downcasts brechen UI-Features still im Web:** UI-Zoom (`phreox-frontend/crates/phreox-ui/src/runtime/zoom.rs:9-30`), Dropdown-Tastatursteuerung (`phreox-frontend/crates/phreox-ui/src/widgets/form/select.rs:217-224`), Composer-Caret/Fokus/Auto-Grow (`phreox-frontend/crates/phreox-ui/src/chat/composer/focus.rs:28-55`, `phreox-frontend/crates/phreox-ui/src/chat/composer/rows.rs:78-96`) und `GameLogo`-Fallback (`phreox-frontend/crates/phreox-ui/src/widgets/game_logo.rs:30-53`).
9. **Kein Browser-URL-/History-Sync:** `phreox-frontend/crates/phreox-ui/src/runtime/router.rs:14-66` startet immer bei `Route::Friends` und nutzt weder `history.pushState` noch `popstate`; Deep-Links, Zurück-Button und Auto-Reloads (`freshness.rs`) verlieren den aktuellen Ort.
10. **iOS-Safari-Tastaturhöhe kollidiert mit `h-dvh`:** `phreox-frontend/crates/phreox-web/index.html:91-108` verkleinert `#main` auf `visualViewport.height`, aber `#phreox-root` und `Layout` erzwingen `h-dvh` (`100dvh`), wodurch der untere Bereich inkl. Chatbox bei iOS-Safari abgeschnitten werden kann.

## Auffälligkeiten

- **Fehlende Web-Features & stumme Watcher:** Geräte-Vertrauen/Entfernen liefert `501`; Sound-Effekte (`phreox-frontend/crates/phreox-media/src/web/effects.rs:6-23`) und Browser-Notifications sind nicht angebunden (obwohl `watchers/effects.rs` 3 Tasks spawnt); TOTP-Authenticator-Button bleibt sichtbar trotz `Unsupported`; kein Clipboard-Image-Paste; `navigator.setAppBadge` ohne Web-App-Manifest/Service-Worker; toter Code in `phreox-web/src/endpoint.rs`.
- **Polling & Netzwerk-Overhead:** `viewport.rs:138-145` erzwingt alle 400 ms einen Layout-Reflow per `get_client_rect()`; `freshness.rs` ruft alle 60 s `/version` ab und führt bei neuer Version ohne Rückfrage `window.location.reload()` aus; fehlendes HTTP-Request-Timeout auf `wasm32`; neuer `reqwest::Client` pro Bridge-Request; `web-server.mjs` setzt kein `X-Forwarded-For` und erlaubt beliebige Pfade unter `/svc/*`.
- **Fragile `index.html`-DOM-Patches:** Globaler `Element.prototype.setAttribute`/`setProperty`-Monkey-Patch (`phreox-frontend/crates/phreox-web/index.html:20-42`) für Dioxus-alpha-3; `[data-press-through]`-Hack reagiert nur auf Maus-Events (kein Touch); festes `<html lang="de">`; fehlender `AudioDecoder`-Feature-Check in `codecs.js:66`.

## Anmerkungen

- **Stärken:** Einheitlicher Shared-Core über `LocalApi` (`browser://local`), saubere URL-/Markdown-/Style-Sanitization (kein `javascript:`-XSS), robustes Cluster-Failover in `web-server.mjs` & `ServiceMesh`, gute Vorarbeit in `phreox-browser-media` (WebCodecs/WebAudio + Java-kompatibles E2EE-Stream-Crypto) sowie Path-Traversal-Schutz und `SHA256SUMS`-Prüfung im Pterodactyl-Deployment.
- **Architektur-Tipp:** `dioxus-native` im `wasm32`-Build macht Blitz-spezifische `NodeHandle`-Downcasts kompilierbar, sodass sie erst zur Laufzeit still scheitern. Ein explizites Plattform-Trait (für Fokus, Caret, Zoom, File-Picker, Clipboard) schließt diese ganze Fehlerklasse zur Compile-Zeit aus.

---

# 3. Mobile (Android)

## Kritisch

> [!CAUTION]
> Auf Android besteht ein aktives JNI-Local-Reference-Leak mit 30 Leaks/Sekunde auf dem UI-Thread sowie mehrere Hardware-/Keystore-/TLS- und Datenschutz-Risiken.

1. **Permanentes JNI-Local-Reference-Leak auf `android_main` (~30 Leaks/Sekunde → ART-Abort/Crash)**
   - `phreox-frontend/crates/phreox-ui/src/app.rs:238-252`, `phreox-frontend/crates/phreox-platform/src/android/shell.rs:30-77`
   - `android_main` ist dauerhaft an die JVM gebunden. `use_safe_insets()` pollt alle 33 ms `safeInsets()` via `activity()` (`attach_current_thread` liefert einen verschachtelten Guard **ohne** `with_local_frame` und ohne `delete_local_ref` auf das zurückgegebene `JString`). Auch im Hintergrund leaken ~1.800 lokale JNI-Referenzen/Minute (~108.000/h) bis zum ART-`local reference table overflow`.
2. **Irreversibles Keystore-Bricking bei `KeyPermanentlyInvalidatedException`**
   - `phreox-frontend/android/app/src/main/java/talk/phreox/rust/LocalKeys.java:165-186`
   - Nach `KeyPermanentlyInvalidatedException` wird zwar `moveAside(file)` ausgeführt, aber der invalidierte Keystore-Alias weder gelöscht noch `wrapping = null` gesetzt. Der anschließende `create`-Pfad initialisiert `Cipher.ENCRYPT_MODE` mit demselben kaputten Key → Session, Geräte-Seed und MLS-Speicherung bleiben dauerhaft blockiert.
3. **Race Condition beim Stoppen von Kamera-Streams leakt Kamera-Hardware, MediaCodec & EGL-Thread**
   - `phreox-frontend/crates/phreox-android/src/stream/outgoing.rs:238-271`, `434-468`
   - Wird `stop()` während `self.core.identity().await` (Zeile 253) aufgerufen, startet Zeile 261 trotzdem `camera::start()`; der anschließende `stream.stop()`-Aufruf kehrt wegen `self.stopped.swap(true) == true` sofort zurück, ohne `camera::stop()` auszuführen → Kamera + Encoder laufen weiter.
4. **Logout und 401-Session-Ablauf stoppen aktive Voice-Sessions (Mikrofon/Foreground-Service) nicht**
   - `phreox-frontend/crates/phreox-android/src/bridge.rs:390-396`, `551-560`
   - Bei Logout wird nur `self.streams.stop_all()`, nicht `self.voice` gestoppt; bei 401 weder Voice noch Streams. Mikrofon (`VoiceAudio`), `VoiceService` (WakeLock/WifiLock) und Voice-WebSocket laufen nach Abmeldung weiter.
5. **Custom-`phreox-storage` HTTPS-Client nutzt kein `webpki-roots` → TLS-Fehler auf Android**
   - `phreox-frontend/crates/phreox-client/src/files/storage.rs:47-70`, `phreox-frontend/crates/phreox-platform/src/android/tls.rs:1-11`
   - Während `phreox-android`, `updates.rs` und `phreox-ui/src/net` wegen Androids OCSP-Verifier `phreox_platform::tls::configure(...)` nutzen, umgeht `storage.rs` das und schlägt auf betroffenen Android-15/16-Geräten im TLS-Handshake fehl.
6. **Entschlüsselte E2EE-Anhänge verbleiben dauerhaft im permanenten App-Datenordner (`/files`)**
   - `phreox-frontend/crates/phreox-android/src/android.rs:83-89`, `phreox-frontend/crates/phreox-ui/src/chat/files/attachment.rs:57-66`
   - `TMPDIR` zeigt auf `internal_data_path()` (`/files`) statt `cacheDir`, und es gibt keinen Startup-Cleanup. Nach App-Kill/Crash bleiben entschlüsselte E2EE-Dateien dauerhaft liegen.
7. **`VoiceAudio` leakt native Android-Audio-Effekte (`AcousticEchoCanceler`, `NoiseSuppressor`)**
   - `phreox-frontend/android/app/src/main/java/talk/phreox/rust/VoiceAudio.java:150-163`
   - Beide Effekte werden pro Voice-Beitritt angelegt und niemals via `.release()` freigegeben → AudioFlinger-Handle-Leak bei wiederholten Kanalwechseln.
8. **`ACTIVITY`-Rohzeiger wird beim Ende von `android_main` nie geleert (Use-After-Free-Risiko)**
   - `phreox-frontend/crates/phreox-platform/src/android/shell.rs:13-53`, `phreox-frontend/crates/phreox-android/src/android.rs:91`
   - Nach Rückkehr aus `event_loop.run_app(...)` gibt `android-activity` die JNI-Global-Ref frei, während `static ACTIVITY` den Pointer behält.

## Fehler

1. **Alle Sound-Effekte auf Android stumm (`Outbound::Sound(_) => {}`):** `phreox-frontend/crates/phreox-android/src/android.rs:469` verwirft sämtliche Sound-Cues (Nachrichten, Erwähnungen, Voice, Vorschau-Buttons), obwohl `phreox-media` bereits eingebunden ist.
2. **Datei-Upload, Download, Medienwiedergabe & Bildauswahl sind funktionslose Stubs:** `phreox-frontend/crates/phreox-platform/src/android/shell.rs:130-134` und `318-351` haben kein Android SAF (`ACTION_OPEN_DOCUMENT`/`ACTION_CREATE_DOCUMENT`); `open_path()` liefert immer Fehler; ohne `gstreamer-decode` lassen sich Audio-/Video-Anhänge nicht abspielen.
3. **Fehlende/unvollständige Routen in `phreox-android/src/bridge.rs`:**
   - `PUT /groups/{id}/meta` fehlt (404 am Remote-Service); `POST /groups` verwirft Name & Icon.
   - `GET /conversations/{id}/safety-number` liefert hartcodiert `409` (Sicherheitsnummern nicht prüfbar).
   - 1:1-/Gruppenanrufe (`/calls/*`) liefern `501`/`404`.
   - Einstellungen (`GET/PUT /settings`) synchronisieren nicht mit dem Server.
4. **Systemsprache auf Android fällt immer auf Englisch zurück:** `phreox-frontend/crates/phreox-platform/src/android/config.rs:1-7` liest `LANG` (auf Android nicht gesetzt) statt `Locale.getDefault()`, während `VoiceService.java` Deutsch erkennt (gemischte UI-Sprache).
5. **Voice-Einstellungen nicht persistent & Audio-Processing-Schalter wirkungslos:** `phreox-frontend/crates/phreox-android/src/voice.rs:347-427` speichert Einstellungen nur im RAM und ignoriert `noiseSuppression`, `echoCancellation`, `autoGain`, `equalizeVolume`, `latencyMode`.
6. **`voiceUpdateNotification()` nutzt `startService()` statt Foreground/NotificationManager-Update:** `phreox-frontend/android/app/src/main/java/talk/phreox/rust/MainActivity.java:158-174` schlägt auf Android 12+ (`targetSdk 36`) im Hintergrund mit `BackgroundServiceStartNotAllowedException` fehl.
7. **SSE-Heartbeat-Timeout meldet `Ok(())` und wechselt defekten Cluster-Knoten nicht:** `phreox-frontend/crates/phreox-android/src/bridge.rs:1432-1471` verbindet sich im 1-s-Takt immer wieder mit demselben hängenden Knoten.
8. **Races & Idle-Disconnects in Voice/Streams:** `voice.rs:645` (`loopback` räumt `ACTIVE` bei Fehler nicht auf), `outgoing.rs:559-578` (`change_camera` überschreibt `stop()` zurück auf `LIVE`), `incoming.rs:208-235` (`watch` leakt `Downlink` bei parallelem `stop()`), sowie fehlendes WebSocket-Pong-Flushing bei stillem `SplitSink` (`voice.rs:592-618`, `stream/link.rs:91-157`).
9. **APK-Updater meldet `startActivity`-Fehler nicht, hat keinen Download-Timeout & optionale SHA-256-Prüfung:** `phreox-frontend/android/app/src/main/java/talk/phreox/rust/MainActivity.java:321-342`, `phreox-frontend/crates/phreox-android/src/updates.rs:315-333`.
10. **Clipboard-JNI ohne Null-Check & ohne Main-Looper:** `phreox-frontend/android/app/src/main/java/talk/phreox/rust/MainActivity.java:92-103` kann auf API 26–28 von Nicht-Looper-Threads mit `RuntimeException` crashen.
11. **Touch-Kontextmenüs in >10 UI-Bereichen nicht erreichbar:** Nur 4 Komponenten nutzen `use_long_press()`; Space-Tiles, Ordner, Kanäle, DM-Liste, Freunde, Dateianhänge und Editor-Menü hören nur auf `oncontextmenu`.
12. **`Popover`-Backdrop feuert doppelt (`onpointerdown` + `onmousedown`), `Modal` fehlt `onpointerdown`:** `phreox-frontend/crates/phreox-ui/src/widgets/overlay/popover.rs:200-207`, `phreox-frontend/crates/phreox-ui/src/widgets/overlay/modal.rs:38-56`.

## Auffälligkeiten

- **Akku- & CPU-Overhead im Leerlauf/Hintergrund:** 33-ms-Inset-Polling inkl. Java-`String`-Allokation & Inline-`<style>`-Re-Parse pro Tastatur-Animationsframe (`phreox-frontend/crates/phreox-ui/src/app.rs:122-155`); 1-s-Stream-Stats-Loop läuft immer (`phreox-frontend/crates/phreox-android/src/stream/mod.rs:534-552`); 60-s-`social.changed`-Tick auch im Hintergrund; jeder `with_activity`-Aufruf von Tokio-Threads führt `AttachCurrentThread` + `DetachCurrentThread` aus.
- **Blockierende JNI-Keystore- & SQLite-I/O auf Tokio-Workern (ohne WAL-Modus):** `ChatStore::open` (`phreox-frontend/crates/phreox-chat/src/store.rs:279-307`) setzt kein `PRAGMA journal_mode=WAL;`; `store_session` ruft synchrones Keystore-JNI unter gehaltenem `self.session.lock().await` auf (`phreox-frontend/crates/phreox-android/src/bridge.rs:401-408`).
- **Fehlende Android-Zurück-Geste & Konflikt mit linken Rand-Swipes:** Kein `OnBackInvokedCallback`/`setSystemGestureExclusionRects` in `MainActivity.java`; `DRAWER_EDGE_PX = 56.0` (`phreox-frontend/crates/phreox-ui/src/shell/layout.rs:19`) und `coords.x <= 36.0` (`phreox-frontend/crates/phreox-ui/src/settings/dialog.rs:220-238`) kollidieren mit Androids System-Back-Geste; Back schließt keine Dialoge, sondern verlässt die App.
- **Mobile-UX-Lücken:** Plain-Enter sendet im Composer sofort (kein Zeilenumbruch am Softkeyboard ohne Shift); keine E2EE-TOFU-Identity-Pins auf Android (`phreox-frontend/crates/phreox-chat/src/sync.rs:20-21`); automatisches Update beim Start installiert ohne Nachfrage (`updates.rs:179-215`); `POST_NOTIFICATIONS`-Prompt bei jedem Kaltstart; kein `onStop`/`onDestroy`-Kamera-Cleanup in `MainActivity`; `minifyEnabled false` im Release-Build; hohe Thread-Stacks (8 MiB `android_main` + 4 MiB pro Tokio-Worker).

## Anmerkungen

- **Stärken:** Transaktionale MLS-E2EE-Pipeline in `phreox-chat` mit automatischem Rollback, Hardware-/StrongBox-Keystore-Envelope-Encryption (`allowBackup="false"`, `getNoBackupFilesDir()`), sauberes `127.0.0.1`-Token-Locking der lokalen Axum-Bridge, `network_security_config.xml` ohne Cleartext nach außen, Android-spezifische GPU-Optimierungen (`Opaque` + `AaConfig::Area`, reduzierte Partikel/Chat-Fenster) sowie Android-15+-konformes 16-KiB-Page-Alignment (`zipalign -c -P 16 4`).
- **Plattform-Rahmen & iOS-Status:** `NativeActivity` ohne AndroidX hält die APK schlank, erschwert aber SAF-File-Picker, Predictive Back und MediaSession-Integration. `android/README.md` ist veraltet (nennt bereits fertige Features noch als fehlend). **Ein iOS-Target existiert im Rust-Frontend aktuell nicht** (nur Altcode der früheren Capacitor-App unter `phreox-app/ios/`).

---

# Priorisierte Top-Sofortmaßnahmen

> [!IMPORTANT]
> Wenn zuerst die kritischsten Risiken mit dem höchsten Nutzen behoben werden sollen, empfiehlt sich folgende Reihenfolge:

1. **Android JNI-Local-Frame-Fix (`shell.rs`) + `LocalKeys.java` Keystore-Recovery + Voice-Stop bei Logout/401:** Verhindert ART-Crashes nach längerer Laufzeit, Keystore-Bricking und laufendes Mikrofon nach Logout.
2. **Desktop Windows Single-Instance (`PermissionDenied` behandeln), `FrontendBridge`-Heartbeat `try/catch`, `MlsClient` Null-Guard & `VoiceSession.closed` `volatile`:** Schließt die größten Stabilitäts- und Datenverlust-Risiken am Desktop.
3. **Updater-Integrität (Desktop + Android):** Fehlende SHA-256-Checksummen hart ablehnen statt durchwinken; Download-Timeout auf Android ergänzen.
4. **Android Sound-Ausgabe (`EffectsPlayer` in `android.rs:469`) & `webpki-roots` für `phreox-storage`:** Aktiviert Benachrichtigungstöne auf Android und behebt Custom-Storage-TLS.
5. **Web-Basis-Härtung:** CSP/Security-Header in `web-server.mjs`, `noopener,noreferrer` in `open_external`, Fix für `POST /dms` & `POST /groups`, `window_focused`-Sync über `visibilitychange`, sowie `AppHost`-Bridge für Kopieren/Datei-Dialoge.

# Sidus Control, prima tappa: piano di lavoro

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** un pannello self-hosted che mostra stato e storico di più server Linux e dei loro container, installabile da chiunque.

**Architecture:** un'app Spring Boot serve anche la SPA React e tiene i dati in PostgreSQL. Ogni 60 secondi si collega via SSH a
ogni server e lancia `status`, l'unica operazione che lo script installato sul server accetta. Lo script si installa a mano,
scaricandolo da GitHub.

**Tech Stack:** Java 25, Spring Boot 4.2, Maven, PostgreSQL 17, Flyway, Spring Session JDBC, Testcontainers; React 19, TypeScript,
Vite, TanStack Query, React Router, react-i18next, Recharts, qrcode.react, Vitest; Bash e `jq` sui server.

**Spec:** [`docs/superpowers/specs/2026-12-29-prima-tappa-server-design.md`](../specs/2026-12-29-prima-tappa-server-design.md)

## Global Constraints

- Il repo è **pubblico**: nessun nome, indirizzo, dominio o percorso di un'installazione reale; nessun riferimento a documenti privati.
- Codice, commit, commenti e guide in **inglese**; interfaccia in **inglese e italiano**, nessun testo fisso nei componenti.
- Mai nel database, nei log, nelle risposte o nell'output dello script: password, `.env`, variabili d'ambiente dei container.
- Il pannello non riceve mai permessi di amministratore e non può aggiornare lo script sui server.
- Server: Linux con systemd, OpenSSH ≥ 8.2, `sudo`, `bash`, `curl`, `jq`. Provati: Debian 12 e 13, Ubuntu 22.04 e 24.04. amd64 e arm64.
- L'installatore non installa pacchetti e non deve mai togliere l'accesso SSH ad altri utenti.
- Package Java `io.github.sidussoftware.siduscontrol`, un package per funzione; controller → service → repository; DTO `record`.
- API sotto `/api/v1`, errori Problem Details con una proprietà `code` in `UPPER_SNAKE`, che l'interfaccia traduce. `401` senza redirect.
- Tabelle al plurale in `snake_case`, `id uuid` v7 generato dall'app, `timestamptz` in UTC, `created_at`/`updated_at`, solo migrazioni
  Flyway `VAAAA_MM_GG_HHMM__descrizione.sql`, `ddl-auto: validate`.
- Test con PostgreSQL vero (Testcontainers), mai H2. Spotless con google-java-format. `./mvnw verify` e, in `frontend/`,
  `npm run lint && npm run typecheck && npm test && npm run build` verdi prima di ogni commit che li riguarda.
- WCAG 2.2 AA; lo stato non è mai indicato solo dal colore.
- Conventional Commits. Un ramo e una PR per ogni gruppo (A–F); PR, merge e versioni solo quando l'utente lo chiede.

## Review Focus

1. **Riga di configurazione incollata male** (a capo o spazi aggiunti dal terminale): spazi ai bordi accettati, tutto il resto
   rifiutato con il nome del campo sbagliato e senza aver toccato il server → Task 2.
2. **Immagine senza versione** (`nginx`, `nginx@sha256:…`, registro con porta `reg:5000/app`): la colonna Versione non mostra mai un
   pezzo sbagliato → Task 9.
3. **Pannello spento per ore:** alla ripartenza c'è un vuoto nel grafico, non una media di tutto il periodo → Task 9.
4. **Proxy che nasconde il vero IP:** i tentativi di un estraneo bloccano anche il proprietario; il messaggio dice quanto manca e non
   "password sbagliata" → Task 7.
5. **Stesso server aggiunto due volte** (stesso indirizzo e porta, o stesso nome): errore chiaro sul campo, non un doppione → Task 8.

## Cosa serve dall'utente

| Quando | Cosa |
|---|---|
| Prima del Task 1 | Il via libera a creare `main` dal documento attuale e a impostarlo come ramo principale |
| Dopo il Task 1 | Regole di protezione di `main` (controllo richiesto: `test`) |
| Gruppo B | Facoltativo: permettere `deb.debian.org` nella rete di questo ambiente. Senza, i test Debian girano solo su GitHub |
| Prima del Task 14 | Scelta della licenza |
| Task 15 | Le prove sui server veri e una persona esterna che segua la guida |

## Struttura dei file

```
server/sidus-setup.sh              installatore unico: contiene anche sidus-gate e sidus-containers
server/test/                       Dockerfile (systemd + sshd), run.sh, cases/*.sh, fake-docker.py
backend/src/main/java/…/siduscontrol/
  config/                          SecurityConfig, AppProperties, SpaController, ApiExceptionHandler
  account/                         accesso, primo accesso, TOTP, cifratura, limiti, sessione
  ssh/                             chiave del pannello, collegamento ai server
  server/                          server, riga di configurazione, conferma dell'impronta
  status/                          lettura e controllo del JSON di status
  metrics/                         calcolo, salvataggio e grafici
  container/                       stato dei container e regole "da controllare"
  collector/                       lettura ogni 60 secondi, pulizia notturna
  activity/                        registro
frontend/src/api/ components/ i18n/ features/{auth,overview,server,add-server,activity}/
install/compose.yaml, install/.env.example
docs/install.md, add-server.md, backup-restore.md, privacy.md · README.md · SECURITY.md · CHANGELOG.md
```

---

## Gruppo A: fondamenta

### Task 1: Progetto vuoto che parte, con controlli automatici

**Files:** Create: `backend/` (start.spring.io: web, security, validation, data-jpa, flyway, actuator, postgresql, testcontainers,
docker-compose, session-jdbc), `frontend/` (Vite `react-ts`), `backend/Dockerfile`, `backend/compose.yaml`, `backend/.env.example`,
`.github/workflows/ci.yml`, `.github/dependabot.yml`, `CLAUDE.md`, `README.md`, `CHANGELOG.md`, `.gitignore`, `.gitattributes`,
`.editorconfig`, `.dockerignore`, `.nvmrc`, `.sdkmanrc`; `config/{SecurityConfig,SpaController,ApiExceptionHandler,AppProperties}.java`
**Test:** `backend/src/test/java/…/SecurityIT.java`, `frontend/src/App.test.tsx`

**Interfaces:**
- Produces: `AppProperties(String baseUrl, String encryptionKey, Path sshKeyDir, List<String> panelAddresses)` con prefisso `app`;
  `ApiException(HttpStatus status, String code, String detail)`, che `ApiExceptionHandler` trasforma in Problem Details con `code`;
  classe base `IntegrationTest` (`@SpringBootTest`, PostgreSQL 17 con `@ServiceConnection`, MockMvc). Job CI: `test`.

- [ ] **Step 1:** genera backend e frontend; aggiungi Spotless, `-Xlint:all`, springdoc (spento fuori da `dev`), gli script npm
  `dev/build/lint/typecheck/test`, `eslint-plugin-jsx-a11y`, Prettier, `vitest-axe`, il proxy Vite di `/api`.
- [ ] **Step 2: scrivi `SecurityIT`**

```java
@Test void healthIsPublic()           { get("/actuator/health").andExpect(status().isOk()); }
@Test void apiIsClosedByDefault()     { get("/api/v1/anything").andExpect(status().isUnauthorized()); }
@Test void postWithoutCsrfIsRefused() { post("/api/v1/auth/login").andExpect(status().isForbidden()); }
@Test void appRoutesServeTheSpa()     { get("/servers/123").andExpect(forwardedUrl("/index.html")); }
@Test void cspIsSent()                { get("/").andExpect(header().string("Content-Security-Policy", containsString("default-src 'self'"))); }
```

- [ ] **Step 3:** `cd backend && ./mvnw verify -Dit.test=SecurityIT` → FAIL.
- [ ] **Step 4:** scrivi `SecurityConfig` (CSRF per SPA con cookie `XSRF-TOKEN`; pubblici solo `/actuator/health`, `/api/v1/auth/login`,
  `/api/v1/auth/setup/**`; resto di `/api/**` autenticato), sessione JDBC, cookie `HttpOnly`/`Secure`/`SameSite=Lax`. Lo schema di Spring
  Session è una migrazione Flyway (`spring.session.jdbc.initialize-schema: never`).
- [ ] **Step 5:** `./mvnw verify` e i quattro comandi npm → tutto verde; `docker build -f backend/Dockerfile .` → riesce.
- [ ] **Step 6:** `CLAUDE.md` in inglese con comandi e vincoli di questo piano, senza link privati. Commit `chore: scaffold backend, frontend and CI`.

## Gruppo B: sul server

### Task 2: Installatore, dati e requisiti

**Files:** Create: `server/sidus-setup.sh`, `server/test/{Dockerfile,run.sh,lib.sh}`, `server/test/cases/{10-config-line,11-requirements,12-files}.sh`

**Interfaces:**
- Produces: **riga di configurazione**, campi in qualsiasi ordine, separati da uno spazio:
  `sidus1 key=<base64> role=apps|read-only docker=root|rootless|none [docker-user=<nome>] [apps-dir=<percorso>] [from=<ip o cidr,…>]`

  | Campo | Regola |
  |---|---|
  | `key` | `^AAAAC3NzaC1lZDI1NTE5AAAAI[A-Za-z0-9+/]{43}$` |
  | `docker-user` | solo e sempre con `rootless`; `^[a-z_][a-z0-9_-]{0,31}$`; l'utente deve esistere e non essere root |
  | `apps-dir` | solo e sempre con `role=apps`; `^/[A-Za-z0-9._/-]+$`, almeno due livelli, senza `..` né `//`; primo livello non in `etc usr bin sbin lib lib64 boot dev proc sys run root tmp` |
  | `role=apps` | non ammesso con `docker=none` |
  | `from` | `^[0-9A-Fa-f.:/,]+$` |

- Produces: `sudo bash sidus-setup.sh` (chiede riga e conferma), `--yes` (senza conferma, per i test), `--remove`. Uscite: 0 fatto, 1 requisito o
  configurazione SSH, 2 riga non valida. Ultima riga stampata: `Host fingerprint: SHA256:…`. File e permessi come nella sezione 5.1 della spec;
  `/etc/sidus/config` con `SCRIPT_VERSION=1`, `ROLE`, `DOCKER`, `DOCKER_USER`, `APPS_DIR`.
- Produces: `server/test/run.sh <immagine base> [caso]`: avvia un container `--privileged --cgroupns=private --tmpfs /run --tmpfs /tmp` con systemd e
  `sshd`, esegue i casi, stampa `PASS`/`FAIL` ed esce diverso da 0 al primo errore. In `lib.sh`: `install_with "<riga>"`, `assert_eq`, `assert_fails`.

- [ ] **Step 1: scrivi i casi**

```bash
# 10-config-line: nothing may be created when the line is refused
for bad in "" "sidus2 $OK" "$OK extra=1" "$OK role=apps" "${OK/apps-dir=\/srv\/apps/apps-dir=/etc/x}" \
           "${OK/\/srv\/apps//srv/../etc}" "$OK;id" "${OK/role=apps/role=\$(id)}" "${OK/docker=root/docker=none}"; do
  assert_eq 2 "$(status_of install_with "$bad")"; assert_fails id sidus; assert_fails test -e /etc/sidus
done
install_with "  $OK  "; assert_eq 0 $?                 # leading/trailing spaces are fine
# 11-requirements: jq hidden from PATH → exit 1, message names "jq", nothing created
# 12-files: owner root, modes 0755 scripts, 0440 sudoers, 0644 config; second run leaves identical files;
#           ~sidus/.ssh/authorized_keys == 'restrict ssh-ed25519 <key> sidus-control'; with from= it starts 'restrict,from="…"'
```

- [ ] **Step 2:** `server/test/run.sh ubuntu:24.04` → FAIL (manca lo script).
- [ ] **Step 3:** scrivi l'installatore. La riga si legge con `read -r` e si divide con un `case` per campo: mai `eval`, mai `source`; campi ripetuti o
  sconosciuti sono errori che nominano il campo. Tutti i controlli prima di qualsiasi modifica. Utente `sidus`: gruppo proprio, password bloccata,
  `/bin/bash` (serve a `ForceCommand`), `authorized_keys` di root e non scrivibile da `sidus`.
- [ ] **Step 4:** esegui sui quattro sistemi in parallelo → PASS. In CI: job `server`, matrice delle quattro immagini.
- [ ] **Step 5:** commit `feat(server): add installer with strict config line parsing`.

### Task 3: Installatore, SSH senza chiudere fuori nessuno

**Files:** Modify: `server/sidus-setup.sh` · Create: `server/test/cases/{20-ssh-access,21-ssh-broken,22-remove}.sh`

**Interfaces:**
- Consumes: `install_with`, `run.sh`. Produces: `/etc/ssh/sshd_config.d/20-sidus.conf`, funzionamento di `--remove`.

- [ ] **Step 1: scrivi i casi.** `other` è un utente con la propria chiave; `can_login other` prova un collegamento vero.

```bash
# 20-ssh-access: for each base config: (none) | "AllowUsers other" | "AllowGroups other" | both
can_login other; before=$(effective_rules other)       # sshd -T -C user=other, sorted
install_with "$OK"
can_login other; can_run_as_sidus status
assert_eq "$(without_sidus "$before")" "$(without_sidus "$(effective_rules other)")"
case "$base" in none) assert_fails grep -q '^Allow' /etc/ssh/sshd_config.d/20-sidus.conf ;; esac
for cmd in "" bash "status; id" 'status $(id)' "status extra"; do assert_eq 64 "$(exit_as_sidus "$cmd")"; done
assert_fails tunnel_as_sidus; assert_fails tty_as_sidus
# 21-ssh-broken: Include line removed → exit 1, says sshd_config.d is not read, 20-sidus.conf gone, can_login other
#                already invalid sshd config → exit 1 before any change
# 22-remove: --remove deletes user, group and every file of §5.1, keeps apps-dir and its content, can_login other;
#            a second --remove exits 0
```

- [ ] **Step 2:** esegui → FAIL.
- [ ] **Step 3:** scrivi il passaggio SSH, in quest'ordine:
  1. `install -d -m 0755 /run/sshd` se manca (con `ssh.socket` può non esserci), poi `sshd -t` sulla configurazione di partenza;
  2. leggi le regole effettive; metti `AllowUsers sidus` / `AllowGroups sidus` **solo** se la direttiva è già attiva;
  3. scrivi il file; `sshd -t`; `sshd -T -C user=sidus,host=x,addr=127.0.0.1` deve mostrare `forcecommand /usr/local/bin/sidus-gate`;
  4. se fallisce, togli il file, spiega ed esci 1; altrimenti `systemctl try-reload-or-restart ssh`.
- [ ] **Step 4:** quattro sistemi → PASS. **Step 5:** commit `feat(server): restrict ssh access without locking anyone out`.

### Task 4: Comando `status`

**Files:** Modify: `server/sidus-setup.sh` (sezioni `sidus-gate`, `sidus-containers`) · Create: `server/test/fake-docker.py` (socket Unix che risponde con
JSON fissi), `server/test/cases/{30-status,31-containers,32-no-secrets}.sh`, `server/status.schema.json`

**Interfaces:**
- Produces: il JSON della sezione 5.1 della spec, valido per `status.schema.json` (tutti i campi obbligatori, `additionalProperties: false`).
  `uptimeSeconds` ha due decimali e fa da orologio per i calcoli. `docker: none` → `containers: []`, `containersError: null`.
  Senza Docker raggiungibile `containersError` è `"DOCKER_UNREACHABLE"`.

- [ ] **Step 1: scrivi i casi**

```bash
# 30-status: schema valid; cores == nproc; memory.totalBytes == MemTotal*1024; disk == df -B1 /; bootId == /proc/sys/kernel/random/boot_id
# 31-containers (fake docker): healthy, no healthcheck, exited 137, restarting with restartCount 7, no compose labels, name with quotes and unicode
assert_eq 7 "$(jq '.containers[] | select(.state=="restarting") | .restartCount' <<<"$out")"
assert_eq null "$(jq '.containers[] | select(.name=="plain") | .health' <<<"$out")"
#   docker stopped → containers [], containersError "DOCKER_UNREACHABLE", exit 0, host values present; hanging docker → same within 15 s
# 32-no-secrets: every fake container has Env ["DB_PASSWORD=TOPSECRET"] and a label "token=TOPSECRET"
assert_fails grep -q TOPSECRET <<<"$out"
#   sudo -l for sidus lists exactly one command; sidus-containers with an argument is refused by sudo
```

- [ ] **Step 2:** esegui → FAIL.
- [ ] **Step 3:** scrivi i due script.
  - CPU: prima riga di `/proc/stat`, `total` = primi otto valori, `idle` = `idle + iowait`.
  - Docker: `/containers/json?all=1`, poi per ciascuno `/containers/<id>/json` e, se attivo, `/containers/<id>/stats?stream=false&one-shot=true`, con
    `curl --unix-socket --max-time 5` e 12 s in tutto. Memoria: `usage` meno `inactive_file` (`total_inactive_file` con cgroup v1).
  - Socket: `/var/run/docker.sock`, o `/run/user/<uid>/docker.sock` con rootless. I campi si scelgono con `jq`, uno per uno.
- [ ] **Step 4:** quattro sistemi → PASS. **Step 5:** commit `feat(server): report host and container status`.

### Task 5: Prova con Docker vero

**Files:** Create: `server/test/real-docker.sh` · Modify: `.github/workflows/ci.yml` (job `server-real-docker`, sulla macchina `ubuntu-24.04` di GitHub)

- [ ] **Step 1:** scrivi lo script, con argomento `root` o `rootless`: installa sul runner, avvia `postgres:17` con un controllo di salute, un container che esce
  con 1 e uno con riavvio `always` che esce subito; chiama `status` via SSH **da un altro container** verso l'indirizzo del runner.
- [ ] **Step 2: verifica nello script:** tre container con stato, salute e `restartCount > 0` attesi; memoria di `postgres` entro il 20% di `docker stats`;
  con `from=` impostato alla rete dei container, `root` funziona; `--remove` finale lascia Docker e container intatti.
- [ ] **Step 3:** spingi il ramo → i due casi verdi su GitHub. **Step 4:** commit `ci: test the server script against real docker`.

## Gruppo C: accesso

### Task 6: Codici a 6 cifre e cifratura

**Files:** Create: `account/Totp.java`, `account/SecretCipher.java` · Test: `TotpTest.java`, `SecretCipherTest.java`

**Interfaces:**
- Produces: `Totp.newSecret(): byte[]` (20 byte), `Totp.base32(byte[]): String`,
  `Totp.matchingStep(byte[] secret, String code, Instant now): OptionalLong` (passo corrente ±1, 30 s, 6 cifre, SHA-1),
  `Totp.uri(String username, byte[] secret): String`; `SecretCipher.encrypt(byte[]): String`, `decrypt(String): byte[]`.

- [ ] **Step 1: test**

```java
@ParameterizedTest @CsvSource({"59,287082","1111111109,081804","1111111111,050471","1234567890,005924","2000000000,279037","20000000000,353130"})
void rfc6238(long t, String code) { assertThat(Totp.matchingStep("12345678901234567890".getBytes(US_ASCII), code, ofEpochSecond(t))).hasValue(t / 30); }
@Test void acceptsOneStepOfDriftNotTwo()    // code of T valid at T±30s, empty at T±60s
@Test void refusesMalformedCodes()          // "", "12345", "1234567", "12a456", " 28708" → empty
@Test void encryptIsRandomAndReversible()   // two encryptions differ, both decrypt to the input
@Test void tamperedTextIsRefused()          // one changed character → IllegalStateException
@Test void keyMustBe32Bytes()               // APP_ENCRYPTION_KEY not 64 hex digits → startup fails and names the variable, not its value
```

- [ ] **Step 2:** esegui → FAIL. **Step 3:** scrivi con il solo JDK (`HmacSHA1`; `AES/GCM/NoPadding`, IV casuale di 12 byte davanti al testo), confronto a tempo
  costante. **Step 4:** → PASS. **Step 5:** commit `feat(account): add totp and secret encryption`.

### Task 7: Primo accesso, login e sessione

**Files:** Create: migrazioni `create_accounts`, `create_activities`; `account/{Account,AccountRepository,AccountService,AuthController,SetupCode,LoginThrottle,IdleSessionFilter}.java`;
`activity/{Activity,ActivityRepository,ActivityService,ActivityController}.java` · Test: `AuthIT.java`, `LoginThrottleTest.java`, `IdleSessionIT.java`

**Interfaces:**
- Consumes: `Totp`, `SecretCipher`, `ApiException`.
- Produces (tutte sotto `/api/v1/auth`):

  | Richiesta | Corpo → risposta |
  |---|---|
  | `GET /setup` | → `{required}` |
  | `POST /setup/start` | `{setupCode}` → `{secret, otpauthUri}` |
  | `POST /setup` | `{setupCode, username, password, secret, code, language}` → 204 e sessione aperta |
  | `POST /login` | `{username, password, code}` → 204 |
  | `POST /logout` | → 204 |
  | `GET /me` | → `{username, language}` |
  | `PUT /me/language` | `{language: "en"\|"it"}` → 204 |

  `GET /api/v1/activities?page=` → pagina di `{at, type, detail, ip}`, dalla più recente.
  Codici: `INVALID_CREDENTIALS` 401, `INVALID_SETUP_CODE` 403, `ALREADY_SET_UP` 409, `TOO_MANY_ATTEMPTS` 429 con `Retry-After`.
- Produces: `ActivityService.record(ActivityType type, String detail, String ip)`; tipi `LOGIN_OK, LOGIN_FAILED, LOGIN_BLOCKED, ACCOUNT_CREATED, SERVER_ADDED,
  SERVER_CHANGED, SERVER_REMOVED, HOST_KEY_CONFIRMED`. Le richieste automatiche mandano `X-Background: true`.

- [ ] **Step 1: test**

```java
@Test void firstAccessNeedsTheCodeFromTheLogs()      // wrong code → 403; right code → secret; wrong totp → 401 and no account
@Test void onlyOneAccountCanExist()                  // second POST /setup → 409, also with the old setup code
@Test void passwordHasAtLeast12Characters()          // 11 → 400 with errors[0].field "password"
@Test void sameErrorForWrongUserPasswordOrCode()     // three 401 bodies are equal
@Test void aCodeWorksOnce()                          // same code twice → 204 then 401
@Test void fiveFailuresBlockTheAddressFor15Minutes() // 6th, even if correct → 429, Retry-After ≤ 900; another ip still logs in
@Test void fiveWrongCodesWithRightPasswordBlockAll() // from five ips → any ip gets 429, survives a restart, activity LOGIN_BLOCKED
@Test void sessionIdChangesAtLogin()
@Test void backgroundRequestsDoNotKeepTheSession()   // clock +11h with X-Background, +2h → 401; without the header → 200
@Test void deletingTheAccountRestoresFirstAccess()   // delete rows + new setup code → {required: true}
@Test void passwordAndCodeNeverReachLogsOrActivities()
```

- [ ] **Step 2:** esegui → FAIL.
- [ ] **Step 3:** scrivi. Codice di primo accesso: 128 bit in esadecimale, solo in memoria, scritto con `log.warn` all'avvio se non c'è un account; vale anche per esso il limite
  per IP. Blocco per IP in memoria (`shortcut: lost on restart, move to the database if more than one instance runs`); blocco dei codici e ultimo passo TOTP in `accounts`,
  aggiornati con un solo `UPDATE … WHERE last_step < ?`. Se il nome utente è sbagliato, verifica comunque una password finta. `Clock` iniettato.
- [ ] **Step 4:** `./mvnw verify` → verde. **Step 5:** commit `feat(account): add first access, login and session rules`.

## Gruppo D: server e raccolta

### Task 8: Aggiungere, modificare e togliere un server

**Files:** Create: migrazione `create_servers`; `ssh/{PanelKey,SshClient,SshException}.java`; `status/{StatusReport,StatusParser}.java`;
`server/{Server,ServerRepository,ServerService,ServerController,ConfigLine}.java` · Test: `SshClientIT.java`, `StatusParserTest.java`, `ConfigLineTest.java`, `ServerIT.java`

**Interfaces:**
- Consumes: riga di configurazione (Task 2), `status.schema.json` (Task 4), immagine di `server/test/Dockerfile` (Testcontainers, privilegiato).
- Produces: `PanelKey.publicKeyBase64(): String`; `SshClient.scan(String address, int port): HostKey`; `SshClient.status(UUID serverId, String address, int port, HostKey key): String`;
  `HostKey(String base64)` con `fingerprint(): String`; `SshException.Reason {UNREACHABLE, KEY_REJECTED, HOST_KEY_CHANGED, SCRIPT_FAILED, INVALID_RESPONSE}`;
  `StatusParser.parse(String): StatusReport`; `ConfigLine.of(PanelKey, ServerSettings, List<String> from): String`;
  `ServerSettings(Role role, DockerMode docker, String dockerUser, String appsDir)`. Stato del server: `PENDING, OK, UNREACHABLE, HOST_KEY_CHANGED`.
- Produces (sotto `/api/v1/servers`):

  | Richiesta | Corpo → risposta |
  |---|---|
  | `POST /` | `{name, address, sshPort, role, docker, dockerUser, appsDir}` → 201 `{id, configLine}` |
  | `POST /{id}/config-line` | `ServerSettings` → `{configLine}` |
  | `POST /{id}/probe` | → `{fingerprint}` |
  | `POST /{id}/confirm` | `{fingerprint}` → 204 |
  | `PUT /{id}` | `{name, address, sshPort}` → 204 |
  | `DELETE /{id}` | → 204 |

  Codici: `NAME_TAKEN`, `ADDRESS_TAKEN` 409 con `field`; `FINGERPRINT_MISMATCH` 409; i `Reason` di SSH, 502.

- [ ] **Step 1: test**

```java
@Test void addProbeConfirmAgainstARealServer()   // installs with the line returned by the API; fingerprint equals the one the installer printed
@Test void nothingIsPolledBeforeConfirm()        // status stays PENDING
@Test void confirmRefusesAnotherFingerprint()    // 409, key not stored
@Test void changedHostKeyIsDetected()            // regenerate host keys → Reason HOST_KEY_CHANGED
@Test void sshNeverHangs()                       // address that drops packets → UNREACHABLE in ≤ 6 s; script that sleeps → SCRIPT_FAILED in ≤ 21 s
@Test void hugeAnswerIsCut()                     // > 1 MB → INVALID_RESPONSE, process killed
@ParameterizedTest void addressIsValidated()     // ok: 10.0.0.5, 2001:db8::1, web-1.example.com · 400: "-oProxyCommand=x", "a b", "", "x;id"
@Test void sameNameOrAddressTwiceIsRefused()     // name ignores case; same address on another port is allowed
@Test void configLineMatchesTheInstallerRules()  // rules of Task 2, same good and bad values
@Test void unknownFieldsInStatusAreIgnored()     // newer script; missing required field → INVALID_RESPONSE
@Test void privateKeyIsOwnerOnlyAndStable()      // mode 0600, same key after restart
```

- [ ] **Step 2:** esegui → FAIL.
- [ ] **Step 3:** scrivi. `ssh` con `ProcessBuilder` e questi argomenti: `-F /dev/null -T -i <chiave> -p <porta> -l sidus -o BatchMode=yes -o IdentitiesOnly=yes
  -o StrictHostKeyChecking=yes -o HostKeyAlgorithms=ssh-ed25519 -o HostKeyAlias=<id> -o UserKnownHostsFile=<file temporaneo> -o GlobalKnownHostsFile=/dev/null
  -o ConnectTimeout=5 -- <indirizzo> status`, con `LC_ALL=C`. Chiave host con `ssh-keyscan -T 5 -t ed25519`. `probe` non salva la chiave: la salva `confirm`, che la
  rilegge e la confronta. `openssh-client` nel Dockerfile. Se l'errore è `UNREACHABLE` e l'indirizzo è in `10.0.2.0/24`, la risposta ha `hint: "ROOTLESS_SUBNET"`.
- [ ] **Step 4:** `./mvnw verify` → verde. **Step 5:** commit `feat(server): add, confirm, edit and remove servers over ssh`.

### Task 9: Calcoli e regole "da controllare"

**Files:** Create: `metrics/SampleCalculator.java`, `container/{ContainerRules,ContainerStatus,ImageRef}.java` · Test: `SampleCalculatorTest`, `ContainerRulesTest`, `ImageRefTest`

**Interfaces:**
- Consumes: `StatusReport`.
- Produces: `SampleCalculator.host(StatusReport previous, StatusReport current): HostSample` con `HostSample(Double cpuPercent, long memoryUsed, long memoryTotal, long diskUsed,
  long diskTotal, Double rxBytesPerSecond, Double txBytesPerSecond)`; `SampleCalculator.containerCpu(…): Double` (percentuale di **tutto** il server);
  `ContainerRules.evaluate(ContainerReport now, Instant lastAutoRestartAt, Instant at): ContainerStatus`;
  `ContainerStatus {OK, STARTING, FINISHED, PAUSED, UNHEALTHY, STOPPED, RESTARTING, UNKNOWN}` con `isProblem()`; `ImageRef.version(String image): String` o `null`.

- [ ] **Step 1: test**

```java
// host: ticks +600 of which idle +450 → 25.0; uptime +60.00 s and rx +6_000_000 → 100_000.0
// null cpu/net when: previous is null | bootId differs | a counter went down | uptime delta > 150 s or ≤ 0
// containerCpu: cpuNanos +30e9 in 60 s on 2 cores → 25.0; container recreated (other id) → null
@CsvSource({ // state, health, exitCode, restartPolicy, minutesSinceAutoRestart, expected
 "running,healthy,0,always,,OK", "running,,0,no,,OK", "running,starting,0,always,,STARTING", "running,unhealthy,0,always,,UNHEALTHY",
 "running,healthy,0,always,9,RESTARTING", "running,healthy,0,always,11,OK", "restarting,,1,always,,RESTARTING", "exited,,0,no,,FINISHED",
 "exited,,0,on-failure,,FINISHED", "exited,,0,unless-stopped,,STOPPED", "exited,,137,no,,STOPPED", "paused,,0,always,,PAUSED",
 "created,,0,no,,FINISHED", "dead,,0,no,,STOPPED"})
@CsvSource({"postgres:17,17", "ghcr.io/a/b:v1.2,v1.2", "reg:5000/app,", "reg:5000/app:2,2", "nginx,", "nginx@sha256:0123456789abcdef,sha256:01234567", "nginx:1@sha256:0123456789abcdef,1"})
```

- [ ] **Step 2:** → FAIL. **Step 3:** scrivi come funzioni pure. **Step 4:** → PASS. **Step 5:** commit `feat: compute metrics and container status`.

### Task 10: Raccolta, storico e dati per le pagine

**Files:** Create: migrazioni `create_metric_samples`, `create_containers`; `collector/{Collector,Cleanup}.java`; `metrics/{MetricRepository,MetricsController}.java`;
`container/{ContainerSnapshot,ContainerRepository,ContainerController}.java` · Modify: `server/{ServerService,ServerController}.java` ·
Test: `CollectorIT.java`, `MetricsIT.java`, `CleanupIT.java`

**Interfaces:**
- Consumes: Task 8 e 9.
- Produces: `GET /api/v1/servers` → `[ServerView]`; `GET /servers/{id}` → `ServerView`; `GET /containers?serverId=` → `[ContainerView]`;
  `GET /servers/{id}/metrics?range=1h|6h|24h|7d|30d` → `{bucketSeconds, points: [{at, cpuAvg, cpuMax, memoryAvg, memoryMax, diskAvg, diskMax, rxAvg, rxMax, txAvg, txMax}]}`.
  - `ServerView {id, name, address, sshPort, status, statusSince, lastContactAt, lastError, dockerError, scriptOutdated, role, docker, dockerUser, appsDir, hostname, cores,
    uptimeSeconds, current: {cpuPercent, memoryUsed, memoryTotal, diskUsed, diskTotal, rxBytesPerSecond, txBytesPerSecond}, containersTotal, containersOk}`
  - `ContainerView {id, serverId, serverName, app, container, image, version, status, problem, statusSince, startedAt, exitCode, cpuPercent, memoryBytes}`

- [ ] **Step 1: test** (orologio e `SshClient` finti, PostgreSQL vero)

```java
@Test void oneFailureIsIgnoredTwoAreUnreachable()     // statusSince == lastContactAt; last values kept; containers UNKNOWN
@Test void recoversOnFirstSuccess()
@Test void hostKeyChangeStopsPolling()                // no further ssh calls until confirm
@Test void aSlowServerDoesNotDelayTheOthers()         // one blocks 20 s, the other is sampled every 60 s; never two reads of the same server
@Test void statusSinceMovesOnlyWhenStatusChanges()
@Test void restartCountGrowthIsRemembered10Minutes()
@Test void vanishedContainersDisappear()
@Test void dockerErrorKeepsTheLastContainersAsUnknown() // host sample still saved
@Test void rolesAndFolderComeFromTheServer()          // status says read-only → ServerView.role read-only
@ParameterizedTest void bucketsPerRange()             // 1h→60, 6h→60, 24h→240, 7d→1680, 30d→7200; ≤ 361 points; missing minutes are null, not 0
@Test void metricsStayFastWith20Servers()             // 864_000 rows, range 30d < 500 ms
@Test void cleanupDeletesOlderThan30Days()            // samples and activities; removing a server removes its samples and containers
```

- [ ] **Step 2:** → FAIL.
- [ ] **Step 3:** scrivi. Un virtual thread per server a ogni giro, con una bandierina che salta chi sta ancora leggendo. L'ultimo `StatusReport` resta in memoria: dopo un riavvio del
  pannello la prima CPU è vuota. `metric_samples` ha un indice unico `(server_id, sampled_at)` e valori CPU/rete nullabili. Grafici con `date_bin` e `generate_series`, via `JdbcClient`.
  Pulizia alle 03:40 UTC. `scriptOutdated` quando `scriptVersion < 1`, la versione minima attuale.
- [ ] **Step 4:** `./mvnw verify` → verde. **Step 5:** commit `feat: collect, store and serve server metrics`.

## Gruppo E: interfaccia

Riferimento visivo: `docs/superpowers/specs/bozze/`. Ogni test di pagina comprende `expect(await axe(container)).toHaveNoViolations()`.

### Task 11: Base, lingue e accesso

**Files:** Create: `frontend/src/api/{client,types}.ts`, `i18n/{index.ts,en.json,it.json}`, `components/{Layout,Button,Field,StatusLabel,ErrorMessage}.tsx`,
`features/auth/{LoginPage,SetupPage,useActivityPing}.tsx` · Test: accanto a ogni file

**Interfaces:**
- Produces: `api<T>(path, init?: RequestInit & {background?: boolean}): Promise<T>` (sessione, CSRF, `ApiError {status, code, fieldErrors, retryAfter}`, 401 → `/login`);
  chiavi `errors.<CODE>`; `StatusLabel({tone: "ok"|"problem"|"neutral", children})` con icona e testo; `formatBytes`, `formatRate`, `formatSince(date, now)` in `i18n/index.ts`.

- [ ] **Step 1: test**

```ts
it("en.json and it.json have the same keys, none empty")
it("starts in Italian for navigator.language 'it-CH' and in English for 'de'")
it("sends X-XSRF-TOKEN on POST and X-Background only when asked")
it("shows how long to wait on 429")            // Retry-After 540 → "Riprova tra 9 minuti"
it("shows one generic message on 401")
it("first access: code → username and password → QR and typed secret → 6 digit code")
it("pings /auth/me without X-Background when the route changes")
```

- [ ] **Step 2:** → FAIL. **Step 3:** scrivi; campi con `autocomplete` `username`, `current-password`, `one-time-code`; se `GET /auth/setup` dice `required`, si va al primo accesso.
- [ ] **Step 4:** quattro comandi npm → verdi. **Step 5:** commit `feat(ui): add layout, languages and login`.

### Task 12: Panoramica e dettaglio

**Files:** Create: `features/overview/{OverviewPage,ServerCard,ContainerTable,headline}.tsx`, `features/server/{ServerPage,MetricChart}.tsx` · Test: accanto

**Interfaces:**
- Consumes: `ServerView`, `ContainerView`, metriche (Task 10). Produces: `headline(servers, containers): {key, values}`; `ContainerTable({containers, showServer})`.

- [ ] **Step 1: test**

```ts
// headline, in priority order; counts apply when more than one
[1 unreachable] → "apps-01 non risponde"          [2 unreachable] → "2 server non rispondono"
[host key changed] → "L'identità di apps-01 è cambiata"   [docker error] → "Docker non risponde su apps-01"
[1 problem container] → "Un container da controllare"     [3] → "3 container da controllare"   [none] → "Tutto in ordine"
it("shows old values in grey with their time when a server is unreachable")
it("puts problem containers first")
it("invites to add a server when there are none")
it("warns when the script is outdated, without marking the server as a problem")
it("refreshes every 30 seconds in background and shows the last update time")
it("keeps showing data and says so when a refresh fails")
it("range buttons load 1h 6h 24h 7d 30d, 24h first")
it("a missing minute breaks the line instead of dropping to zero")
it("tooltip shows average and maximum; the chart has a text summary for screen readers")
```

- [ ] **Step 2:** → FAIL. **Step 3:** scrivi; Recharts con `connectNulls={false}`, scala 0–100 per CPU, RAM e disco; pagina caricata a parte (`React.lazy`). Su schermi stretti la tabella
  diventa un elenco di schede, senza scorrimento laterale a 360 px.
- [ ] **Step 4:** npm → verdi. **Step 5:** commit `feat(ui): add overview and server pages`.

### Task 13: Aggiungi, modifica, togli, attività

**Files:** Create: `features/add-server/{AddServerPage,ServerSettingsFields,ConfirmStep}.tsx`, `features/server/{EditServerPage,RemoveServerDialog}.tsx`, `features/activity/ActivityPage.tsx` · Test: accanto

- [ ] **Step 1: test**

```ts
it("asks the docker user only for rootless and the folder only for the apps role")
it("without docker only read-only is possible")
it("shows the config line to copy and never a command to run as root; links to the guide on GitHub")
it("shows server field errors next to their field")          // ADDRESS_TAKEN
it("explains each connection error")                         // the five SSH reasons and ROOTLESS_SUBNET
it("adds the server only after the fingerprint is confirmed")
it("resumes a PENDING server from the overview")
it("new config line from the server page keeps name and address")
it("removing asks to type the server name and shows 'sudo sidus-setup --remove'")
it("lists activities with translated types")
```

- [ ] **Step 2:** → FAIL. **Step 3:** scrivi come nella bozza "Aggiungi server"; il link alla guida punta al tag della versione in uso. Finestra di conferma con `<dialog>`.
- [ ] **Step 4:** npm → verdi. **Step 5:** commit `feat(ui): add, edit and remove servers`.

## Gruppo F: per tutti

### Task 14: Immagine, installazione e guide

**Files:** Create: `install/{compose.yaml,.env.example}`, `.github/workflows/release.yml`, `docs/{install,add-server,backup-restore,privacy}.md`, `SECURITY.md`, `LICENSE` (scelta dell'utente) ·
Modify: `README.md`, `CHANGELOG.md` · Test: `install/test.sh`, job CI `install`

**Interfaces:**
- Produces: variabili `SIDUS_VERSION`, `APP_URL`, `APP_ENCRYPTION_KEY`, `POSTGRES_PASSWORD`, `BIND_ADDRESS` (di base `127.0.0.1`), `PORT` (`8080`), `PANEL_ADDRESSES` (facoltativa, diventa `from=`).

- [ ] **Step 1: `install/test.sh`:** copia i due file in una cartella vuota, compila il `.env` seguendo i comandi della guida, `docker compose up -d --wait`; verifica salute 200, codice di primo
  accesso nei log, porta aperta solo su `127.0.0.1`, dati e chiave SSH intatti dopo `down` e `up`, avvio rifiutato con un messaggio chiaro se manca `APP_ENCRYPTION_KEY`.
- [ ] **Step 2:** → FAIL. **Step 3:** scrivi. Limiti `768m` e `256m`; volumi `db-data` e `ssh-key`; utente non root; immagine `ghcr.io/sidussoftware/sidus-control` per amd64 e arm64;
  rilascio come bozza alla modifica della versione in `backend/pom.xml`, con `sidus-setup.sh` e i due file allegati. Nessun deploy.
- [ ] **Step 4: guide.** `install.md`: requisiti, `.env`, esempi Caddy e Nginx Proxy Manager con il vero indirizzo IP, primo accesso, aggiornamento, ripristino dell'accesso, controllo esterno.
  `add-server.md`: comando di download con versione fissa, cosa installa, `from=` (con Docker normale serve anche la rete dei container per il server su cui gira il pannello),
  firewall, errori comuni, rimozione. `privacy.md`: nome utente e IP, 30 giorni, più la durata dei backup.
- [ ] **Step 5:** `install/test.sh` → PASS; ogni comando delle guide provato così com'è scritto. **Step 6:** commit `feat: package, release and document the panel`.

### Task 15: Prova completa

**Files:** Create: `e2e/{run.sh,panel.spec.ts}` (Playwright), job CI `e2e`

- [ ] **Step 1:** scrivi un percorso unico con il pannello di `install/` e un server di `server/test/`: primo accesso, aggiunta con la riga copiata dalla pagina, confronto dell'impronta, valori in
  panoramica, container fermato che diventa rosso entro 130 s, `sshd` fermato e server non raggiungibile, uscita, nuovo accesso. Ripeti la panoramica a 360 px.
- [ ] **Step 2:** → PASS in locale e in CI. **Step 3:** commit `test: add end to end check`.
- [ ] **Step 4: con l'utente,** le sette prove a mano della sezione 7 della spec. Riporta l'esito di ognuna; aggiusta i limiti di memoria con i valori misurati.
- [ ] **Step 5: solo su richiesta dell'utente,** versione `0.1.0` in `pom.xml` e `CHANGELOG.md`, PR e pubblicazione della bozza.

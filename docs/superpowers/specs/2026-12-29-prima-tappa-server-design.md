# Sidus Control, prima tappa: server e container

Stato: **approvato** il 30 dicembre 2026.

Bozze delle schermate, con dati finti: [panoramica e dettaglio](bozze/schermate-1.png),
[server che non risponde e aggiungi server](bozze/schermate-2.png), [server in sola lettura](bozze/schermate-3.png).

## 1. Perché

Un pannello self-hosted per gestire server, app e avvisi da un posto unico. Le app restano standard: nel loro
repository non serve nessuna personalizzazione per il deploy. Sidus Control le installa, le aggiorna e mostra lo stato
dei server.

È un progetto **per tutti**: chiunque deve poterlo installare sui propri server. La configurazione di chi lo ha ideato è
solo un caso d'uso e non compare nel codice né nella documentazione. Esistono prodotti simili (per esempio Komodo): la
scelta è di costruirlo comunque.

Le tappe, ognuna utile da sola e con un proprio progetto:

| Tappa | Contenuto |
|---|---|
| **1. Server** (questo documento) | Telemetria, aggiungere un server, vedere i container di ogni server |
| 2. App nuove | Modelli, creazione e primo deploy di un'app, log |
| 3. Aggiornamenti | Aggiornare, tornare indietro, avviare/fermare/riavviare, prendere in gestione app già installate |
| 4. Avvisi | Soglie, Telegram, email |

## 2. Obiettivi della prima tappa

1. Vedere in una pagina se c'è qualcosa da controllare, su tutti i server.
2. Per ogni server: CPU, RAM, disco, rete, da quanto è acceso, con lo storico di 30 giorni.
3. Per ogni server: i container, con stato, salute, versione, CPU e memoria.
4. Aggiungere un server senza dare al pannello permessi di amministratore.
5. Accesso con password e codice a 6 cifre, adatto a un pannello esposto su internet.
6. Una persona esterna installa il pannello e aggiunge un server seguendo solo la guida.

**Non fa parte di questa tappa:** log dei container, riavvii, installazioni, aggiornamenti, avvisi, storico dei
container, più account o ruoli, tema scuro, creazione di server presso un fornitore, DNS e proxy.

**Sarebbe un fallimento, anche se tutto funzionasse:**
- chi viola il pannello ottiene root o può lanciare comandi qualsiasi su un server;
- l'installatore chiude fuori qualcuno dal proprio server;
- una password o un `.env` finisce nel database, nei log o nel browser;
- un dato vecchio sembra attuale;
- un nome, un indirizzo o una cartella di un'installazione particolare è fisso nel codice.

## 3. Requisiti

| | Serve | Non serve |
|---|---|---|
| Dove gira il pannello | Docker con Compose, circa 1 GB di RAM, un proxy HTTPS davanti | Un proxy preciso: la guida mostra esempi per Caddy e Nginx Proxy Manager |
| Server da controllare | Linux con systemd, OpenSSH 8.2 o successivo, `sudo`, `bash`, `curl`, `jq`, SSH raggiungibile dal pannello | Rete privata, un fornitore preciso, Docker (senza, si vede solo la telemetria) |

- Docker dei server: installazione normale (root) oppure rootless con un utente qualsiasi.
- **Sistemi provati:** Debian 12 e 13, Ubuntu 22.04 e 24.04. Altri possono funzionare, ma la guida lo dice chiaramente.
- Architetture: amd64 e arm64.
- Dimensione prevista: fino a 20 server, cioè circa 860.000 righe di misure in 30 giorni.
- Tecnologie: Java 25, Spring Boot, Maven, PostgreSQL 17, Flyway, React + TypeScript + Vite servito da Spring, sessione
  su database, un solo repo con `backend/` e `frontend/`.
- Nessuna statistica d'uso inviata all'esterno.

## 4. Approcci considerati

| | Come funziona | Compromesso |
|---|---|---|
| **Script via SSH (scelto)** | Il pannello si collega e lancia uno script che accetta solo operazioni previste | Il pannello ha una chiave valida per tutti i server; lo script non è in Java |
| Agente su ogni server | Un programma sempre acceso chiede lavoro al pannello | Più memoria, certificati, aggiornamenti dell'agente su ogni server |

Per aggiungere un server è scelto l'**installatore lanciato a mano**. Scartati: accesso amministratore temporaneo (le
credenziali più potenti passerebbero dal pannello) e creazione presso il fornitore (chiave che può anche cancellare
server).

L'installatore si prende **da GitHub, non dal pannello**: chi viola il pannello potrebbe altrimenti far lanciare con
`sudo` uno script modificato. Rischio che resta: un pannello violato può mostrare istruzioni false. Per questo guida e
schermata dicono di prendere il comando solo da GitHub.

### Già verificato

In un ambiente usa e getta (Ubuntu 24.04, OpenSSH 9.6); i test automatici lo ripetono su tutti i sistemi della sezione 3:

- con `ForceCommand` passa solo l'operazione prevista; `stato; id`, `bash`, `stato $(id)` e i tunnel sono rifiutati;
- la regola sudo permette solo lo script previsto e senza argomenti;
- `AllowUsers` in un secondo file si somma a quello esistente; `sshd -T -C user=sidus` mostra le regole effettive;
- un container vero raggiunge via SSH il server su cui gira, sia con Docker normale sia rootless. Con Docker normale
  `sshd` vede l'indirizzo **interno del container** (per esempio `172.17.0.2`), con rootless quello del server;
- su Ubuntu 24.04 SSH parte su richiesta (`ssh.socket`) e `systemctl reload ssh` fallisce se è fermo;
  `systemctl try-reload-or-restart ssh` funziona su Ubuntu 22.04 e 24.04;
- `from="<ip>"` nella chiave rifiuta i collegamenti da altri indirizzi.

**Limite trovato:** se il pannello gira in Docker rootless, `slirp4netns` usa al suo interno `10.0.2.0/24` e i server con
quegli indirizzi non sono raggiungibili. Il pannello non può saperlo in anticipo: lo spiega nel messaggio di errore.

## 5. Come funziona

```
browser ──HTTPS──> proxy ──> Sidus Control + PostgreSQL
                                  │
                                  │ SSH ogni 60 s, solo "status"
                                  ├──> il server su cui gira
                                  └──> altri server
```

### 5.1 Sul server

L'installatore crea:

| File | A cosa serve |
|---|---|
| utente e gruppo `sidus` | Senza password e senza altri gruppi. La sua shell è `sidus-gate`, quindi non se ne può avviare un'altra |
| `/etc/sidus/.ssh/authorized_keys` | Chiave pubblica del pannello con `restrict`, `command="/usr/local/bin/sidus-gate"` e, se indicato, `from="<indirizzi del pannello>"` (anche più di uno, per via del punto sopra). Con `command=` la chiave resta limitata anche se qualcuno toglie il file di `sshd` qui sotto |
| `/etc/ssh/sshd_config.d/20-sidus.conf` | `Match User sidus` con `ForceCommand /usr/local/bin/sidus-gate`, senza TTY né tunnel, solo con chiave e solo con quel file di chiavi |
| `/usr/local/bin/sidus-gate` | Accetta solo `status` (confronto esatto), legge `/proc` e `df`, stampa JSON. Ignora l'ambiente scelto da chi si collega |
| `/usr/local/bin/sidus-containers` | Legge i container. Non accetta argomenti |
| `/etc/sudoers.d/sidus` | Permette a `sidus` solo `sidus-containers`, come l'utente di Docker (root o rootless). Assente senza Docker |
| `/etc/sidus/config` | Ruolo, tipo di Docker e utente, cartella delle app, versione dello script |
| `/usr/local/sbin/sidus-setup` | Copia dell'installatore; `--remove` toglie tutto quanto sopra |

Tutti i file sono di `root` e modificabili solo da root.

**Non chiudere fuori nessuno.** SSH è il punto più delicato, perché ogni server è configurato a modo suo:
- `AllowUsers sidus` si aggiunge **solo se** un `AllowUsers` è già attivo, e `AllowGroups sidus` solo se è già attivo
  `AllowGroups`. Aggiungerli dove non ci sono bloccherebbe tutti gli altri utenti.
- Prima di ricaricare SSH: `sshd -t`, poi `sshd -T -C user=sidus` deve mostrare il comando limitato (se il server non
  legge `sshd_config.d`, non lo mostra). Se qualcosa non torna, l'installatore toglie il suo file, spiega il motivo e si ferma.
- Si ferma anche se le regole del server lascerebbero passare per `sidus` variabili d'ambiente (`AcceptEnv`) diverse da `LANG`
  e `LC_*`: potrebbero cambiare il comportamento dei programmi avviati.
- Le regole degli altri utenti devono risultare identiche prima e dopo, salvo l'aggiunta di `sidus`.
- SSH si ricarica con `systemctl try-reload-or-restart`: le sessioni aperte restano.

**Altre regole**
- Bash e `jq`. Se manca un requisito, l'installatore dice quale e si ferma: non installa pacchetti.
- Si può rilanciare senza danni.
- Con ruolo `apps` crea la cartella delle app, se manca, di proprietà dell'utente di Docker.
- `sidus-containers` stampa solo i campi elencati sotto. **Mai** le variabili d'ambiente: `docker inspect` contiene le
  password.
- In questa tappa lo script sa solo leggere, anche con ruolo `apps`. Ruolo e cartella si salvano già ora e servono dalla
  seconda tappa. Il server fa fede: il pannello mostra i valori letti da `status`.
- Il pannello **non può aggiornare lo script**. Quando serve una versione nuova lo segnala e si rilancia l'installatore. Il
  pannello continua a leggere le versioni precedenti dello script, almeno fino alla versione principale successiva.

Risposta di `status` (contatori grezzi: le percentuali le calcola il pannello dalla differenza tra due letture):

```json
{
  "scriptVersion": 1, "role": "apps", "docker": "rootless", "appsDir": "/srv/apps",
  "hostname": "apps-01", "bootId": "…", "cores": 2, "uptimeSeconds": 1814400,
  "cpu": { "totalTicks": 0, "idleTicks": 0 },
  "memory": { "totalBytes": 0, "availableBytes": 0 },
  "disk": { "totalBytes": 0, "usedBytes": 0 },
  "network": { "rxBytes": 0, "txBytes": 0 },
  "containers": [{
    "id": "…", "name": "kutt-app-1", "project": "kutt", "service": "app", "image": "kutt/kutt:v3.2.6",
    "state": "running", "health": "healthy", "exitCode": 0, "restartPolicy": "unless-stopped", "restartCount": 0,
    "startedAt": "2026-12-08T10:00:00Z", "cpuNanos": 0, "memoryBytes": 0
  }],
  "containersError": null
}
```

- Rete: somma delle interfacce fisiche (quelle con `/sys/class/net/<nome>/device`); se non ce ne sono, quella della rotta
  predefinita. Disco: la partizione `/`.
- CPU e memoria dei container si leggono dall'API di Docker sul socket (`curl --unix-socket`), perché `docker stats` dà
  solo percentuali e testo.
- `health` è `null` se l'immagine non ha un controllo. `project` e `service` vengono dalle etichette di Compose; se
  mancano, il pannello usa il nome del container.
- Se Docker non risponde, `containers` è vuoto e `containersError` dice perché: le misure del server arrivano lo stesso.

### 5.2 Nel pannello

**Raccolta.** Ogni 60 secondi, in parallelo, una lettura per server; mai due letture insieme sullo stesso server. Usa il
programma `ssh` di sistema (`openssh-client` nell'immagine) con argomenti separati, mai una stringa di shell,
`BatchMode`, `StrictHostKeyChecking=yes`, 5 s per collegarsi e 20 s in tutto. La risposta è limitata a 1 MB e controllata
prima di salvarla. Un errore su un server non tocca gli altri.

**Chiave SSH.** Il pannello crea una coppia ed25519 al primo avvio, in un volume dedicato leggibile solo da lui. Se si
perde, si rilancia l'installatore sui server: la guida consiglia di non metterla nei backup.

**Dati** (UUID v7, orari UTC, Flyway):

| Tabella | Contenuto | Durata |
|---|---|---|
| `account` | nome utente, password bcrypt, segreto TOTP cifrato, ultimo codice usato, lingua | – |
| `server` | nome, indirizzo, porta, chiave dell'host, ruolo, Docker, cartella, versione script, ultimo contatto, ultimo errore | finché non viene tolto |
| `metric_sample` | un valore al minuto per server: CPU %, RAM, disco, rete in/out | 30 giorni |
| `container` | solo l'ultimo stato, da quando, e ultimo riavvio automatico visto | sostituito a ogni lettura |
| `activity` | accessi riusciti e falliti, server aggiunti, modificati o tolti | 30 giorni |

La pulizia gira ogni notte. Senza Prometheus né Node Exporter: un solo database da tenere, e bastano questi numeri.

La prima lettura dopo un riavvio del server (`bootId` diverso, o contatori più bassi) non dà CPU e rete: resta un vuoto
nel grafico, non uno zero. Lo stesso per i minuti in cui il server non rispondeva.

**Grafici.** Periodi: 1 ora, 6 ore, 24 ore (iniziale), 7 giorni, 30 giorni. Il database raggruppa i valori in al massimo
360 punti e restituisce media e massimo. La linea mostra la media, il passaggio del mouse anche il massimo: su 30 giorni
la sola media nasconderebbe i picchi. Orari nel fuso del browser.

### 5.3 Quando qualcosa è "da controllare"

| Situazione | Come appare |
|---|---|
| Server con due letture fallite di seguito | Rosso, "Non risponde da…" contato dall'ultimo contatto; ultimi valori in grigio con l'orario; container "Sconosciuto" |
| Nessuna lettura riuscita da più di 3 minuti, senza due fallimenti di seguito (pannello appena riavviato o raccolta ferma) | Rosso, "Non letto da…" contato dall'ultimo contatto, senza dare la colpa al server; ultimi valori in grigio con l'orario; container "Sconosciuto" |
| Chiave dell'host cambiata | Rosso, "L'identità del server è cambiata". Il pannello smette di collegarsi finché non si riconferma l'impronta |
| Docker non risponde | Rosso sul server; misure normali |
| Container `unhealthy`, oppure fermo con riavvio `always`/`unless-stopped`, oppure fermo con uscita diversa da 0 | Rosso, con da quando |
| `restartCount` aumentato negli ultimi 10 minuti, o stato `restarting` | Rosso, "Si riavvia da solo", anche se in quel momento risulta attivo |
| Container fermo con riavvio `no` o `on-failure` ed uscita 0 | Grigio, "Terminato" |
| Container appena partito, controllo in corso | Neutro, "In avvio" |
| Script vecchio | Avviso, non rosso: "Rilancia l'installatore" |

"Da quando" lo calcola il pannello al cambio di stato, perché Docker conserva solo gli ultimi controlli. Un container
eliminato sparisce dall'elenco senza avviso: in questa tappa il pannello non sa quali dovrebbero esserci.
Il titolo della panoramica riassume: "Tutto in ordine", "Un container da controllare", "apps-01 non risponde".
CPU, RAM e disco alti non diventano rossi in questa tappa: le soglie arrivano con gli avvisi.

### 5.4 Aggiungere un server

1. L'utente indica nome, indirizzo (IPv4, IPv6 o nome host), porta SSH, come gira Docker, ruolo (`apps` o `read-only`) e,
   per `apps`, la cartella: valore proposto `/srv/apps`, percorso assoluto, senza `..`, mai una cartella di sistema.
2. Apre la guida su GitHub, scarica l'installatore della stessa versione del pannello e lo lancia con `sudo`.
3. L'installatore chiede la **riga di configurazione**, che il pannello mostra con un pulsante per copiarla. Contiene solo la
   chiave pubblica e le scelte del punto 1. L'installatore la legge come dati, controlla ogni campo, non la esegue mai e
   mostra un riepilogo da confermare. Alla fine stampa l'impronta ed25519 del server.
4. L'utente preme **Verifica collegamento**. Il pannello legge la chiave dell'host con `ssh-keyscan`, prova `status`
   accettando solo quella chiave e mostra l'impronta. Nessun tentativo automatico: le versioni recenti di OpenSSH bloccano
   per un po' gli indirizzi che falliscono più volte.
5. L'utente confronta le due impronte e conferma. Da quel momento la chiave è fissata e parte la raccolta.

Dal dettaglio di un server: **Nuova riga di configurazione** (cambia ruolo, Docker o cartella, o aggiorna lo script; lo
storico resta), **Modifica** (nome, indirizzo, porta; se la chiave dell'host è diversa si riconferma l'impronta) e **Togli
server** (cancella anche lo storico, chiede conferma, ricorda di lanciare `sudo sidus-setup --remove`).

Il server su cui gira il pannello si aggiunge allo stesso modo.

### 5.5 Accesso

- Un solo account. Prima nome utente e password, poi, solo se sono giusti, il codice a 6 cifre. Così è chiaro che cosa
  correggere; in cambio, chi prova delle password sa quando ne trova una giusta. La sessione si apre solo con tutti e
  tre, ricontrollati insieme. TOTP standard (RFC 6238), funziona con le app comuni. *(Cambiato il 31 dicembre 2026:
  prima erano nella stessa pagina, con un solo errore per tutti e tre.)*
- **Primo accesso:** se non c'è un account, il pannello scrive nei log un codice monouso, così chi trova la pagina per primo
  non può impossessarsi del pannello. La pagina chiede il codice, poi nome e password (almeno 12 caratteri), mostra il QR e
  attiva tutto solo dopo un codice corretto.
- **Telefono o password persi:** nessun recupero via email. Un comando sul server cancella account e sessioni; al riavvio si
  ripete il primo accesso. Server e storico restano.
- Il segreto TOTP è cifrato nel database con una chiave che sta nel `.env`: una copia del database da sola non basta per
  generare i codici. Un codice già usato non vale una seconda volta.
- Sessione di 12 ore dall'ultima attività. Cookie `HttpOnly`, `Secure`, `SameSite=Lax`; protezione CSRF attiva.
  L'aggiornamento automatico della pagina **non conta** come attività, altrimenti una scheda aperta non scadrebbe mai.
- Limiti **nell'app**, perché il proxy cambia da un'installazione all'altra: 5 tentativi falliti in 15 minuti per indirizzo
  IP. In più, 5 codici sbagliati di seguito con password giusta bloccano ogni accesso per 15 minuti e restano nel registro.
  La guida spiega come far arrivare il vero indirizzo IP attraverso il proxy.
- Tutto richiede l'accesso, tranne la pagina di accesso, il primo accesso e il controllo di salute.

### 5.6 Schermate e lingue

Disegnate: panoramica, dettaglio server, server in sola lettura, server che non risponde, aggiungi server.
Da costruire nello stesso stile: accesso, primo accesso con QR, panoramica senza server (invita ad aggiungerne uno),
modifica server, conferma "Togli server" e **Attività**, l'elenco degli ultimi 30 giorni.

Inglese e italiano dal primo giorno: aggiungere le traduzioni dopo vorrebbe dire ritoccare ogni schermata. La lingua
iniziale è quella del browser. Tema chiaro, utilizzabile da telefono, WCAG 2.2 AA. I dati si aggiornano da soli ogni 30
secondi, con l'orario dell'ultimo aggiornamento sempre visibile.

## 6. Installazione e pubblicazione

- Ogni versione pubblica un'immagine su GHCR (amd64 e arm64), un `compose.yaml` e un `.env.example`. Installare vuol dire
  scaricare i due file, compilare il `.env` e lanciare `docker compose up -d`.
- Il pannello ascolta di base solo su `127.0.0.1`; indirizzo e porta si cambiano nel `.env`.
- Aggiornare vuol dire backup del database, versione nuova nel `.env`, `docker compose up -d`. Le migrazioni partono da
  sole. Il pannello non aggiorna sé stesso.
- Limiti di memoria iniziali: 768 MB per l'app e 256 MB per il database. Sono stime, da misurare.
- Versioni secondo SemVer. Le modifiche che richiedono di rilanciare l'installatore sono scritte nelle note di rilascio.
- Nel repo pubblico non c'è nessun deploy verso server reali: anche l'installazione di chi lo sviluppa segue la guida.
- **Documenti pubblici, in inglese:** README, guida d'installazione, guida per aggiungere un server, backup e ripristino,
  dati personali trattati (nome utente e indirizzi IP), `SECURITY.md` con un canale privato per segnalare problemi.
- **Licenza:** AGPL-3.0 (solo la versione 3), scelta dall'utente.

**Se il pannello si spegne.** Non può avvisare della propria morte. La guida consiglia un controllo esterno sul suo indirizzo
di salute e, per ogni server, un segnale periodico a un servizio come healthchecks.io.

## 7. Verifiche

**Automatiche**
- Installatore e script su ogni sistema della sezione 3, con `sshd` vero: Docker normale, rootless e assente (Docker finto,
  salvo una prova con quello vero); secondo lancio; `--remove`; comandi non previsti rifiutati; riga di configurazione
  malformata o con comandi dentro; nessuna variabile d'ambiente in uscita.
- **Nessuno chiuso fuori:** con e senza `AllowUsers`, con `AllowGroups`, senza `Include` e con configurazione non valida, un
  altro utente entra prima e dopo l'installazione e la rimozione.
- Dal pannello agli stessi sistemi: aggiunta completa, chiave dell'host cambiata, tempo scaduto, risposta non valida.
- Calcoli: CPU e rete tra due letture, riavvio, vuoti, raggruppamento, regole della tabella 5.3.
- Accesso: esempi ufficiali della RFC 6238, codice riusato, limiti, scadenza, percorsi non autorizzati.
- Interfaccia: titolo della panoramica, valori vecchi in grigio, modulo "Aggiungi server", testi completi nelle due lingue,
  accessibilità.

**A mano: la tappa è finita quando**
1. su server veri, uno con Docker normale e uno rootless, i valori coincidono con `free`, `df` e `docker ps`;
2. fermando un container di prova, entro due minuti appare in rosso;
3. bloccando la chiave su un server, questo appare come non raggiungibile;
4. dalla chiave del pannello non si ottiene una shell;
5. senza telefono non si entra, e il ripristino dal server funziona;
6. dopo una settimana la memoria resta nei limiti;
7. qualcuno che non ha partecipato al progetto lo installa e aggiunge un server seguendo solo la guida.

## 8. Chi ha deciso cosa

**L'utente:** costruirlo; progetto per tutti, non legato a una configurazione; quattro tappe e il loro ordine; script via
SSH; installatore lanciato a mano; accesso da ovunque con password e 2FA; container visibili su ogni server; cartella
impostabile per server; nessuna manutenzione del sistema operativo.

**Proposte mostrate all'utente, da confermare con questo documento:** installatore da GitHub; un solo account; tema scuro
più avanti; misure in PostgreSQL senza Prometheus; sessione di 12 ore; ruolo in sola lettura; cartella salvata sul server;
script non aggiornabile dal pannello; conferma dell'impronta.

**Scelte nuove di questo documento, da controllare:** inglese e italiano dal primo giorno; documenti pubblici in inglese;
sistemi provati; fino a 20 server; Docker facoltativo; nessun deploy dal repo pubblico; primo accesso con codice nei log;
ripristino cancellando l'account; blocco di 15 minuti dopo 5 codici sbagliati; regole della tabella 5.3; una lettura al
minuto e rosso dopo due fallimenti; pagina Attività; chiave SSH fuori dal backup; Bash per lo script; limiti di memoria.

**Lasciato a chi costruisce:** nomi di classi ed endpoint, libreria per grafici e QR, dettagli grafici delle schermate non
disegnate, formato esatto della riga di configurazione, algoritmo di cifratura (standard e autenticato).

## 9. Direzione per le tappe successive

Non si costruisce ora; serve a non chiudere strade.

- Un'app si basa su **immagini Docker** già pubblicate, proprie o di terzi. La sua scheda contiene: nome, server, immagine e
  versione, Compose, valori, cosa salvare nel backup, indirizzo e porta. Il pannello non compila codice.
- Il Compose nasce dalla sola immagine, da un modello o da un testo incollato; il primo modello è "App web + PostgreSQL" e ogni Compose si può salvare come modello.
- Creazione: dove, cosa, valori (modulo ricavato dalle variabili del Compose, password generabili, porta proposta),
  controllo, avvio con log in diretta, dati da inserire nel proprio proxy. DNS e proxy restano a mano.
- Se il primo avvio fallisce, l'app si ferma ma file e log restano, per correggere e riprovare. Nessun dato cancellato.
- I Compose sono controllati dal pannello **e di nuovo dallo script sul server**: rifiutati contenitori privilegiati,
  accesso al socket di Docker, cartelle fuori da quella dell'app, porte pubbliche, versioni non fissate come `latest`. Con
  Docker di root questi controlli contano ancora di più.
- Le password non restano nel pannello: si inseriscono e lo script le scrive nel `.env` del server.
- **Backup di un'app: proposta da confermare nella seconda tappa.** Si indica *cosa* salvare (servizio e tipo del database,
  volumi, cartelle) e a che ora; lo script sul server sa come farlo. Destinazione e password del backup si impostano una volta per
  server. Per casi particolari si può scegliere uno script già presente sul server, messo lì da un amministratore: il
  pannello non deve poter inviare script, altrimenti chi lo viola esegue comandi qualsiasi. Senza backup, il pannello lo
  dice chiaramente.
- Gli aggiornamenti partono solo con un pulsante: prima backup, poi versione nuova con controllo di salute, e ritorno
  automatico alla precedente se fallisce. Se il collegamento cade, lo script finisce da solo e conserva l'esito.
- Il repository di un'app deve solo pubblicare un'immagine con un numero di versione.
- Per le operazioni che modificano, valutare se richiedere di nuovo il codice a 6 cifre.

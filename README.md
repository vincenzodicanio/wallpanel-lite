# WallPanel Lite

App Android leggera e senza dipendenze esterne per usare un tablet come pannello a muro
(kiosk) in ambiente Home Assistant o, più in generale, come display sempre accesso con
screensaver meteo.

**Versione:** 2.6 · **Pacchetto:** `xyz.wallpanel.lite` · **minSdk:** 23 (Android 6.0+) ·
**targetSdk:** 36 (Android 16)

> Progetto **indipendente** ispirato a [WallPanel](https://github.com/alx-uta/wallpanel-android).
> Non è un fork ufficiale e non è affiliato a WallPanel. Il codice è stato scritto da zero
> in Java puro e non riutilizza file sorgente del progetto originale (vedi
> [Fonti, crediti e licenze](#fonti-crediti-e-licenze)).

---

## Funzionalità

- **Rilevamento movimento con fotocamera frontale** tramite Camera2: frame a bassa
  risoluzione, griglia di luminanza 16×12 con compensazione dell'esposizione automatica,
  filtro anti-falso-positivo e sensibilità regolabile da 1 a 10.
- **Sveglia dello schermo al movimento** quando il display è spento, poi apre l'app scelta.
- **Screensaver a pieno schermo** dopo un timeout configurabile (5–3600 s, default 60 s):
  - orologio 24h e data localizzati sulla **sinistra**,
  - meteo del giorno sulla **destra** (icona, temperatura, condizioni, min/max, percepita),
  - **previsioni dei 3 giorni successivi** in fondo allo schermo, con testo ingrandito
    (giorno, icona, max/min, condizioni, mm pioggia),
  - **pagina web facoltativa** (solo HTTPS) sotto orologio e meteo al posto delle
    previsioni, oppure **a tutto schermo** al posto dell'intero contenuto,
  - leggera deriva orizzontale/verticale anti burn-in,
  - uscita al movimento o a un tocco; con una pagina web impostata il tocco attende
    2 secondi prima di uscire.
- **Ritardo uscita movimento** configurabile (0–3600 s, default 0): applicato solo al
  movimento rilevato dalla fotocamera mentre lo screensaver è visibile.
- **Lingua italiana e inglese**: scelta al primo avvio, modificabile in qualsiasi momento
  dalle impostazioni.
- **Splash screen PayPal** senza timer all'avvio, con pulsante «No grazie», e link
  `https://paypal.me/vincenzodicanio` nella sezione donazioni delle impostazioni.
- **Apertura dell'app selezionata** all'uscita dallo screensaver (oppure Home se non
  configurata).
- **Foreground service** con tipo `camera` e notifica persistente; il servizio sopravvive
  alla chiusura dell'activity.
- **Opzione «Mantieni lo schermo acceso»** fino allo spegnimento manuale.
- **Diagnostica integrata** nelle impostazioni (ultimi eventi: timer, movimento, aperture).
- **Zero dipendenze esterne**: niente AndroidX, Kotlin, Gradle, librerie di terze parti.
  Solo API del framework Android e un `build.sh` basato su `aapt2` / `javac` / `d8` / `apksigner`.

## Installazione

Scarica l'ultimo `WallPanelLite.apk` dalla pagina **Releases** di questo repository e
installalo sul tablet consentendo l'installazione da origini sconosciute.

Se l'APK viene compilato localmente, si trova in `WallPanelLite.apk` nella cartella del
progetto:

```bash
adb install -r WallPanelLite.apk
```

> L'APK è firmato con una chiave release locale (non debug). Per aggiornamenti futuri
> conserva la stessa chiave di firma, altrimenti Android richiede di disinstallare la
> versione precedente.

## Primo avvio e permessi

Al primo avvio scegli la lingua (**Italiano** o **English**), poi puoi chiudere lo splash
PayPal con **No grazie**. Nella sezione **Permessi e affidabilità** concede:

| Permesso | Perché serve |
|---|---|
| **Fotocamera** | Rilevare il movimento con la fotocamera frontale. |
| **Notifiche** | Mostrare la notifica del foreground service (Android 13+). |
| **Visualizza sopra altre app** | Obbligatorio: consente di mostrare lo screensaver e aprire l'app scelta quando WallPanel Lite è in background. |
| **Ottimizzazione batteria disattivata** | Evita che il sistema fermi il servizio quando lo schermo è spento. Il pulsante apre l'elenco di sistema: seleziona *WallPanel Lite → Non ottimizzare*. |

Poi imposta:

1. lingua dell'app (Italiano / English);
2. sensibilità del movimento (1–10, default 5);
3. timeout dello screensaver in secondi (default 60);
4. ritardo di uscita al movimento (default 0 = immediato);
5. pagina web facoltativa nello screensaver (URL completo `https://…`) e relativa opzione
   **A tutto schermo**;
6. app da aprire al risveglio (elenco delle app avviabili installate);
7. città per il meteo (ricerca manuale);
8. mostra schermo (opzionale), salva e premi **Avvia servizio**.

L'app **non** chiede il permesso di posizione: vengono salvate solo le coordinate della
città cercata. Non avvia il servizio al boot: l'avvio è manuale dal pulsante nell'app.

## Come funziona

- `MotionService` è un foreground service (`foregroundServiceType="camera"`) che tiene
  aperta la fotocamera frontale alla risoluzione YUV più bassa disponibile, analizza un
  frame ogni 3 e confronta la griglia di luminanza con il frame precedente.
- Il timer dello screensaver parte dalla chiusura delle impostazioni o dall'uscita dallo
  screensaver. Mentre l'app selezionata è aperta il movimento **non** rimanda il timer:
  allo scadere parte lo screensaver; il movimento successivo lo chiude e riapre l'app.
- Lo schermo viene svegliato con un breve `SCREEN_BRIGHT_WAKE_LOCK | ACQUIRE_CAUSES_WAKEUP`;
  l'avvio di activity in background usa il permesso `SYSTEM_ALERT_WINDOW`.
- Un watchdog riarma il timer se per qualsiasi motivo venisse perso.
- Lo screensaver chiude tramite broadcast interno e ricarica il meteo ogni 30 minuti,
  mostrando l'ultimo dato in cache se la rete non è disponibile.
- Se è impostata una pagina web, lo screensaver la carica in un `WebView` (JavaScript e
  DOM storage abilitati, solo HTTPS) e nasconde le previsioni; in modalità **A tutto
  schermo** sostituisce orologio, meteo e previsioni. Il tocco esce dopo 2 secondi; senza
  pagina web esce subito. Il ritardo configurabile per il movimento si applica solo alla
  fotocamera e non al tocco.

## Note e limiti

- Disattiva il blocco schermo con PIN/pattern (usa «Scorri» o nessun blocco): le app di
  terze parti non possono apparire sopra un lockscreen sicuro.
- Alcune ROM OEM possono sospendere l'accesso alla fotocamera a schermo spento: il
  risveglio al movimento da display spento va verificato sul dispositivo specifico.
- Il meteo richiede connessione Internet; senza rete lo screensaver mostra l'ultimo dato
  salvato.
- La pagina web nello screensaver richiede connessione Internet e un indirizzo HTTPS
  completo; il contenuto e la disponibilità del sito dipendono da servizi esterni.
- Il timeout è un timer dall'ultima apertura dell'app/screensaver, non un timer di
  inattività basato sul movimento.
- Il progetto non include avvio automatico al boot né configurazione remota via MQTT/HTTP.
- Se Google Play Protect mostra un avviso per app installate fuori dal Play Store, scegli
  «Installa comunque» / «Ulteriori dettagli → Installa senza controlli».

## Compilazione

Requisiti: **JDK 17**, **Android SDK** con piattaforma `android-36` e build-tools
`36.0.0` (`aapt2`, `d8`, `apksigner`), `bash`, `zip`, `keytool`. Non serve Gradle.

```bash
bash build.sh
```

Lo script:

1. compila le risorse con `aapt2 compile` / `aapt2 link`;
2. compila i sorgenti Java con `javac` (target 8, Android jar come bootclasspath);
3. genera `classes.dex` con `d8 --release`;
4. impacchetta e firma `WallPanelLite.apk` con `apksigner` (v1 + v2 + v3).

Il path di JDK e SDK viene cercato automaticamente; si può forzare con `JAVA_HOME` /
`ANDROID_HOME`. In assenza di `release.keystore`, lo script ne genera uno locale
(`alias wallpanel`, password `wallpanel`). Per firmare con una chiave propria:

```bash
WP_KEYSTORE=/percorso/chiave.jks WP_KEYSTORE_PASS=segreta WP_KEYSTORE_ALIAS=miachiave bash build.sh
```

`release.keystore`, `*.apk`, `build/` e `*.idsig` sono esclusi da `.gitignore`: non
pubblicarli nel repository. Per una release GitHub allega l'APK alla pagina **Releases**
e conserva la chiave di firma in un luogo sicuro.

## Struttura del progetto

```text
wallpanel-lite/
├── app/
│   ├── AndroidManifest.xml
│   ├── res/
│   │   ├── layout/activity_main.xml        impostazioni
│   │   ├── layout/activity_screensaver.xml  orologio, meteo, previsioni, web
│   │   ├── drawable/                       sfondi, pulsanti, icone XML
│   │   ├── values/                         colori, stili, stringhe (italiano)
│   │   └── values-en/                      stringhe inglesi
│   └── src/xyz/wallpanel/lite/
│       ├── App.java                        canale notifiche, flag di stato
│       ├── Diag.java                       buffer diagnostico locale
│       ├── Language.java                   selezione lingua IT/EN
│       ├── LanguageActivity.java           scelta lingua al primo avvio
│       ├── MainActivity.java               impostazioni, permessi, app, città
│       ├── MotionDetector.java             differenza griglia luminosa 16×12
│       ├── MotionService.java              camera, timer, wake lock, avvio app
│       ├── Prefs.java                      chiavi SharedPreferences
│       ├── ScreensaverActivity.java        UI screensaver, meteo e WebView
│       ├── SplashActivity.java             splash PayPal senza timer
│       └── Weather.java                    MET Norway + Nominatim + cache
├── build.sh                                build APK senza Gradle
├── LICENSE                                 Apache License 2.0
└── README.md
```

## Fonti, crediti e licenze

### Ispirazione

- **WallPanel** — [alx-uta/wallpanel-android](https://github.com/alx-uta/wallpanel-android)
  (repository usato come riferimento per l'idea di pannello kiosk per Home Assistant).
- **WallPanel originale** — [WallPanel-Project/wallpanel-android](https://github.com/WallPanel-Project/wallpanel-android)
  di *quadportnick*, con il contributo di *TheTimeWalker* e *ThanksMister*; documentazione
  su [wallpanel.xyz](https://wallpanel.xyz/).
- WallPanel Lite è un'implementazione indipendente: nessun sorgente, layout o asset del
  progetto WallPanel è stato copiato. Il nome è usato solo a scopo descrittivo.

### Dati e servizi esterni

- **Meteo:** [MET Norway](https://www.met.no/) — Weather API *Locationforecast 2.0*
  ([documentazione](https://api.met.no/weatherapi/locationforecast/2.0/documentation)).
  Dati sotto licenza **CC BY 4.0 / NLOD 2.0**, utilizzo commerciale consentito; crediti
  mostrati nello screensaver e nelle impostazioni: «Dati meteo: MET Norway · CC BY 4.0».
- **Ricerca località:** [OpenStreetMap Nominatim](https://nominatim.openstreetmap.org/).
  Dati © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), licenza
  **ODbL**; credito mostrato nelle impostazioni. Le richieste avvengono solo su ricerca
  manuale dell'utente.
- Gli avvisi di copyright e le condizioni d'uso dei due servizi sono riportati anche nel
  codice (`Weather.java`). Per una distribuzione pubblica imposta un contatto reale nella
  costante `USER_AGENT` di `Weather.java`.

### Piattaforma e strumenti

- **Android Open Source Project** — API del framework Android (Camera2, Service,
  Notification, WindowManager, SharedPreferences, `HttpURLConnection`, `org.json`).
- **OpenJDK 17** — compilazione, `keytool`.
- **Android SDK Build-Tools 36.0.0** — `aapt2`, `d8`, `apksigner`.
- **Emoji Unicode**: le icone meteo sono caratteri emoji renderizzati dal font di sistema
  Android; non sono inclusi asset grafici di terze parti.
- Tutte le risorse grafiche (`res/drawable/*.xml`) sono create per questo progetto.

### Licenza

Il codice di WallPanel Lite è distribuito sotto **Apache License 2.0** — vedi
[LICENSE](LICENSE). Le licenze dei dati e dei servizi esterni (MET Norway CC BY 4.0 /
NLOD 2.0, OpenStreetMap ODbL) restano distinte e valgono per i rispettivi dati.

# PaccoTrack — App Android Tracciamento Pacchi

App Android nativa sviluppata in **Kotlin + Jetpack Compose (Material 3)** per monitorare tutti i pacchi in arrivo da diversi corrieri italiani e internazionali, con ordinamento prioritario intelligente e notifiche in background.

## Funzionalità principali

- **Ordinamento intelligente per consegna (`ParcelPriorityComparator`)**: mette sempre in cima alla schermata **In arrivo** i pacchi **In consegna**, seguiti da quelli **Pronti per il ritiro (Locker/Punto ritiro)**, eventuali **Eccezioni/Giacenze** e poi gli altri pacchi ordinati per **data di consegna stimata più vicina**.
- **Suggerimento automatico dei corrieri (`CourierDetector`) e loghi ufficiali offline**: riconosce in tempo reale i corrieri compatibili con icone ufficiali ad alta risoluzione per **Poste Italiane/SDA, BRT, GLS Italy, DHL, UPS, FedEx, InPost, Amazon Logistics, TNT, DPD, Cainiao/AliExpress e Poste Internazionali (UPU)**.
- **Importazione ordini da Amazon.it (`AmazonImportScreen`)**: login diretto su `amazon.it` via WebView (cookie locali sul telefono, nessuna password salvata dall'app) per leggere e importare/aggiornare automaticamente gli ordini in arrivo con stato, data ETA italiana e link diretto, più connettore diretto per **Amazon Shipping Italia** (`track.amazon.it`).
- **Scansione codice a barre / QR**: fotocamera integrata con **CameraX + ML Kit Barcode Scanning** e torcia.
- **Incolla rapido dagli appunti**: riconosce ed estrae automaticamente codici tracking anche all'interno di SMS o email copiati negli appunti.
- **Archivio separato**: tab dedicato per i pacchi consegnati/archiviati, con archiviazione automatica configurabile alla consegna.
- **Ricerca, filtri, ETA manuale e note personalizzate**: filtra per stato o corriere, imposta una data di consegna stimata o un link tracking personalizzato e assegna nome/note a ogni spedizione.
- **Aggiornamento automatico all'apertura e in background (`WorkManager`)**: aggiorna automaticamente tutti i pacchi attivi ogni volta che apri l'app (con cooldown anti-spreco di 2 minuti, disattivabile da *Impostazioni*) e li controlla periodicamente in background (15 min – 12 ore o spento), inviando notifiche Android con canali dedicati (*In consegna / Pronto al ritiro / Consegnato*), deep-link diretto al dettaglio del pacco e silenziamento per singolo pacco.
- **Aggiornamenti automatici dell'app in-app (`AppUpdateManager`)**: controlla automaticamente all'apertura le nuove release su GitHub, scarica l'APK con barra di avanzamento e avvia l'installazione guidata.
- **Architettura modulare dei provider di tracking**:
  - **API Aggregatore**: connettori pronti per **17TRACK API v2.2** e **Ship24 API v1** (configurabili da *Impostazioni*).
  - **Connettori Diretti**: adattatori modulari per endpoint pubblici (Poste Italiane, InPost, GLS Italy, Amazon Shipping Italia) + link rapido al tracking ufficiale del corriere.

## Requisiti e Build

- Android Studio Ladybug+ / JDK 17+ / Android SDK 35 (`minSdk 26`, `targetSdk 35`)

```bash
# Eseguire i test unitari
./gradlew testDebugUnitTest

# Generare l'APK debug installabile
./gradlew assembleDebug
```

L'APK generato si trova in `app/build/outputs/apk/debug/app-debug.apk` ed è inoltre compilato automaticamente ad ogni push tramite GitHub Actions (`.github/workflows/android-build.yml`, scaricabile come artifact `PaccoTrack-debug-apk`).

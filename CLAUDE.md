# FireHub — istruzioni per Claude

App Android per Amazon Fire TV Stick. Il proprietario la gestisce chiedendo modifiche a Claude.

## Due tipi di modifica
1. **Solo config.json** (riquadri, colori, titolo, messaggio, meteo): fai commit su `main`.
   Nessuna ricompilazione: la Fire Stick scarica il file da raw.githubusercontent.com
   ogni 10 minuti o quando si preme "Aggiorna configurazione" (la cache di GitHub può ritardare ~5 min).
2. **Codice** (`app/`): fai commit su `main` → GitHub Actions compila e pubblica la release
   `build-N` con `FireHub.apk`. All'avvio l'app propone l'aggiornamento.

## Schema config.json
- `title`, `message`: testi in alto.
- `theme`: `background`, `accent`, `text` (colori #RRGGBB).
- `weather` (facoltativo): `{ "city": "...", "lat": 0.0, "lon": 0.0 }` (Open-Meteo, senza chiave).
- `rows[]`: `{ "title": "...", "tiles": [ ... ] }`.
- Riquadro: `label`, `subtitle` (facoltativo), `color`, e UNA azione:
  - `package`: nome pacchetto Android dell'app da aprire (l'utente li legge da "App installate");
  - `url`: apre il link nel browser (Silk);
  - `action`: `refresh` | `update` | `apps` | `settings`.

La riga "Sistema" è sempre aggiunta dall'app. Tieni config.json JSON valido: un errore lo fa ignorare.
Non mettere link a contenuti pirata.

## Note tecniche
Java puro, nessuna libreria AndroidX. minSdk 22 (Fire OS 5), target 34.
Firma con `app/keystore/firehub.jks` (password `firehub`): non cambiarla, o gli aggiornamenti falliscono.

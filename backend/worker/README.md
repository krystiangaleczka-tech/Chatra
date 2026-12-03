# Chatra HD na Cloudflare Workers

Port pilota FastAPI (`backend/`) na Cloudflare Workers z jednym Durable Object i SQLite. Kontrakt HTTP, podpisy `CHATRA-HD-1`, limity, retencja i strona linku `/r/` są takie same jak w pilocie. Klient Androida nie wymaga zmian kodu: wystarczy adres Workera w `chatraBackendOrigin`.

| Element | Pilot FastAPI | Worker |
| --- | --- | --- |
| Baza | Plik SQLite WAL | SQLite w Durable Object `HdStore`, jurysdykcja `eu` |
| Transakcje | `BEGIN IMMEDIATE` | `transactionSync`, ten sam podział na transakcje |
| Podpis ECDSA, AES-GCM | `cryptography` | WebCrypto |
| SHA-256, HMAC | `hashlib`, `hmac` | `node:crypto` (`nodejs_compat`) |
| Sprzątanie co 5 min | Pętla w procesie | Cron Trigger |
| Push FCM co 5 s | Pętla w procesie | Alarm Durable Object po każdym nowym zdarzeniu |
| Monitoring `health.py` | Kod wyjścia 2 | Log `health_alert` w Workers Logs przy każdym cronie |
| Bariera `restore.py` | Skrypt na kopii | `POST /__admin/restore-barrier` z `CHATRA_ADMIN_TOKEN` |

## Pierwsze wdrożenie

Wymaga darmowego konta Cloudflare. Konto Twilio jest potrzebne do kodów OTP, bez niego aktywacja HD zwraca 503.

```sh
cd backend/worker
npm ci
npx wrangler login
npx wrangler secret put CHATRA_SECRET_HEX      # python3 -c 'import secrets; print(secrets.token_hex(32))'
npx wrangler secret put CHATRA_TWILIO_SERVICE  # VA… z Twilio Verify
npx wrangler secret put CHATRA_TWILIO_KEY
npx wrangler secret put CHATRA_TWILIO_SECRET
npm run deploy
```

Wynik wdrożenia podaje adres `https://chatra-hd.<konto>.workers.dev`. Zbuduj z nim aplikację:

```sh
cd android
./gradlew :app:assembleFullRelease -PchatraBackendOrigin=https://chatra-hd.<konto>.workers.dev -PchatraHdPilot=true
```

Staging ma osobną nazwę, bazę i sekrety: `npm run deploy:staging` oraz `npx wrangler secret put … --env staging`.

Opcjonalnie:

- FCM: `CHATRA_FIREBASE_PROJECT` w `[vars]` i sekret `CHATRA_FCM_SERVICE_ACCOUNT` (JSON konta usługi z rolą wysyłania FCM).
- Pro: `CHATRA_PLAY_PRODUCT` w `[vars]` i sekret `CHATRA_PLAY_SERVICE_ACCOUNT` (konto z uprawnieniem zakupów w Play Console).
- Bariera po odtworzeniu kopii: sekret `CHATRA_ADMIN_TOKEN` (co najmniej 32 znaki).

Nie zmieniaj `CHATRA_SECRET_HEX` przy zachowanych danych. Numer routingu jest zaszyfrowany kluczem z niego pochodnym. Rotacja wymaga bariery i ponownej aktywacji, tak jak w pilocie.

## Plan Free i limity

| Limit planu Free | Zużycie HD |
| --- | --- |
| 100 tys. żądań dziennie | Transfer 38 MB to ok. 300 żądań (porcje 256 KiB w obie strony) |
| 10 ms CPU na żądanie Workera | Worker tylko przekazuje bajty; podpis i skróty liczy Durable Object |
| 5 GB danych Durable Objects | Pilot ogranicza aktywne dane do 2 GiB |
| 100 tys. zapisanych wierszy dziennie | Ok. 5 wierszy na porcję |

Jurysdykcję `eu` sprawdź po pierwszym wdrożeniu. Jeżeli plan jej nie obsługuje, ustaw `CHATRA_JURISDICTION = ""`. Lokalizacja nie jest wtedy gwarantowana.

Point-in-time recovery Durable Objects przywraca usunięte dane HD i odwołane linki. Po każdym takim odtworzeniu wywołaj barierę:

```sh
curl -X POST -H "Authorization: Bearer $CHATRA_ADMIN_TOKEN" https://chatra-hd.<konto>.workers.dev/__admin/restore-barrier
```

## Testy

```sh
cd backend/worker && npm run dev -- --ip 127.0.0.1    # osobny terminal
cd backend && CHATRA_WORKER_URL=http://127.0.0.1:8787 .venv/bin/python -m pytest -q test_worker_contract.py
```

Środowisko `test` przyjmuje zegar z nagłówka `X-Test-Clock`, kod OTP `123456`, atrapę Play i ścieżki `/__test/*`. Worker odrzuca tryb testowy poza localhost. Wdrożenia `default` i `staging` nie mają tych ścieżek.

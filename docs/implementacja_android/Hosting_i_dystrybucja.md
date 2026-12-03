# Hosting backendu HD i dystrybucja aplikacji

Rozpoznanie z 3.12.2026. Chatra działa bez serwera: SMS, MMS, harmonogram, wyszukiwanie, kosz, galeria i wygląd są lokalne. Serwer potrzebny jest tylko dla Chatra HD (oryginały zdjęć przez internet, link dla odbiorcy bez aplikacji) i weryfikacji zakupu Pro. Ceny i limity pochodzą z oficjalnych stron dostawców i mogą się zmienić.

## Co musi działać po stronie serwera

| Element | Obecna implementacja | Wymaganie hostingu |
| --- | --- | --- |
| API HD i strona linku `/r/` | Python 3.12, FastAPI, SQLite WAL, porcje 256 KiB w bazie | HTTPS, trwały zapis, sprzątanie co 5 min |
| Limity pilota | 25 MiB na plik, 50 MiB na transfer, 2 GiB globalnie, pliki 7 dni | Kilka GB miejsca, ruch wychodzący bez opłat |
| OTP numeru | Twilio Verify | Płatne za udaną weryfikację; bez dostawcy HD się nie aktywuje |
| Push | FCM HTTP v1 (opcjonalny) | Darmowy projekt Firebase |
| Pro | Google Play Developer API | Konto Google Play |

## Porównanie darmowych opcji

| Opcja | Koszt | Zmiany w kodzie | Plusy | Minusy |
| --- | --- | --- | --- | --- |
| **Cloudflare Workers + Durable Objects (SQLite)** | 0 zł: 100 tys. żądań/dzień, 5 GB danych DO, 100 tys. zapisów wierszy/dzień | Przepisanie backendu na TypeScript (Workers); ten sam kontrakt HTTP i podpisy | Bez serwera do utrzymania, TLS i domena `workers.dev` w cenie, brak opłat za transfer, jurysdykcja UE dla danych, cron do sprzątania | 10 ms CPU na żądanie (wystarcza przy natywnym WebCrypto, nie wystarcza dla Pythona); port i ponowna weryfikacja z Androidem |
| Oracle Cloud Always Free + Cloudflare Tunnel | 0 zł | Brak | Backend działa bez zmian | Limit A1 zmniejszony w 2026 bez ogłoszenia, braki mocy w Frankfurcie, odbieranie „bezczynnych” VM, wymagana karta |
| Google Cloud e2-micro | 0 zł | Brak | Stabilny darmowy VM | Tylko regiony USA (dane poza UE), 1 GB RAM |
| Własny komputer lub Raspberry Pi + Cloudflare Tunnel | 0 zł + prąd | Brak | Pełna kontrola | Dostępność zależy od domu i łącza |
| Hetzner CAX11 (wybór z ADR-002) | ok. 4–6 EUR/mies. | Brak | Niemcy, przewidywalny | Nie jest darmowy |

Python Workers odpadają, bo każde żądanie HD sprawdza podpis ECDSA i SHA-256 porcji, a interpreter Pyodide nie zmieści się w 10 ms CPU darmowego planu. W TypeScript te operacje wykonuje natywne WebCrypto.

## Rekomendacja

**Stan 3.12.2026:** właściciel wybrał Cloudflare. Port jest gotowy w [backend/worker](../../backend/worker/README.md) i zaliczył lokalnie 14 testów kontraktu HTTP pilota, w tym 38,2 MB oryginałów. Do uruchomienia zostały `wrangler login`, sekrety i konto Twilio.

1. **Backend: Cloudflare Workers + Durable Objects z SQLite, jurysdykcja `eu`.** Jeden obiekt Durable Object zachowuje dzisiejszy model jednej bazy SQLite z transakcjami, więc logika z `service.py` przenosi się 1:1. Porcje 256 KiB mieszczą się w limicie wiersza 2 MB. Sprzątanie co 5 minut robi Cron Trigger. Strona `/r/` jest serwowana z tego samego Workera. Jurysdykcję `eu` trzeba potwierdzić na darmowym planie przy pierwszym wdrożeniu; awaryjnie `locationHint: "weur"`.
2. **OTP: Twilio Verify tylko z limitem kosztów.** Szacunek: 0,05 USD opłaty Verify i ok. 0,04–0,05 USD za SMS do Polski, razem ok. 0,10 USD za aktywację HD raz na 90 dni na telefon. Na pilota z kilkoma osobami wystarczy kredyt próbny.
3. **Push: Firebase (plan Spark, 0 zł).** Bez push aplikacja i tak synchronizuje skrzynkę HD ręcznie i okresowo.
4. **Staging bez kosztów:** ten sam Worker z osobnym środowiskiem `staging` w `wrangler.toml`, osobnym sekretem i osobnym projektem Firebase.

Dla porównania: VM bez zmian w kodzie da się uruchomić szybciej, ale darmowe VM w 2026 są niepewne (Oracle) albo poza UE (Google).

## Dystrybucja aplikacji

| Kanał | Koszt | Kiedy |
| --- | --- | --- |
| GitHub Releases + Obtainium | 0 zł | Od razu: podpisany APK, aktualizacje dla testerów |
| Firebase App Distribution | 0 zł | Testy zamknięte z zaproszeniami e-mail |
| Google Play | 25 USD jednorazowo | Publiczne wydanie i zakup Pro przez Play Billing |

Od 2026 Google wdraża weryfikację deweloperów także dla aplikacji instalowanych spoza Sklepu. Egzekwowanie globalnie zaplanowano na 2027. Darmowe konto „limited distribution” dla hobbystów pozwala instalować na ograniczonej liczbie urządzeń (źródła podają 20 albo 50). Do szerokiej dystrybucji potrzebne będzie zweryfikowane konto. Google Play wymaga deklaracji uprawnień SMS. Domyślna aplikacja SMS jest dozwolonym przypadkiem użycia, ale formularz trzeba wypełnić przed publikacją.

## Co jest potrzebne od właściciela

- Konto Cloudflare (darmowe, bez karty) i jednorazowe `wrangler login`.
- Konto Twilio z ustawionym limitem wydatków i regionem PL.
- Projekt Firebase dla FCM (opcjonalnie).
- Klucz podpisu wydania (`keystore.properties`), przechowywany poza repo.
- Konto Google Play przed publicznym wydaniem i włączeniem Pro.

## Źródła

- [Cloudflare Workers – limity](https://developers.cloudflare.com/workers/platform/limits/)
- [Durable Objects – cennik i limity planu Free](https://developers.cloudflare.com/durable-objects/platform/pricing/)
- [Durable Objects – lokalizacja i jurysdykcja](https://developers.cloudflare.com/durable-objects/reference/data-location/)
- [R2 – cennik](https://developers.cloudflare.com/r2/pricing/)
- [Python Workers – zapowiedź i limity](https://blog.cloudflare.com/python-workers-advancements)
- [Oracle Always Free – zasoby](https://docs.oracle.com/iaas/Content/FreeTier/resourceref.htm), [InfoQ: zmniejszenie limitów A1](https://infoq.com/news/2026/07/oracle-cloud-free-tier-limits/)
- [Twilio Verify – cennik](https://www.twilio.com/en-us/user-authentication-identity/pricing/verify), [Twilio SMS Polska](https://www.twilio.com/en-us/sms/pricing/pl)
- [Weryfikacja deweloperów Androida](https://support.google.com/android-developer-console/answer/16561738), [blog Android Developers](https://android-developers.googleblog.com/2026/03/android-developer-verification-rolling-out-to-all-developers.html)

# CH062 Budowanie i utrzymanie

Stan roboczy z 13.11.2026. Kod i konfiguracja w tym raporcie obejmują CH056–CH065 oraz kontynuację CH055. Wyniki wykonań zawiera [raport weryfikacji](CH056_CH065_Wdrozenie_i_weryfikacja.md).

## Odtworzenie lokalne

Wymagane są JDK 17+, Android SDK 37, build-tools 36.1.0, Python 3.12 i Node 22+. Ścieżkę SDK ustawia lokalny `android/local.properties`. Repozytorium zawiera wrapper Gradle i przypięte zależności backendu.

```sh
python3.12 -m venv /tmp/chatra-verification
/tmp/chatra-verification/bin/python -m pip install -r backend/requirements-dev.txt 'Pillow>=12,<15' 'numpy>=2,<3'
/tmp/chatra-verification/bin/python -B scripts/ch055_test_compare.py
python3 -B scripts/ch064_test_verify_apk.py
node scripts/ch002_verify_reference.mjs
cd backend
/tmp/chatra-verification/bin/python -m pytest -q
cd ../android
./gradlew :core:model:test :core:testing:test :core:designsystem:testDebugUnitTest :app:testDemoDebugUnitTest :app:testFullDebugUnitTest :app:assembleDemoDebug :app:assembleFullDebug :app:lintDemoDebug :app:lintFullDebug --max-workers=2
./gradlew :app:assembleFullRelease :app:bundleFullRelease --max-workers=2
```

Na komputerze o ograniczonej pamięci kompilację oraz sesję emulatora uruchamiać kolejno. Przechowywać logi zakończenia i identyfikator źródeł wraz z SHA-256 APK. Zgodność obrazu sprawdzać na zatwierdzonych plikach CH002.

## CI

[Workflow Androida i backendu](../../.github/workflows/chatra-verification.yml) wykonuje testy domeny, UI-modeli, tokenów wyglądu, backendu i OpenAPI, lint obu wariantów, kompilację debug oraz minifikowane APK/AAB release. Sprawdza konfigurację APK, uprawnienia, backup, podpis i wyrównanie bibliotek 64-bitowych. Raport rozróżnia podpisany APK i niepodpisanego kandydata.

Emulator API 36 otrzymuje rolę SMS i uprawnienia w izolowanej sesji runnera, po czym uruchamia testy Room oraz pełny zestaw instrumentalny. Testy operatorów mają osobne argumenty i raportują pominięcie, gdy brak ich warunków uruchomienia. Wyniki zawierają liczbę pominiętych przypadków. Artefakty zawierają raporty JUnit, lint, raport APK, niepodpisane paczki oraz mapowanie R8.

[Workflow fixture](../../.github/workflows/ch006-fixtures.yml) sprawdza źródłowe plansze i testy porównywania obrazów. Zrzuty telefonu powstają przy pomocy `scripts/ch055_capture.py`. Skrypt zapisuje ustawienia początkowe i odtwarza je w `finally`. Do powtórzenia porównania służy `scripts/ch055_compare.py`.

## Staging HD

Konfigurację zmiennych, HTTPS, tożsamości Twilio/Play/FCM i poleceń startowych opisuje [instrukcja backendu](../../backend/README.md). Staging ma własną bazę, sekret, domenę, projekty i odbiorców. Pilot jest aktywowany właściwościami Gradle dla wskazanej domeny. Oferta Play wymaga zgodnego produktu po obu stronach.

Przed udostępnieniem środowiska wykonać pełny zestaw testów backendu, porównać opublikowane OpenAPI, sprawdzić HTTPS i odtworzyć transfer dwóch instalacji z odbiorcą linku. Test obejmuje utratę połączenia, wznowienie, SHA-256, receipt, odwołanie i granice TTL. Wyniki lokalnego TestClient są zapisane oddzielnie od wyników stagingu.

Sekrety trafiają z magazynu operatora do środowiska procesu lub pliku wskazanego przez `CHATRA_SECRET_FILE`. Klucze podpisu aplikacji i hasła są poza repozytorium. Podpisywanie korzysta z istniejącego `android/keystore.properties.example`. Dostęp do ADC obejmuje wyłącznie potrzebne operacje Play i FCM.

## Monitoring i incydent

Co pięć minut uruchamiać `python health.py /path/chatra.sqlite3` w środowisku backendu. Kod wyjścia 2 trafia do monitora operatora. Pola raportu obejmują zaległe usuwanie, opóźniony push, odmowy limitów i liczbę bajtów. Endpointy i logi proxy zachowują konfigurację opisaną w instrukcji backendu.

W razie awarii zatrzymać przyjmowanie nowych uploadów, zachować bazę na szyfrowanym wolumenie i odtworzyć przyczynę na danych syntetycznych. Po poprawce uruchomić testy retencji, idempotencji i autoryzacji oraz sprawdzić stan istniejących transferów. Rekoncyliacja klienta zachowuje rozróżnienie awarii HD i transportu operatora.

## Migracja, wycofanie i odzyskanie

Android używa bazy v7 i jawnych migracji wcześniejszych wersji. Testy `DatabaseTest` sprawdzają preferencje, referencje SMS/MMS i relacje mediów. Aktualizacja aplikacji zachowuje bazę i systemowy provider. Binarium uruchamiane po wycofaniu musi rozumieć bieżący schemat v7. Poprawkę interfejsu można przygotować na bieżącym module bazy. Migracje produkcyjnej historii wymagają odtworzenia na syntetycznej kopii przed wdrożeniem.

Backup prywatnej bazy, kolejki, szkiców, ustawień i powiązań HD jest wyłączony. Reinstalacja odbudowuje indeks z providera, a HD wymaga nowej aktywacji. Za wysyłkę odpowiadają utrwalona operacja i jej potwierdzenia. Nowa instalacja zaczyna z pustą kolejką.

Pilot backendu zachowuje politykę retencji bez snapshotów danych HD. Jeżeli operator odzyska starą kopię, przed wystawieniem jej w sieci uruchamia na tej kopii barierę z `backend/restore.py --invalidate-bindings`. Bariera usuwa odtworzone wiązania, sesje, pliki i linki. Następnie operator wykonuje ponowną aktywację testową i test dostępu. Rotacja głównego sekretu przebiega po zatrzymaniu instancji i wykonaniu tej samej bariery, zgodnie z instrukcją backendu.

Próbne wdrożenie i wycofanie na wskazanym stagingu pozostają do wykonania po udostępnieniu środowiska. Zdalny przebieg CI wymaga opublikowania zmian w repozytorium.

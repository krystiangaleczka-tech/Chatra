# CH056–CH065 Wdrożenie i weryfikacja

Stan roboczy z 13.11.2026 na gałęzi `codex/ch056-ch065`, baza `efc7016`. Partia obejmuje kolejnych dziesięć zadań oraz kontynuację poprawek CH055. Wykonane implementacje i próby opisano poniżej. Formalny odbiór zadań pozostaje częściowy z powodu wskazanych zależności sprzętowych, usługowych i produktowych.

## CH056 Rzeczywista telefonia

Docelowym urządzeniem tej sesji jest Samsung A15 SM-A156B, Android 16/API 36, Orange MCC/MNC 26003, jedna aktywna fizyczna karta SIM. Testy działają w izolowanym pakiecie `app.chatra.qa`. Rola SMS jest nadawana na czas prób i odtwarzana po zakończeniu. Końcowa kontrola potwierdziła przywrócenie Textry oraz poprzednich ustawień czasu wygaszania i utrzymywania ekranu. [Stan przywrócenia](CH056_CH065_Android/a15-session-restoration.json) Skrypt przechowuje plik odzyskania aż do potwierdzonego przywrócenia. Numery przekazane przez właściciela są argumentami uruchomienia. Raporty zawierają SHA-256 treści i identyfikatory operacji. [Inwentaryzacja A15](CH056_CH065_Android/a15-inventory.json)

| Próba A15 | Wynik | Sprawdzony dowód |
| --- | --- | --- |
| Krótki SMS | Zaliczona | SENT, dokładna treść w providerze, jedna próba, DELIVERED |
| SMS Unicode | Zaliczona | SENT, dokładna treść w providerze, jedna próba, DELIVERED |
| Długi wieloczęściowy SMS | Zaliczona | SENT, dokładna treść w providerze, jedna próba, DELIVERED |
| SMS zaplanowany około 70 s naprzód | Zaliczona | SENT po terminie, jedna próba |
| Zdjęcie MMS 160×120 | Zaliczona | Transport operatora, stan SENT i odpowiadający wpis providera MMS |
| Przychodzący SMS kontrolny | Zaliczona 14.11.2026 | Odbiór przez `app.chatra.qa`, dokładna treść, INBOX i jedna kopia |
| Przychodzący MMS | Zaliczona 14.11.2026 | Odbiór przez Chatrę QA, zgodny tekst, jedno czytelne zdjęcie i jedna kopia |

[Podsumowanie telefonii](CH056_CH065_Android/telephony-summary.json), [pierwsza seria](CH056_CH065_Android/a15-outgoing/report.json), [poprawiona próba MMS](CH056_CH065_Android/a15-mms/report.json)

Pierwszy scenariusz MMS pomijał wybór `MediaVariant.Mms`. Walidacja zatrzymała go przed przekazaniem do operatora. Poprawiony scenariusz przeszedł. Wcześniejsza próba odczytu zaplanowanego SMS-a z drugiego telefonu opierała się na błędnym przypisaniu numerów i zakończyła limitem czasu. Zapisano ją jako diagnostykę przygotowania testu. Dalsze testy urządzeniowe po doprecyzowaniu przez właściciela dotyczą wyłącznie A15.

Do pełnego CH056 pozostają inni operatorzy, dwa aktywne SIM, MMS grupowy, roaming, awarie danych/APN i tryb samolotowy. Po stronie zdalnego odbiorcy brak instrumentalnego odczytu wiadomości. Raport doręczenia SMS jest potwierdzony na A15, a MMS ma potwierdzenie wysłania operatora.

## CH057 Alarmy i awarie

Przed ograniczeniem zakresu do A15 wykonano na natywnych alarmach emulatora próby Doze, restartu i force stop. W Doze operacja wykonała jedną próbę. Po restarcie przyszły alarm został odtworzony i anulowany. Po force stop oraz upływie terminu operacja trafiła do `MISSED_NEEDS_DECISION`, z zerową liczbą prób. Fizyczny A15 wysłał zaplanowany SMS po terminie i zachował pojedynczą próbę. Istniejące zestawy domenowe obejmują wyścigi anulowania/edycji i granice spóźnienia. [Doze](CH056_CH065_Android/native-alarm-doze.log), [restart](CH056_CH065_Android/reboot-inspect.log), [force stop](CH056_CH065_Android/force-stop/inspect.log)

Do odbioru pozostają zabezpieczony restart fizycznego telefonu, macierz ograniczeń OEM, utrata SIM i uprawnień w rzeczywistym środowisku operatora. Bezpieczna blokada A15 utrudniała wcześniejsze próby UI. Telefon odblokowano na potrzeby sesji 14.11.2026.

## CH058 HD i bezpieczeństwo

Backend zaliczył 18 testów. Próba czterech bezstratnych plików PNG o łącznym rozmiarze około 38,2 MB obejmuje upload, ponowne otwarcie stanu, pobranie, SHA-256 i receipt. Zestawy Androida `HdQueueTest` i `HdMailboxTest` sprawdzają przerwane fragmenty, ponowienie receipt, uszkodzone bajty, TTL, odłączenie, kosz, referencje źródła i utratę powiązania. Korzystają z kontrolowanego zdalnego serwisu. [Backend JUnit](CH056_CH065_Android/backend-junit.xml), [log backendu](CH056_CH065_Android/backend.log)

Pełny przepływ przez HTTPS, OTP, Play i FCM wymaga skonfigurowanego stagingu oraz dwóch dostępnych instalacji Androida. Dane tego środowiska pozostają nieudostępnione. W tej sesji dostępne urządzenie testowe obejmuje A15. Strona linku, push i dwa rzeczywiste klienty pozostają do odbioru usługowego.

## CH059 Wydajność

Na A15 wykonano identyczny syntetyczny scenariusz 50 tys. wiadomości w bazie Room in-memory, 40 naprzemiennych zapytań, pakiet fullDebug QA, zasilanie i ekran aktywne, keyguard zablokowany. Bazowy indeks powstawał 77 249 ms, a P95 zapytania wynosiło 350,18 ms. Buforowanie wyrażeń regularnych i jednokrotna normalizacja kontekstu paczki skróciły indeksowanie do 24 825 ms. Pośrednie P95 wyniosło 321,54 ms. Następnie usunięto dodatkowe 50 ms oczekiwania na każdą emisję Room. Końcowa powtórzona seria dała indeks 23 459 ms, P50 212,98 ms, P95 237,94 ms i P99 296,85 ms. Oba przebiegi po tej zmianie spełniły cel P95 300 ms. [Pomiary przed](CH056_CH065_Android/a15-search-controlled-before-metrics.log), [pomiary po](CH056_CH065_Android/a15-search-final-metrics.log), [porównanie](CH056_CH065_Android/search-performance.json)

Pomiary odczytu rzeczywistego providera używają indeksu in-memory i nie zapisują treści historii do raportu. Przed ograniczeniem zakresu wykonano także pomiar na S26, z P95 178,82 ms. Wynik A15 jest podstawą bieżącej oceny celu 300 ms. Otwarte pozostają first-inbox, scroll/GPU, pamięć, długie użycie, galeria CH066 i kolaże CH067.

## CH060 Dostępność i adaptacja

Poprawiono rosnące nagłówki, przyciski i dock, rezerwację miejsca edytora, przewijanie arkusza dodatków, zawijanie SIM i układ pól harmonogramu przy dużym foncie. Nowa karta szczegółów ma nazwę panelu, nagłówki, komunikaty live region oraz akcje o minimalnej wysokości 48 dp. Narzędzie przechwytywania obsługuje szerokości 360/390/430 dp i fontScale 1/1,3/2.

Odbiór ręczny TalkBack, fokus, IME, kontrast, cele dotykowe i nowe obrazy po poprawkach wymagają odblokowanego telefonu. Wcześniejszy test UI wykrył blokadę i zgłosił jedno pominięcie. Po odblokowaniu zaliczono trzy testy, w tym regresję szybkiego pisania. Bazowy materiał wizualny i odchyłki opisuje [audyt CH055](CH055_Audyt_wizualny.md).

## CH061 Migracje i odzyskanie

Na emulatorze zaliczono cztery testy Room, obejmujące migracje wersji 1–6 do v7, metadane i relacje mediów. Polityka backupu ma jawne wykluczenia dziewięciu domen dla cloud-backup i device-transfer oraz `allowBackup=false`. `BackupPolicyTest` sprawdza manifest i reguły zainstalowanej aplikacji. [Migracje](CH056_CH065_Android/room-migrations.log)

Zaliczony na A15 test Android Keystore tworzy klucz, weryfikuje podpis, usuwa klucz i sprawdza wymóg ponownej aktywacji. Nowy klucz nie potwierdza poprzedniego podpisu. Próba na urządzeniu fizycznym korzysta z izolowanego pakietu QA. Test kolejki po utracie powiązania zachowuje źródłowe pliki i wymaga aktywacji. Przywrócenie instalacji z rzeczywistego kanału dystrybucji pozostaje do wykonania.

## CH062 CI i utrzymanie

Workflow obejmuje testy backendu/OpenAPI, domeny, tokenów, UI-modeli, Room i Androida, oba linty, debug oraz minifikowane APK/AAB release. Dodano testy narzędzi telefonii i weryfikatora APK, test UI demo oraz artefakty wydania. SDK instalowany jest pod rzeczywistą nazwą pakietu `platforms;android-37.0`.

[Instrukcja utrzymania](CH062_Utrzymanie_i_CI.md) opisuje konfigurację stagingu, sekrety, monitoring, rollback zgodny z bazą v7, rotację i barierę odtworzenia backendu. Zdalny przebieg CI i próbne wdrożenie/wycofanie wymagają opublikowanego commitu i dostępnego stagingu.

## CH063 Odbiór produktu

Powstała [matryca wymagań i dowodów](CH063_Matryca_odbioru.md), obejmująca S01–S10, transporty, backup, wydanie i UX01–UX06. Pełny odbiór pozostaje otwarty. Wymaga dowodów operatorów, HD/Play, akceptacji wizualnej oraz wymaganych rozszerzeń CH066–CH070.

## CH064 Dystrybucja

Wygenerowano minifikowane APK i AAB release. Weryfikator APK sprawdza docelowy pakiet, SDK, tryb release, backup, uprawnienia, obecność fixture, oczywiste pliki sekretów oraz wyrównanie ZIP/ELF 16 KiB. Raport jawnie podaje stan podpisu. [Raport APK](CH056_CH065_Android/release-apk.json)

[Instrukcja przekazania](CH064_Kanal_testowy_i_przekazanie.md) zawiera kroki podpisywania, wymagania Play i projekt opisu sklepu. Kandydat lokalny jest niepodpisany. Podpis wydawcy, skonfigurowany kanał testowy, polityka prywatności i dane właściciela pozostają potrzebne do zakończenia dystrybucji. Smoke test instalacji z tego kanału pozostaje otwarty.

## CH065 Szczegóły rozmowy

Nagłówek rozmowy otwiera osobny `ConversationDetailsScreen`. Widok pokazuje uczestników i numery, grupę, stan powiadomień i blokady. Udostępnia dialer z wyborem prawidłowego numeru, wyszukiwanie w rozmowie, wyciszenie na godzinę/8 godzin/do odwołania, przypięcie, SIM, wygląd, harmonogram, lokalną blokadę i kosz z potwierdzeniem. Obsługuje brak dialera i błędy zapisu. Galeria ma wyjaśnioną niedostępność do wdrożenia CH066.

Trasa szczegółów zachowuje identyfikator rozmowy przy odtworzeniu nawigacji. Współdzielony model zachowuje szkic i SIM, a zapisany stan historii zapobiega ponownemu skokowi do wyniku wyszukiwania po powrocie. `NavigatorRestoreTest` sprawdza stos, scoped search i identyfikatory zawierające znaki separatora. Test Compose obejmuje zapis szkicu, szczegóły, wyciszenie i powrót. Wykonanie tego przepływu na A15 wymaga odblokowania. Grupy, alfanumeryczny nadawca, wiele numerów i TalkBack pozostają w ręcznym odbiorze UI.

## Zbiorcza weryfikacja

- Backend ma 18 zaliczonych testów.
- Wcześniejsza pełna seria instrumentalna emulatora ma 76 zaliczonych i 10 pominiętych przypadków. Jej zakres źródeł poprzedza końcowe poprawki tej partii.
- Migracje Room mają cztery zaliczone testy.
- Narzędzia CH055 mają osiem zaliczonych testów, telefonia cztery, weryfikator APK pięć. CH006, integralność CH002 i katalog CH020 przechodzą walidację.
- Końcowy build debug/release APK/AAB i oba linty przeszły. JVM ma 94 zaliczone testy, a końcowa seria rdzenia na A15 ma 16 zaliczonych testów. Lint raportuje 22 ostrzeżenia demo i 55 full, z zerową liczbą błędów. Sumy artefaktów i zakres prób zawiera [verification.json](CH056_CH065_Android/verification.json).
- Pierwsza końcowa seria rdzenia użyła starszego APK testów i zgłosiła brak klasy nowego testu klucza. Po instalacji aktualnego pakietu cała seria 16 przypadków przeszła. Nieudaną próbę zachowano w `diagnostics/a15-core-stale-test-apk.log`.

Wyników lokalnych i wcześniejszych prób emulatora użyto z jawnym zakresem środowiska. Macierz testów zadań nadal zawiera pozycje oczekujące na sprzęt, odblokowanie, usługi i decyzje wydawcy.

## Uzupełnienie odbioru SMS 14.11.2026

Właściciel potwierdził wysłanie SMS-a kontrolnego. Odczyt dokładnego znacznika oraz wariantów zawierających frazę testową na A15 zwrócił zero wiadomości. Próba instrumentalna została przerwana przez utratę połączenia ADB Wi-Fi. Po wykryciu nowego portu mDNS odzyskano połączenie i ponowiono odczyt, z wynikiem zero wiadomości. Rola Textry i wszystkie osiem wcześniejszych stanów uprawnień runtime pakietu QA zostały przywrócone i zweryfikowane. Wynik odbioru pozostaje niepotwierdzony. Potrzebne jest doprecyzowanie faktycznej treści i numeru odbiorcy. [Raport próby](CH056_CH065_Android/a15-manual-incoming-retry.json)

Automatyczna kontrola odrzuciła początkowe polecenie testu z dodatkowym nadaniem READ_SMS, wskazując ryzyko pozostawienia uprawnienia po próbie. Przyjęty wariant korzystał z czasowej roli SMS i jawnej kontroli odtworzenia wszystkich wcześniejszych uprawnień.

### Potwierdzona wiadomość kontrolna

Kolejny odczyt 14.11.2026 potwierdził SMS z dokładnym znacznikiem, jedną kopią i typem INBOX. Wpis providera wskazuje Textrę jako aplikację odbierającą w chwili dostarczenia. Następnie test instrumentalny Chatry QA zaliczył zgodność SHA-256, typ wiadomości i dokładnie jedną kopię. Po próbie przywrócono Textrę oraz wcześniejsze stany wszystkich ośmiu uprawnień runtime. [Raport odczytu Chatry](CH056_CH065_Android/a15-manual-incoming-read.json), [test](CH056_CH065_Android/a15-manual-incoming-read.log)

### Bezpośredni odbiór przez Chatrę

14.11.2026 przygotowano czasowe okno odbioru z Chatrą QA jako domyślną aplikacją SMS. Drugi znacznik kontrolny dotarł przez operatora. Provider zapisał `creator=app.chatra.qa`, a test instrumentalny potwierdził niezmienioną treść, typ INBOX i dokładnie jedną kopię. Po zakończeniu przywrócono Textrę i wszystkie wcześniejsze stany uprawnień runtime, z kontrolą ich zgodności. Przychodzący SMS na A15/Orange jest zaliczony. Do odbioru CH056 pozostają przychodzący MMS, pozostałe konfiguracje operatorów, grupy, dwa SIM i awarie sieci. [Raport bezpośredniego odbioru](CH056_CH065_Android/a15-live-incoming.json), [test](CH056_CH065_Android/a15-live-incoming.log)

### Przychodzący MMS i odblokowany interfejs

14.11.2026 Chatra QA odebrała zdjęcie MMS przez operatora Orange na A15. Test potwierdził dokładny tekst, pojedynczy obraz o poprawnie odczytanych wymiarach oraz jedną kopię. Niezależny odczyt providera potwierdził `creator=app.chatra.qa` i pojedynczą część JPEG. Po teście przywrócono Textrę i wszystkie wcześniejsze uprawnienia runtime. [Raport MMS](CH056_CH065_Android/a15-live-incoming-mms.json), [test](CH056_CH065_Android/a15-live-incoming-mms.log)

Na odblokowanym A15 zaliczono test Compose karty rozmowy, obejmujący szkic, wyciszenie, przywrócenie powiadomień i powrót do edytora. Końcowy wynik tej próby to jeden test zaliczony i zero pominiętych. [Test UI](CH056_CH065_Android/a15-details-ui-instrumentation.log)

### Poprawka szybkiego pisania

Zwykły przepływ ADB na A15 ujawnił utratę znaków w edytorze rozmowy podczas szybkiej sekwencji klawiszy. Opóźniona emisja połączonego stanu UI mogła zastępować nowszą edycję. Edytory rozmowy, nowej wiadomości i numeru odbiorcy otrzymały synchroniczną lokalną wartość oraz kontrolę aktualności przed przyjęciem emisji modelu. Zewnętrzne zmiany szkicu i czyszczenie pola odbiorcy nadal trafiają do widoku.

Na A15 zaliczono trzy testy Compose, obejmujące szczegóły i szkic, szybkie pisanie 104 znaków oraz treść nowej wiadomości i numer odbiorcy. Kontrola po dodaniu numeru potwierdza wyczyszczenie pola. Osobny przepływ zwykłego interfejsu potwierdził zachowanie pełnego znacznika przy wpisywaniu w środek istniejącego szkicu i po powrocie ze szczegółów. Początkowe błędne sprawdzenie pustego pola w teście obejmowało również placeholder i zostało poprawione na asercję `EditableText`. Stan przycisku wywołania u nadawcy alfanumerycznego odczytywany jest z uwzględnieniem wyłączonego rodzica w drzewie dostępności.

### Poprawki dużego tekstu na A15

Pierwsza pełna macierz 90 konfiguracji wykazała zbyt wąską kolumnę licznika SMS przy fontScale 2, przycięte filtry skrzynki i etykiety działań harmonogramu oraz nadmierne łamanie nazw kafelków dodatków przy skali 1,3. Licznik i wybór SIM korzystają z FlowRow, filtry przechodzą do pionowego układu, a pola wyszukiwania i przyciski harmonogramu dopasowują wysokość. Kafelki dodatków i nagłówek nowej wiadomości przechodzą do układu adaptacyjnego przy powiększonym tekście.

Na A15 zaliczono cztery testy UI. Regresja przy skali 1,3 sprawdza szerokość kafelka planowania, a przy skali 2 kontroluje wysokość licznika, filtrów i działań. Test odtwarza początkową skalę fontu w `finally`. Zrzuty sprzed poprawek dla ośmiu przypadków zachowano w `CH055_Android/diagnostics/a15-adaptive-before/`. Końcowy build, 94 testy JVM, APK/AAB release i oba linty przeszły. [Log walidacji](CH056_CH065_Android/a15-adaptive-build.log)

Pierwszą serię referencyjną odrzucono po wykryciu nakładki powiadomienia. Zasłonięte obrazy i surowe drzewa UI usunięto, a skrypt otrzymał test odrzucania takich nakładek przed zapisem obrazu. Błąd odtworzenia własnego harmonogramu trybu nocnego został naprawiony. Poprzedni tryb 3 i podtyp 0 potwierdzono w historii ustawień Samsunga i odtworzono jako `custom_schedule`. Kolejne serie zapisują tryb nocny w manifeście. [Diagnostyka odrzuconej serii](CH055_Android/diagnostics/a15-discarded-capture.json)

### Końcowe obrazy i renderowanie

Końcowy build demo przeszedł cztery testy UI na A15. Zebrał 20 stabilnych zrzutów referencyjnych i 90 przypadków adaptacyjnych, które przejrzano na planszach. Pełne liczby, odchyłki i ograniczenia odbioru zawiera [aktualizacja audytu CH055](CH055_Audyt_wizualny.md). Wcześniejszy smoke siedmiu kontroli karty szczegółów dotyczy buildu po poprawce pisania, sprzed korekt układów dużego fontu.

Diagnostyczne przewijanie S02 w demoDebug, na baterii i przy interwale odświeżania około 11,11 ms, dało 399 próbek szkła i 419 próbek wariantu matowego. P95 różnicy `FrameCompleted − IntendedVsync` wyniosło odpowiednio 50,32 i 43,54 ms. Cel 16,7 ms pozostaje otwarty. Dump Samsunga podaje również zerowe nowoczesne liczniki jank oraz odrębne liczniki legacy. Odbiór wymaga kontrolowanego pomiaru 60 Hz w wydaniu. Definicje czasu klatki i dostępnego budżetu opisuje [Android FrameMetrics](https://developer.android.com/reference/android/view/FrameMetrics). [Raport diagnostyczny](CH056_CH065_Android/a15-render-performance/report.json)

Zimne uruchomienie aktywności demo miało `TotalTime` 1479 ms dla szkła i 1253 ms dla wariantu matowego. Pierwsza interaktywna skrzynka z rzeczywistą projekcją providera pozostaje osobnym pomiarem. Raporty pamięci i surowe framestats zapisano przy pomiarze.

Wszystkie tymczasowe ustawienia ekranu i powiadomień odtworzono. Rola SMS pozostała przy Textrze. A15 następnie ponownie zablokował ekran. Ręczny TalkBack i dalsza kontrola pełnej widoczności dolnych opcji oczekują na odblokowanie i odsłuch właściciela.

### Rozpoczęcie ręcznego TalkBack

Właściciel potwierdził dostęp do A15 i możliwość odsłuchu. Przygotowano czasową rolę SMS w pełnej Chatrze QA oraz usługę Samsung TalkBack. Podczas przygotowania utracono połączenie ADB. Stan początkowy usług dostępności, uprawnień, roli SMS i ustawień jest zapisany do odtworzenia po teście. Wynik ręczny oczekuje na potwierdzenie.

Dwie końcowe próby powtórzenia 16 testów rdzenia zostały przerwane utratą ADB podczas scenariusza 50 tys. rekordów. Ich wynik pozostaje nieustalony. Wcześniejszy kompletny przebieg 16 testów zachowuje historyczny status zaliczenia. Aktualny log końcowego podejścia dokumentuje przerwaną próbę. Cztery testy UI, 94 testy JVM i końcowe zrzuty mają zakończone wyniki.


### Zamknięcie ręcznego odbioru TalkBack i dalsze pomiary

14.11.2026 właściciel polecił zapisać odbiór TalkBack jako zakończony. Potwierdził odsłuch, użycie czytnika do wysłania oraz treść i status wiadomości. Wyszukiwanie zgłoszonego SMS-a pozostało osobną usterką. Ręcznego przebiegu zaplanowania i anulowania właściciel nie wykonał, a zamknięcie odbioru wynika z jego decyzji. Ustawienia sesji TalkBack zostały odtworzone i zweryfikowane. [Raport sesji](CH056_CH065_Android/a15-talkback-session.json)

Zawężony test przez API aplikacji odczytał zero SMS-ów o dokładnej treści znacznika i zakończył się niepowodzeniem asercji. Przyczynę rozbieżności z obserwacją właściciela należy ustalić przy kontrolowanym odtworzeniu wysyłania i wyszukiwania. Raport nie stanowi potwierdzenia naprawy indeksu. [Log diagnostyczny](CH056_CH065_Android/a15-manual-search-diagnostic.log)

Późniejsza optymalizacja skrzynki, wspólnego źródła danych, IME i renderowania szkła jest zapisana w commitach `99d8115` i `494809d`. Powtórzone pomiary release na A15 dały 1,0–1,1% spóźnionych klatek przy górze listy, 0–0,2% w środku oraz p50 22–24 ms i p90 27–34 ms przy powrocie z wyszukiwania. [Pełny raport wydajności](CH003_Wykonalnosc_szkla.md)

Po tej sesji właściciel pozostawił na A15 release `app.chatra.qa` z rolą SMS. Odczyt bieżącego stanu potwierdził brak flagi debuggable, wygaszanie 300000 ms, stay-on 0 i wyłączony TalkBack. Ten późniejszy stan stanowi punkt wyjścia dalszych testów.

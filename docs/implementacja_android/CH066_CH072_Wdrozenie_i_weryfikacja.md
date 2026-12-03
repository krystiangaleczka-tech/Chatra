# CH066–CH072 Wdrożenie i weryfikacja

Stan z 3.12.2026 na gałęzi `codex/ch056-ch065`. Partia zamyka implementację rozszerzeń UX (CH066–CH071), badanie CH072, ikonę aplikacji i port backendu HD na Cloudflare Workers. Odbiory zależne od operatorów, kont usług i decyzji wydawcy opisuje sekcja „Co zostaje poza kodem”.

## CH066 Galeria mediów rozmowy

Podwidok „Wspólne media” ze szczegółów rozmowy ma zakładki zdjęcia, filmy, linki, dokumenty i pozostałe. Strony mają po 40 elementów, a licznik pokazuje rzeczywistą liczbę. Stan zakładki i liczba wczytanych elementów przetrwają obrót. Podgląd pozwala zapisać plik (SAF) albo udostępnić go przez Sharesheet z wąskim grantem FileProvider. Każdy element zachowuje `MessageRef` i akcję „Pokaż w rozmowie”. Załącznik HD oczekujący na pobranie i plik bez URI mają jawny stan. `GalleryViewModelTest` sprawdza 67 i 1000 plików bez zgubionych stron. `GalleryUiTest` na A15 sprawdza brak źródła, otwarcie i skok do wiadomości.

## CH067 Kolaże załączników

`AttachmentCollage` układa media jednej wiadomości w 1, 2, 3 albo co najmniej 4 kafelki z licznikiem „+N”, w kolejności plików. Każdy kafelek otwiera podgląd swojego pliku i ma etykietę dostępności „załącznik N z M”. Kolaż nie łączy osobnych wiadomości.

## CH068 Wygląd pojedynczej rozmowy

`ThreadAppearanceScreen` nadpisuje kompozycję, tryb, tło (także zdjęcie z planszą kontrastu), akcent, dymki i powiadomienia dla jednego `conversationId`. Każda pozycja pokazuje „z ustawień globalnych”, gdy dziedziczy. „Przywróć wygląd globalny tej rozmowy” usuwa tylko ten wyjątek. Tryb wysokiego kontrastu wyłącza zdjęcie tła. `ThreadAppearanceUiTest` i `AppearanceInheritanceTest` sprawdzają dziedziczenie i reset.

## CH069 Gesty i menu skrzynki

Jedna akcja na kierunek, obie odwracalne:

| Gest | Działanie |
| --- | --- |
| Przesunięcie w prawo (LTR) | Przeczytane / nieprzeczytane |
| Przesunięcie w lewo (LTR) | Przypnij / odepnij |

Próg wynosi 88 dp, z wibracją przy przekroczeniu i maksymalnym przesunięciem 148 dp. Gest nie wyłącza systemowej nawigacji przy krawędziach. W RTL kierunki się odwracają. Długie przytrzymanie otwiera menu: przeczytane, przypnij, wycisz (godzina, 8 godzin, do odwołania), zablokuj lokalnie, kosz i szczegóły. Kosz i blokada nie mają gestu i zawsze wymagają potwierdzenia. Każda pozycja menu jest akcją TalkBack (`customActions`) o tej samej etykiecie. Gest, menu i czytnik wywołują `InboxActionPerformer`, więc dają identyczny stan. Pasek „Cofnij” znika po 8 s albo po czasie z ustawień dostępności. Kosz go nie pokazuje, bo przywracanie jest w Ustawieniach. Wyciszona rozmowa ma etykietę „Wyciszona”.

## CH070 Nieprzeczytane i skok do wiadomości

- Otwarcie rozmowy z licznikiem nieprzeczytanych ustawia listę na najstarszej nieprzeczytanej wiadomości przychodzącej, z separatorem „N nieprzeczytane”. W razie potrzeby dociąga starsze strony, najwyżej 20.
- Oznaczanie jako przeczytane czeka na to ustawienie i obejmuje tylko wiadomości faktycznie widoczne w co najmniej połowie. Nowsze, niewidoczne wiadomości zostają nieprzeczytane.
- Gdy separator jest nad ekranem, przycisk „Pierwsza nieprzeczytana ↑” wraca do niego.
- „Oznacz wszystkie jako przeczytane” przy więcej niż trzech rozmowach pyta o potwierdzenie z liczbą rozmów.
- Demo obsługuje „nieprzeczytane” i oznaczanie pokazanych wiadomości tak jak wersja pełna.

## CH071 Eksport i skrót na pulpicie

- **Eksport rozmowy:** „Więcej → Eksportuj rozmowę…”. Użytkownik wybiera zakres (ostatnie 100 wiadomości, 30 dni albo cała rozmowa), a potem numery (domyślnie ukryte, zastąpione nazwą kontaktu albo „Uczestnik N”). Powstaje plik `Chatra-rozmowa.txt` w prywatnym cache, udostępniany przez Sharesheet z grantem tylko do odczytu. Pliki starsze niż doba są usuwane. Eksport zawiera tylko tę rozmowę i nie dołącza bajtów załączników.
- **Pojedyncza wiadomość:** długie przytrzymanie dymka daje „Kopiuj tekst” (schowek oznaczony jako poufny) i „Udostępnij…”. Obie akcje są dostępne dla TalkBack.
- **Skrót na pulpicie** (wersja pełna, gdy launcher go obsługuje): użytkownik wybiera etykietę z nazwą rozmowy albo neutralną „Rozmowa Chatra”. Identyfikator skrótu to skrót SHA-256 identyfikatora wątku. Intencja niesie tylko losowy UUID rozmowy. Przeniesienie do kosza wyłącza skrót z komunikatem launchera. Skrót do nieistniejącej rozmowy pokazuje „Ta rozmowa jest niedostępna” i powrót do skrzynki.

## CH072 Badanie platform

Raport: [TelephonyMessagingKit i AlternativeMessageTransportService](CH072_TelephonyMessagingKit_i_AMTS.md). Decyzja: no-go dla 1.0 w obu kierunkach. Spike AMTS warto rozważyć w 1.1, jeżeli HD dostanie wiadomości tekstowe.

## Ikona aplikacji

Wcześniej aplikacja nie miała ikony (domyślny robot Androida). Dodano adaptacyjną ikonę wektorową: biały dymek z kropkami na gradiencie akcentu `#0A6CFF`, wariant monochromatyczny dla ikon tematycznych Androida 13+ i ikonę okrągłą. Ikonę używa też skrót rozmowy.

## Backend HD na Cloudflare Workers

Po decyzji właściciela backend przeniesiono na Workers i Durable Objects z SQLite: [backend/worker](../../backend/worker/README.md), [rozpoznanie hostingu](Hosting_i_dystrybucja.md). Te same scenariusze co testy pilota (14 testów, w tym 4 pliki 38,2 MB) przeszły przeciw `wrangler dev`. Paczka ma 79,5 KiB (20,7 KiB gzip). CI ma nowe zadanie `worker`: typy, paczka i kontrakt HTTP.

## Poprawki wyglądu po uwagach właściciela (3.12.2026)

- **Pasek wpisywania i nagłówek wiszą nad czatem.** Historia przewija się pod szklanym nagłówkiem i paskiem, bez przycięcia do osobnego pasa. Miękkie wygaszenie przy krawędziach (jak „scroll edge” w iOS) utrzymuje czytelność paska stanu. Komunikaty paska (błędy, licznik SMS) mają własne szkło. Do oznaczania jako przeczytane liczy się tylko obszar między nagłówkiem a paskiem. Plansza referencyjna (tryb `frame`) zachowuje przycięcie ze wzorca S03.
- **Menu wyskakują przy przycisku.** „…” w skrzynce, długie przytrzymanie rozmowy (z podmenu czasu wyciszenia), „Więcej” w szczegółach i długie przytrzymanie wiadomości otwierają mały szklany dymek z animacją z punktu dotknięcia zamiast okna na środku ekranu. Potwierdzenia kosza i blokady pozostają oknami.
- **Przejścia między ekranami.** Nowy ekran wjeżdża z prawej, poprzedni cofa się o ćwierć szerokości i przygasa. Powrót działa odwrotnie, zmiana karty to przenikanie. Arkusze (nowa wiadomość, dodatki, harmonogram) wysuwają się od dołu, a tło przyciemnia się płynnie. Plansze referencyjne są bez animacji.
- **Spokojniejsze przewijanie.** Prędkość rzutu palcem ×0,8 we wszystkich listach i przewijanych ekranach.
- **Testy na Androidzie 17.** Espresso 3.5 z Compose ui-test wywoływało usunięte w API 37 `InputManager.getInstance`. Po wymuszeniu Espresso 3.7.0 na S26 Ultra (Android 17) przeszło 11/11 testów UI. [Log](CH066_CH072_Android/s26-ui-polish-instrumentation.log)

- **Wyszukiwanie osób.** Nad wiadomościami jest sekcja „Osoby i rozmowy”. Dopasowuje nazwy rozmów, uczestników, kontakty i numery po początkach słów, bez polskich znaków i wielkości liter (`matchPeople`, `PeopleSearchTest`). Kontakt bez rozmowy otwiera nowy wątek. „Anuluj” i Wstecz czyszczą zapytanie, więc wcześniejszy tekst nie dokleja się do nowego.
- **Po wysłaniu lista zjeżdża do najnowszej wiadomości.** Przy przychodzącej robi to tylko wtedy, gdy użytkownik jest na dole.
- **Podgląd zdjęć (wybór właściciela: „Pokaz”).** Karuzela w stylu Cover Flow pokazuje bieżące zdjęcie na środku i po jednym sąsiednim z każdej strony, odwróconym w głąb. Pod zdjęciem, ok. 30% poniżej środka ekranu, jest wyśrodkowany pasek miniatur, a bieżąca miniatura trafia na jego środek. Przesunięcie w górę powiększa zdjęcie do 90% szerokości ekranu i chowa sąsiednie zdjęcia i pasek. Przesunięcie w dół wraca do karuzeli, a kolejne zamyka podgląd. TalkBack ma te same akcje. Licznik „2 z 4” jest na środku. Przyciski są osobno, jak w iOS: udostępnianie w kółku, „Zapisz | Otwórz” w kapsule, przejście do rozmowy w kółku. Karuzela obejmuje zdjęcia i filmy całej rozmowy, chronologicznie. Zapisywanie, udostępnianie i kontrola źródła działają jak wcześniej.
- **Podgląd: gest „żywy” i dotknięcie (3.12.2026).** Pionowe przeciąganie jest śledzone równolegle z przewijaniem w bok, więc zdjęcie można ściągnąć w dół także w trakcie przesuwania w lewo lub w prawo. Cała karuzela idzie za palcem, a przyciski przygasają. Powiększenie sięga 96% szerokości ekranu i włącza się też dotknięciem zdjęcia; kolejne dotknięcie zmniejsza, a dotknięcie sąsiedniego przewija do niego. Przy zamknięciu gestem zdjęcie odjeżdża w dół i gaśnie, a poprzedni ekran tylko się pojawia, bez wjazdu z boku. Wspólna pamięć zdekodowanych obrazów (1/8 pamięci procesu) sprawia, że rozmowa i galeria po powrocie nie dekodują miniatur od nowa.
- **Spokojniejsze gesty podglądu (uwaga właściciela: szybki ruch w prawo zamykał podgląd).** Przyczyny: próg prędkości był w pikselach (1400 px/s, czyli ok. 530 dp/s na A15), pion włączał się bez sprawdzenia kierunku, a nawigacja gestami brała ruch od krawędzi jako systemowe „Wstecz”. Teraz zamknięcie wymaga 110 dp w dół albo szybkiego, wyraźnie pionowego ruchu (ponad 1600 dp/s i co najmniej 48 dp drogi). Gest głównie w bok nigdy nie zamyka podglądu. Pion włącza się po 22 dp i przy kącie ponad ok. 35°. Pasmo 200 dp nad zdjęciami jest wyłączone z systemowego gestu „Wstecz”. Przewijanie w bok prowadzi własny gest: jeden ruch zmienia zdjęcie najwyżej o jedno (pager przeskakiwał o dwa przy długim przeciągnięciu), zmiana następuje po 22% strony albo szybkim rzucie, a dociągnięcie robi łagodna sprężyna. Ręcznie na A15 rzuty długie, szybkie i od krawędzi zmieniają zdjęcie o jedno i nie zamykają podglądu; test `fastSidewaysFlickWithDriftDownStaysInPreview`.
- **Próg zamknięcia i rozłożenie sąsiednich zdjęć (według zrzutu właściciela z 18:27).** Zamknięcie następuje po ok. 90 dp ruchu palca w dół, liczonych od rzeczywistego ruchu. Na progu karuzela jest zmniejszona do 72%, przyciski przygaszone, a telefon wibruje. Przy ściąganiu sąsiednie zdjęcia rozkładają się płasko i ostro, w połowie drogi stoją już w całości obok środkowego, z odstępem i marginesem od krawędzi. Pager jest szerszy niż ekran, żeby nie przycinał stron przy zmniejszeniu.
- **Powiększenie i wyjście z niego.** Powiększenie liczone jest od kształtu zdjęcia: poziome zajmuje 98% szerokości ekranu (wcześniej ograniczała je wysokość pola karuzeli), pionowe tyle, ile zmieści się między nagłówkiem a przyciskami. W powiększeniu ok. 28 dp ruchu w dół albo krótki rzut wraca do karuzeli, a zdjęcie idzie za palcem bez oporu.
- **„Wspólne media” po przeprojektowaniu.** Tytuł jest na środku. Pięć zakładek to równe szklane przyciski z ikoną i podpisem; wybrana ma kolor akcentu. Zdjęcia i filmy są w siatce kwadratów jak w galerii iOS, a linki, dokumenty i pozostałe pliki w wierszach z ikoną.
- Na A15 (Android 16) przeszło 13/13 testów UI, w tym przesunięcie karuzeli, szybki rzut w bok bez zamknięcia, powiększenie gestem i dotknięciem, powrót i zamknięcie skośnym gestem. [Log](CH066_CH072_Android/a15-preview-instrumentation.log)

Czcionka pozostaje do decyzji na później.

## Weryfikacja

| Zakres | Wynik |
| --- | --- |
| Testy JVM | app demo 35, app full 21, core:model 59, designsystem 5; 0 błędów |
| Nowe testy JVM | `InboxActionsTest` 6, `UnreadAnchorTest` 4, `ConversationExportTest` 4 (oba warianty) |
| Lint demo i full, APK i AAB release (R8) | Zaliczone |
| Testy UI na A15 (demo, Android 16) | 11/11: `InboxQuickActionsTest` 3, `GalleryUiTest`, `ThreadAppearanceUiTest`, `ConversationDetailsTest` [log](CH066_CH072_Android/a15-ui-instrumentation.log) |
| Ręcznie na A15 | Gest w lewo przypina, „Cofnij” odpina; gest w prawo zmienia licznik 3→2; menu i wyciszenie z etykietą; separator „2 nieprzeczytane” w rozmowie „Mama”; eksport 8 wiadomości otwiera Sharesheet z `Chatra-rozmowa.txt` (zamknięty bez wysyłki) |
| Backend FastAPI | 18/18 |
| Worker (kontrakt HTTP) | 14/14 |

Ustawienie „ekran nie gaśnie przy USB” włączono na czas testów UI i przywrócono do 0. Rola SMS pozostała przy Textrze.

## Co zostaje poza kodem

| Pozycja | Kto lub co | Zadania |
| --- | --- | --- |
| Konto Cloudflare, `wrangler login`, sekrety, konto Twilio z limitem kosztów | Właściciel | CH058, CH062 |
| HD end to end na dwóch telefonach przez HTTPS po wdrożeniu Workera | Po wdrożeniu | CH058 |
| Klucz podpisu wydania i kanał (GitHub Releases, Firebase App Distribution albo Google Play) | Właściciel | CH064, CH061 |
| Inni operatorzy, dwa SIM, MMS grupowy, roaming, awarie sieci | Sprzęt i SIM | CH056, CH057 |
| Akceptacja wizualna i referencje UX nowych widoków | Właściciel | CH055, CH063 |
| Pomiar 60 Hz release i długie użycie | A15 z wersją release | CH059 |

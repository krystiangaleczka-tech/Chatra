# Chatra — aplikacja Android

## Wymagania

- JDK 17 lub nowszy do uruchamiania Gradle (sprawdzone na JDK 25); kod kompilowany do JVM 17.
- Android SDK z platformą **android-37** (`sdkmanager "platforms;android-37.0"`) i build-tools 36+.
- `local.properties` z `sdk.dir=…` (tworzy Android Studio albo ręcznie; plik jest ignorowany przez git).

## Wersje (CH004, stan 05.11.2026)

| Składnik | Wersja |
| --- | --- |
| Gradle (wrapper) | 9.8.2 |
| Android Gradle Plugin | 9.5.0 |
| Kotlin | 2.4.21 |
| Compose BOM | 2026.09.00 |
| compileSdk / targetSdk / minSdk | 37 / 36 / 31 |

`minSdk 31` wynika z decyzji G02 (RenderEffect dla szkła). `targetSdk 36` jest świadomie o jeden poziom niżej niż compileSdk, dopóki nie przejrzymy zmian zachowania Androida 17; podniesienie należy do CH062/CH064. Wszystkie wersje są w `gradle/libs.versions.toml`.

## Warianty

| Wariant | Dane | Wysyłka i zakupy |
| --- | --- | --- |
| `demoDebug` | fixture CH006 (29.10.2026, 10 plansz) | brak prawdziwej wysyłki i zakupów |
| `fullDebug` | historia systemowa SMS/MMS i metadane Room | SMS przez SmsManager; transport MMS w CH032 |
| `fullRelease` | ten sam zakres platformowy, R8 | podpis z `keystore.properties` |

`demo` ma osobny `applicationId` (`app.chatra.demo`), więc nie koliduje z wersją pełną.

## Uruchomienie

```bash
cd android
./gradlew :app:assembleDemoDebug          # APK demonstracyjny
./gradlew :app:installDemoDebug           # instalacja na podłączonym urządzeniu
./gradlew :core:model:test :core:testing:test :core:designsystem:testDebugUnitTest :app:testDemoDebugUnitTest
./gradlew :app:lintDemoDebug               # lint wariantu demo
```

Wydanie testowe: skopiuj `keystore.properties.example` do `keystore.properties`, wskaż własny keystore poza repozytorium, potem `./gradlew :app:assembleFullRelease`. Bez tego pliku release buduje się niepodpisany.

Wariant `full` kompiluje się i od CH022–CH026 odczytuje historię oraz wysyła SMS.
Pozostaje wersją testową. Implementuje SMS/MMS, trwałą kolejkę, harmonogram, lokalny indeks, blokady i kosz.
Odbiór operatorów MMS i OEM pozostaje otwarty. Pro i pilot uploadu Chatra HD wymagają konfiguracji usługi oraz odbioru przed udostępnieniem.
[Zakres, testy i otwarty odbiór fizyczny](../docs/implementacja_android/CH022_CH026_Wdrozenie_i_weryfikacja.md).

```bash
./gradlew :app:assembleFullDebug :app:testFullDebugUnitTest :app:lintFullDebug
```

## Ekrany S07–S09 (CH016–CH018)

Wyszukiwanie jest dostępne ze Skrzynki, Nowa wiadomość z przycisku docka,
a Wygląd z pełnego S10 Ustawienia (CH019).
Demo obsługuje lokalne wyniki, szkic nowych odbiorców i ustawienia wyglądu.
Od CH040 kompozycje, tryby i dostępność S09 są zapisane i stosowane globalnie; odbiór wizualny G03/G09 pozostaje otwarty.

[Zakres i wyniki weryfikacji CH016–CH018](../docs/implementacja_android/CH016_CH018_Wdrozenie_i_weryfikacja.md),
w tym otwarty końcowy odbiór na telefonie. Plansze referencyjne:

```bash
adb shell am force-stop app.chatra.demo
adb shell am start -n app.chatra.demo/app.chatra.MainActivity --ez frame true --es screen S07
# Analogicznie S08 i S09.
```

## Moduły

Zobacz [ADR-001](../docs/implementacja_android/adr/ADR-001_Provider_i_Room.md): `core:model` (domena i kontrakty), `core:designsystem` (tokeny, Inter, ikony, tła, szkło), `app` (ekrany i warianty).

## Font

Inter 4.001 (OFL, `core/designsystem/INTER_OFL.txt`) w wagach 400–700, ten sam build co web font w pakiecie referencyjnym (G01).

## Liquid Glass (test)

Opcja w Ustawienia → Wygląd (Android 13+). Optyka szkła (shader, pigment, zmrożona kopia tła, ruch pod palcem) i podgląd z kroplą są przeniesione z launchera Luma (`ios27-launcher-android`, `GlassOptics.kt`, `Glass.kt`, `GlassPreview.kt`). Odczyt promieni narożników w `core/designsystem/.../glass/LiquidGlass.kt` pochodzi z [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) (Apache 2.0, `core/designsystem/LIQUID_GLASS_APACHE_LICENSE.txt`).

Blok rozmów w skrzynce jest rysowany jak karta [liquid-glass-react](https://github.com/rdev/liquid-glass-react) (MIT, `core/designsystem/LIQUID_GLASS_REACT_MIT_LICENSE.txt`). Używa ustawień przykładu „User Info Card” i trybu polar z mapą przesunięć biblioteki. W obu motywach bez Over Light, jak karta polar w demie (`glass/LiquidCard.kt`). W ciemnym motywie karta jest przyciemniona czernią 40 % (dodatek Chatry), godziny są białe, a teksty na niej mają cień treści karty biblioteki (`0 2px 12px` czerń 40 %).

Wybraną zakładkę docka znaczy w pełnym Liquid Glass soczewka (`component/DockLens.kt`), zachowaniem jak soczewka paska kart iOS 26 opisana przy LiquidLensView w [LiquidGlassKit](https://github.com/DnV1eX/LiquidGlassKit) (bez kodu tej biblioteki, która nie ma licencji). W spoczynku jest półprzezroczystą pigułką, w ciemnym motywie białą 14 %. Po dotknięciu unosi się w szkło, które powiększa ikony i tło pod sobą. Idzie za palcem, w ruchu się rozciąga, a po puszczeniu przejeżdża na zakładkę pod palcem i tam opada. Proste szkło, zwykłe szkło i tryb matowy mają pigułkę jak dotąd.

Przycisk „Nowa wiadomość” w docku i „Wyślij” w rozmowie są w Liquid Glass niebieskim szkłem barwionym (pigment w kolorze akcji w shaderze OPTICS, `LiquidSurface.tint`). Bez Liquid Glass zostają pełnymi kołami. Pasek rozmowy to + | pole | Podyktuj | Wyślij, wszystkie wysokie na 53 dp (44 z plansz + 9). „Podyktuj” uruchamia systemowe rozpoznawanie mowy, które dopisuje tekst do szkicu. „Zadzwoń” siedzi w nagłówku obok nazwy rozmówcy i otwiera wybieranie numeru (przy kilku numerach z wyborem, `conversation/Caller.kt`). Po wejściu do rozmowy przyciski wykluwają się z pola: + z lewej, a pozostałe dwa z prawej (`conversation/ComposerHatch.kt`). W pełnym Liquid Glass każdy rodzi się jako kropla przy krawędzi pola i odrywa się od niej z przewężeniem. Poza nim przyciski po prostu wyjeżdżają i rosną.

Głosówka (`conversation/VoiceNote.kt`): puste pole podpowiada „Przytrzymaj, by mówić”, a jego przytrzymanie nagrywa z mikrofonu (AMR-NB, format przyjmowany przez operatorów w MMS, do 3 minut). W polu widać czas i falę głośności. Przesunięcie palca w lewo o 96 dp i puszczenie anuluje nagranie. Zwykłe puszczenie dokłada nagranie do szkicu jako załącznik: nad paskiem pojawia się odtwarzacz z krzyżykiem do usunięcia, a „Wyślij” wysyła głosówkę jako MMS (część `audio/amr` z elementem `<audio>` w SMIL). Gdy w polu jest tekst, przytrzymanie dalej zaznacza tekst. W rozmowie głosówka bez tekstu jest odtwarzaczem zamiast dymka. Nagranie wymaga uprawnienia RECORD_AUDIO, o które aplikacja prosi przy pierwszym przytrzymaniu.

Statyczne tło ekranu (gradienty jasnego motywu, tapeta, zdjęcie rozmowy) HWUI rasteryzuje raz do tekstury (`backdropSource(cache = true)`). Ekran i panele szkła próbkują tę teksturę zamiast odtwarzać gradienty przy każdym rysowaniu panelu. To tło jest też oznaczone jako nieruchome (`still = true`). Panele Liquid Glass nad nim (dymki, chipy, nagłówek listy) nie liczą już własnego rozmycia: biorą przesunięty wycinek jednej wspólnej zmrożonej kopii tła, liczonej raz (`Backdrop.frosts`). Tło ma własną warstwę (`graphicsLayer`), więc przerysowanie treści nad nim nie nagrywa go od nowa i nie unieważnia tej kopii. Przejścia między ekranami: położenie sceny (`Backdrop.positionInRoot`) nie jest stanem czytanym w rysowaniu. Gdy scena jedzie razem z ekranem, `Backdrop.moveTo` przestawia tylko przesunięcia warstw w panelach, które ją próbkują, zamiast przerysowywać wszystkie panele w każdej klatce. Każdy panel szkła (`GlassSurface`), kropla wykluwania i scena `page` mają własną warstwę, więc przerysowanie jednego panelu nie nagrywa od nowa ekranu ani sceny pod pozostałymi panelami. Inaczej każdy z nich liczyłby rozmycie od nowa. Przy przewijaniu HWUI liczy dla nich tylko przebieg optyki zamiast rozmycia na każdy panel w każdej klatce. Panele nad treścią (dock, pasek wiadomości, nagłówek rozmowy) liczą rozmycie jak dotąd, bo treść pod nimi naprawdę się zmienia.

Ciemny motyw (z Liquid Glass i bez) ma tapetę „jedwab” launchera Luma (`ios27-launcher-android`, `Wallpaper.kt`, paleta domyślna) zamiast jednolitego koloru: `core/designsystem/.../background/Silk.kt`. Wysoki kontrast i własne tło rozmowy zostają bez tapety.

## CH019–CH021

S10 pokazuje podsumowania z preferencji, aktywnych kart i liczników porządku.
Pro ma własny stan braku oferty; `[CENA]` występuje tylko w ramce fixture.
[Zakres i weryfikacja](../docs/implementacja_android/CH019_CH021_Wdrozenie_i_weryfikacja.md).
[18 projektów i kontrakty stanów CH020](../docs/implementacja_android/CH020_Katalog_projektow_i_stanow.md)
pozostają do akceptacji G09. Katalog dostępny z menu Skrzynki i Pomocy.

CH027–CH028 rozszerzają kolejkę o bezpieczne ponawianie, rekoncyliację, trwałe szkice i atomowe anulowanie.
[Zachowanie, testy i granice odbioru](../docs/implementacja_android/CH027_CH028_Wdrozenie_i_weryfikacja.md).

## CH040–CH044

Wygląd ma cztery kompozycje, Light/Dark/Auto, compact i skalę 1–7; można nadpisać kompozycję konkretnej rozmowy i osobno ją zresetować. Globalne opcje dostępności mają pierwszeństwo. Wariant domyślny zachowuje wzorzec S09.

Blokady są lokalne, tłumią powiadomienia i zachowują SMS/MMS. Kosz zapisuje konkretny zakres wiadomości na 30 dni, umożliwia odzyskanie oraz potwierdzone usunięcie z providera. Nowe wiadomości tego samego wątku pozostają widoczne. Usuwanie po błędzie można ponowić. Baza ma migrację do v6. Prywatność i pomoc opisują faktyczny zakres aplikacji i działają offline.

[Implementacja, testy i ograniczenia odbioru](../docs/implementacja_android/CH040_CH044_Wdrozenie_i_weryfikacja.md).


## CH045–CH049

W pełnym wariancie `chatraBackendOrigin` wskazuje adres HTTPS serwera. `chatraHdPilot` włącza aktywację HD, upload, synchronizację kopert, pobieranie i linki, a `chatraPlayProduct` wskazuje jednorazowy produkt Google Play. Wartości domyślne pozostawiają oba połączenia wyłączone. Opcjonalne FCM wymaga właściwości `chatraFirebaseApiKey`, `chatraFirebaseApplicationId`, `chatraFirebaseSenderId`, `chatraFirebaseProjectId` z jednej aplikacji Firebase. Auto-init i analityka są wyłączone; rejestracja push następuje po aktywacji HD.

[Konfiguracja backendu](../backend/README.md) i [weryfikacja CH045–CH049](../docs/implementacja_android/CH045_CH049_Wdrozenie_i_weryfikacja.md).

## CH050–CH054

Wiadomości HD są częścią rozmowy i galerii; Room v7 przechowuje historię, lokalne pliki, stan odczytu, kursor i zakres kosza. Push uruchamia uwierzytelnioną synchronizację, a pobranie wymaga osobnego działania. WorkManager domyślnie czeka na sieć nietaryfową i wznawia prywatne porcje po restarcie. Dopiero komplet zweryfikowanych i zapisanych plików pozwala potwierdzić pobranie nadawcy. SMS z linkiem jest osobnym szkicem do zatwierdzenia.

[Zakres, dowody i pozostałe próby dostawców](../docs/implementacja_android/CH050_CH054_Wdrozenie_i_weryfikacja.md).

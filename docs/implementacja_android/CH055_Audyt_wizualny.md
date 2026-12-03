# CH055 Audyt wizualny i poprawki

Stan z 13.11.2026. Odbiór CH055 pozostaje otwarty. Materiał bazowy obejmuje wersję `efc7016`, sprzed poprawek tej partii. Zatwierdzone obrazy CH002 zachowują swoje sumy SHA-256. Wyniki dalszych prac zawiera [raport CH056–CH065](CH056_CH065_Wdrozenie_i_weryfikacja.md).

## Materiał bazowy

Zebrano S01–S10 w dwóch przebiegach referencyjnych oraz 40 obrazów dla szerokości 360/430 dp i fontScale 1/2. Każda para kolejnych klatek referencyjnych jest identyczna. Manifest zapisuje APK, źródła, sterownik, API, density i ustawienia. Bazowy renderer Compose działał na emulatorze API 35, a zatwierdzone wzorce HTML pochodzą z S26 Ultra API 37 i Chrome 156. Ta różnica środowisk wymaga uwzględnienia przy końcowej ocenie GPU i typografii. [Manifest](CH055_Android/before/reference_capture.json), [układy adaptacyjne](CH055_Android/before/responsive_capture.json)

Porównywarka oblicza pełny obraz i 161 obszarów ROI. Zapisuje overlay 50%, heatmapy, planszę wszystkich par, powtórzenia oraz próbki tła. Dla ROI wychodzącego poza źródłową planszę S07 zapisuje jawne przycięcie. Pomiar geometrii korzysta z granic dostępności Androida, więc końcowy pomiar linii bazowych fontu pozostaje osobnym krokiem. SSIM używa luminancji, okna 7×7 i kowariancji próbki. Trzypikselowy brzeg jest pomijany wyłącznie w SSIM. Wszystkie piksele uczestniczą w różnicy RGB. [Raport liczbowy](CH055_Android/before/comparison/report.json), [10 par](CH055_Android/before/comparison/all-pairs.jpg)

| Ekran | Piksele z różnicą RGB >3 | Piksele z różnicą RGB >16 | SSIM | ROI |
| --- | --- | --- | --- | --- |
| S01 | 4,405% | 3,444% | 0,93979 | 8 |
| S02 | 8,479% | 6,667% | 0,86911 | 20 |
| S03 | 9,581% | 7,185% | 0,88252 | 12 |
| S04 | 65,271% | 18,048% | 0,89224 | 16 |
| S05 | 56,332% | 4,567% | 0,95796 | 16 |
| S06 | 6,843% | 5,243% | 0,89046 | 16 |
| S07 | 7,476% | 5,310% | 0,90327 | 18 |
| S08 | 7,811% | 6,376% | 0,87600 | 15 |
| S09 | 7,793% | 4,113% | 0,91416 | 19 |
| S10 | 11,445% | 6,446% | 0,87501 | 21 |

Przejrzano wszystkie pary. Żaden ekran bazowy nie osiąga pomocniczego progu SSIM 0,99. Podpisana akceptacja zgodności 1 do 1 wymaga kolejnego porównania po poprawkach.

## Wprowadzone poprawki

- S02 otrzymał właściwy podział szerokości tytułu, przypięcia, licznika i daty.
- S03 uwzględnia CSS content-box, obramowanie i padding dymków. Nagłówek może rosnąć, a historia rezerwuje jego zmierzoną wysokość.
- S04 ma przewijaną treść arkusza, rosnące kafelki i przycisk dopasowany do dużego fontu.
- S05 pozwala zawijać etykiety SIM i układa pola pionowo przy dużej skali tekstu.
- S08 rezerwuje zmierzoną wysokość edytora, zawija wybór SIM i rozdziela nagłówek przy dużym foncie.
- Dock rośnie z fontScale, a listy rezerwują jego rzeczywistą wysokość.
- S10 przywraca literalny opis HD w trybie referencyjnym i ikonę nieznanych nadawców.

## Obserwacje wymagające dalszego odbioru

S04 i S05 w aplikacji pokazują rzeczywistą rozmowę za arkuszem. Bazowy HTML ma inny podkład. Przycisk arkusza jest w aplikacji w pełni osiągalny, podczas gdy źródłowy obszar referencyjny przycina jego dolną część. S07 ma akcję anulowania poza szerokością źródłowej planszy. S09 wymaga dalszego porównania geometrii i zakończeń suwaka. Występują też różnice typograficzne, rastrowania i szkła. Żadna z tych obserwacji nie otrzymała akceptacji odstępstwa.

Po zmianie zakresu urządzeń na sam A15 aktywna bezpieczna blokada ekranu uniemożliwia poprawne przechwycenie interfejsu aplikacji. Próba przechwytywania wykrywa brak kotwic aplikacji i przerywa zapis dowodu. Manifest wcześniejszej nieudanej próby znajduje się w `CH055_Android/diagnostics/locked-reference-attempt.json`.

Do zakończenia pozostają nowe dwa przebiegi S01–S10, macierz 360/390/430 dp × fontScale 1/1,3/2, przegląd GPU na odblokowanym A15, TalkBack i zatwierdzenie nowych podwidoków CH065–CH070. Skrypt przechwytywania obsługuje tę macierz i odtwarza ustawienia urządzenia w `finally`. Testy porównywarki obejmują dziewięć przypadków, w tym zmieniony golden, niepełny zbiór, zły rozmiar, stare XML, ekran blokady i baner powiadomienia.

## Końcowa sesja A15 14.11.2026

Zebrano 20 stabilnych obrazów referencyjnych i kompletną macierz 90 obrazów S01–S10 dla szerokości 360/390/430 dp oraz fontScale 1/1,3/2. Przejrzano dziesięć par referencyjnych i dziewięć plansz macierzy. Sceny adaptacyjne używają działającego zegara demo i systemowego paska stanu. Ich manifest zachowuje flagi zmian kolejnych klatek. [Manifest referencyjny](CH055_Android/a15-after/reference_capture.json), [manifest macierzy](CH055_Android/a15-after/responsive_capture.json), [plansze macierzy](CH055_Android/a15-after/review/360-font2.jpg)

| Ekran | RGB >3 | RGB >16 | SSIM |
| --- | --- | --- | --- |
| S01 | 4.364% | 3.444% | 0.93979 |
| S02 | 8.339% | 6.593% | 0.87085 |
| S03 | 7.357% | 5.497% | 0.89818 |
| S04 | 65.783% | 18.198% | 0.89211 |
| S05 | 57.312% | 5.339% | 0.95612 |
| S06 | 6.844% | 5.243% | 0.89045 |
| S07 | 7.465% | 5.311% | 0.90326 |
| S08 | 7.814% | 6.376% | 0.87598 |
| S09 | 7.745% | 4.112% | 0.91411 |
| S10 | 11.270% | 6.362% | 0.87669 |

Wszystkie powtórzenia referencyjne mają zerową frakcję pikseli przekraczających tolerancję RGB 3. Żaden ekran porównany do zatwierdzonego CH002 nie osiąga pomocniczego progu SSIM 0,99. Odbiór 1 do 1 pozostaje otwarty, w tym podkład S04/S05, typografia i geometria suwaka S09. [Raport ROI i obrazu](CH055_Android/a15-after/comparison/report.json), [dziesięć par](CH055_Android/a15-after/comparison/all-pairs.jpg)

Macierz doprowadziła do poprawek licznika i SIM w S03, filtrów i wyszukiwania S02, etykiet harmonogramu S06, kafelków S04 i nagłówka S08. Cztery testy Compose zaliczone na A15 obejmują te regresje oraz szybkie pisanie i szkic. Dodatkowe przewijanie pięciu ekranów przy 360 dp i fontScale 2 potwierdza obecność etykiet dolnych opcji na 14 przejrzanych widokach. Końcowa pozycja niektórych etykiet wymaga dalszej kontroli pełnej widoczności i rzeczywistego trafienia przyciskiem. [Kontrola przewijania](CH056_CH065_Android/a15-large-font-scroll/report.json)

Pierwszą zasłoniętą serię odrzucono. Błąd obsługi własnego harmonogramu trybu nocnego Samsunga został poprawiony, a poprzednie wartości odtworzono na podstawie historii ustawień. Po końcowej sesji potwierdzono odtworzenie rozmiaru, density, fontu, animacji, lokalizacji aplikacji, powiadomień i czasu wygaszania. [Raport sesji](CH056_CH065_Android/a15-visual-session.json)

TalkBack jest zainstalowany na A15. Ręczny odsłuch i pełny przepływ z czytnikiem oczekują na dostęp właściciela do odblokowanego telefonu.

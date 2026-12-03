# CH064 Kanał testowy i przekazanie

Stan z 13.11.2026. Kanałem roboczym G10 jest Google Play w Polsce. Paczki powstają z wariantu `fullRelease`, z włączonym R8 i usuwaniem nieużywanych zasobów. Wersja ma numer 0.1.0 i `versionCode` 1.

## Artefakty

APK znajduje się w `android/app/build/outputs/apk/full/release/`, a AAB w `android/app/build/outputs/bundle/fullRelease/`. [Raport kontroli APK](CH056_CH065_Android/release-apk.json) zawiera SHA-256, rozmiar, listę uprawnień, stan podpisu oraz wyniki kontroli wyrównania ZIP i segmentów ELF bibliotek 64-bitowych do 16 KB. Po przebudowie raport odtwarza `scripts/ch064_verify_apk.py`.

```sh
python3 scripts/ch064_verify_apk.py android/app/build/outputs/apk/full/release/app-full-release-unsigned.apk --build-tools "$ANDROID_HOME/build-tools/36.1.0" --output android/app/build/reports/release-verification.json
```

Podpis wydawcy korzysta z `android/keystore.properties`, przygotowanego według pliku `.example` w tym samym katalogu. Po podaniu klucza wykonać ponownie `:app:assembleFullRelease :app:bundleFullRelease`. Podpisany APK sprawdzać dodatkowo flagą `--require-signature`. Wydawca zachowuje klucz uploadu i dane odzyskiwania w swoim magazynie sekretów.

## Wymagania Play sprawdzone 13.11.2026

- Nowa aplikacja i aktualizacja telefonu muszą targetować co najmniej API 36 od 31.08.2026. Konfiguracja projektu wskazuje target 36 i compile 37. [Wymagania target API](https://support.google.com/googleplay/android-developer/answer/11926878?hl=en).
- Dostęp do SMS wymaga roli domyślnego klienta oraz deklaracji uprawnień w Play Console. Aplikacja przestaje korzystać z dostępu po utracie roli. Weryfikacja obejmuje istniejące testy cofnięcia roli. [Zasady uprawnień SMS](https://support.google.com/googleplay/android-developer/answer/10208820?hl=en).
- Billing 9.1.0 mieści się w opublikowanym okresie wsparcia wersji 9, którego termin dla nowych aplikacji i aktualizacji przypada 31.08.2028. Odbiór zakupów wymaga produktu i testerów licencjonowanych w Play. [Terminy bibliotek Billing](https://developer.android.com/google/play/billing/deprecation-faq).
- Raport APK sprawdza biblioteki ARM64 i x86_64 oraz wyrównanie ZIP. Samodzielny smoke release i instalacja z uzgodnionego kanału stanowią dalsze etapy odbioru.

## Treść dla testerów

**Nazwa aplikacji**

Chatra

**Krótki opis**

SMS, MMS i lokalny harmonogram wiadomości.

**Opis wersji testowej**

Chatra jest klientem SMS i MMS dla Androida. Po ustawieniu jako domyślna aplikacja wiadomości korzysta z systemowej historii telefonu. Rozmowy, szkice i wyszukiwanie są dostępne lokalnie. Wysyłanie SMS i MMS korzysta z usług operatora.

Możesz przypinać rozmowy, szukać wiadomości, wybierać aktywną kartę SIM oraz zaplanować wysyłkę na tym telefonie. Telefon potrzebuje zasięgu i odpowiednich uprawnień. Zaległe zlecenia obsługuje wybrana polityka spóźnienia. Ustawienia wyglądu obejmują kompozycję, wielkość tekstu, kontrast i ograniczenie przezroczystości.

Chatra HD jest usługą wymagającą odrębnej aktywacji i konfiguracji pilota. Dostępność Pro wynika z oferty Google Play. Wariant bez konfiguracji tych usług pokazuje ich rzeczywisty stan niedostępności. Komunikacja z telefonami z iOS korzysta z SMS lub MMS.

Lista wspieranych konfiguracji operatorów powstaje na podstawie prób fizycznych. Bieżące wyniki i otwarte ograniczenia są w raporcie CH056–CH065.

## Dane prywatności do deklaracji

Historia i indeks wyszukiwania są lokalne. Provider SMS/MMS jest współdzielony z innymi klientami wiadomości. Backup prywatnej bazy, szkiców, kolejki, ustawień i powiązań HD jest wyłączony. Szczegółowy opis działania zawiera ekran Prywatność i [instrukcja backendu](../../backend/README.md).

Przy konfiguracji HD deklaracja obejmuje numer do weryfikacji i routingu, pliki oraz metadane transferu i używane usługi Twilio/FCM. Przy konfiguracji Pro obejmuje weryfikację tokenu zakupu w Google Play. Ostateczny formularz Data safety musi odpowiadać konfiguracji konkretnego AAB i warunkom operatora usługi. Właściciel publikuje adres polityki prywatności, tożsamość operatora i kontakt wsparcia w Play Console oraz uzupełnia te informacje w aplikacji.

## Przekazanie

Pakiet przekazania obejmuje repozytorium Android/backend, [OpenAPI](../../backend/openapi.json), ADR w katalogu `adr/`, [instrukcję utrzymania](CH062_Utrzymanie_i_CI.md), mapowanie R8 i raporty weryfikacji. Zrzuty użyte do sklepu powinny przedstawiać konfigurację przekazywanego wydania i dane testowe. Obrazy źródłowe CH002 dokumentują zatwierdzony projekt.

Do zakończenia CH064 pozostają podpis wydawcy, skonfigurowany kanał testowy, formularze Play i instalacja z tego kanału. Decyzja o publicznym wydaniu następuje po odbiorze produktu CH063.

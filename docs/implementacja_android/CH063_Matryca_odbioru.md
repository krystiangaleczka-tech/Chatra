# CH063 Matryca odbioru produktu

Przegląd techniczny z 13.11.2026. Szczegółowe wyniki CH056–CH065 zawiera [raport wykonania](CH056_CH065_Wdrozenie_i_weryfikacja.md). Kolumna dowodów wskazuje wykonane próby i istniejące zestawy regresji. Status odbioru uwzględnia wymagania backlogu.

| Wymaganie | Zadania | Dowody | Stan odbioru |
| --- | --- | --- | --- |
| S01 nadanie i cofnięcie roli SMS | CH010, CH021, CH056 | `RoleResumeTest`, `SystemIntegrationTest.roleLossBeforeDispatchDoesNotCallTransportAndCancelRestoresDraft`, fizyczne próby QA z przywróceniem roli | Regresja lokalna zaliczona, ręczny przepływ systemowego dialogu pozostaje w odbiorze UI |
| S02 lista, przypięcie, przeczytanie i brak dostępu | CH011, CH022, CH042, CH070 | `SystemIntegrationTest`, `LocalOrganizationTest`, poprawka szerokości tytułu w `InboxScreen` | Gesty i pełne wejście do pierwszej nieprzeczytanej zależą od CH069–CH070 |
| S03 SMS, Unicode, wiele części i raport doręczenia | CH012, CH026, CH027, CH028, CH056 | [Próby A15](CH056_CH065_Android/a15-outgoing/report.json), `SystemIntegrationTest` | Krótki SMS, Unicode i długi SMS zaliczone na Orange, raporty doręczenia zapisane |
| S03 przychodzący SMS bez duplikacji | CH024, CH056 | [Bezpośredni odbiór A15](CH056_CH065_Android/a15-live-incoming.json), `DeviceAcceptanceTest.realIncomingTestPayloadIsReceivedExactlyOnce` | Zaliczony odbiór przez Chatrę QA na A15/Orange, dokładna treść i jedna kopia |
| S03 zachowanie szkicu i historii przy szczegółach | CH012, CH065 | `NavigatorRestoreTest`, współdzielony `ConversationViewModel`, skrypt `ch065_ui_smoke.py` | Przejście UI zaliczone na A15, szkic i widoczne pozycje historii zachowane |
| S04 wybór plików, MMS i wariant HD | CH013, CH031, CH032, CH047–CH053, CH058 | `MmsPipelineTest`, `MediaLifecycleTest`, `HdQueueTest`, testy backendu | MMS ze zdjęciem zaliczony w obu kierunkach na A15/Orange, staging HD pozostaje otwarty |
| S05 zapis, alarm i rzeczywisty SMS po terminie | CH014, CH035–CH037, CH057 | [Harmonogram A15](CH056_CH065_Android/a15-outgoing/schedule-send.log), [alarm w Doze](CH056_CH065_Android/native-alarm-doze.log) | Jedna próba wysyłki po terminie zaliczona |
| S06 zmiana, anulowanie i odzyskanie harmonogramu | CH015, CH028, CH035–CH037, CH057 | `PersistentSchedulesTest`, [restart emulatora](CH056_CH065_Android/reboot-inspect.log), [force stop](CH056_CH065_Android/force-stop/inspect.log) | Próby lokalne zaliczone, zabezpieczony restart telefonu i macierz OEM pozostają otwarte |
| S07 wyszukiwanie, filtry i wiadomość źródłowa | CH016, CH038, CH039, CH059 | `ProviderSearchTest`, `SystemSearchTest`, pomiary 50 tys. wiadomości na S26 i A15 | A15 ma P95 237,94 ms przy 50 tys. wiadomości, startup i GPU pozostają otwarte |
| S08 osobne SMS i grupowy MMS | CH017, CH027, CH032, CH056 | `ScreenModelsTest`, `SystemIntegrationTest.localAndInternationalRecipientShareOneChildAndNeverRevealOtherRecipients`, `MmsPipelineTest` | Grupy i dwa aktywne SIM wymagają dalszych prób operatorów |
| S09 kompozycje, kontrast, skala i szkło | CH018, CH040, CH055, CH060 | `AppearanceTokensTest`, `AppearanceInheritanceTest`, porównania CH055 | Odbiór 1 do 1, GPU i manualna dostępność pozostają otwarte |
| S10 ustawienia, prywatność, pomoc i Pro | CH019, CH041–CH046 | `SettingsAndPlatformTest`, `PreferencesPersistenceTest`, testy backendu zakupów | Oferta i przywrócenie zakupu wymagają konfiguracji Play oraz testerów licencjonowanych |
| HD od uploadu do receipt i linku | CH047–CH053, CH058 | [Backend JUnit](CH056_CH065_Android/backend-junit.xml), `HdQueueTest`, `HdMailboxTest` | Lokalne testy zaliczone, staging HTTPS i usługi aktywacji pozostają do odbioru |
| Backup, migracje i odtworzenie | CH022, CH028, CH035, CH043, CH054, CH061 | [Migracje Room](CH056_CH065_Android/room-migrations.log), `BackupPolicyTest`, `InstallationKeyTest`, `HdQueueTest.restoredQueueRequiresActivationWhenServerBindingWasLost` | Migracje i polityka zaliczone lokalnie, odtworzenie z kanału dystrybucji pozostaje otwarte |
| Powtarzalny build, CI i utrzymanie | CH004, CH054, CH062 | [Instrukcja CI](CH062_Utrzymanie_i_CI.md), lokalny build/lint/JVM, workflow GitHub | Zdalny przebieg z opublikowanego commitu i próba stagingu pozostają otwarte |
| Minifikowany APK/AAB i kanał testowy | CH063, CH064 | [Raport APK](CH056_CH065_Android/release-apk.json), [przekazanie](CH064_Kanal_testowy_i_przekazanie.md) | Podpis wydawcy, formularze Play i instalacja z kanału testowego pozostają otwarte |
| UX01 karta kontaktu i szczegóły | CH065 | `ConversationDetailsScreen`, nowe trasy z zapisem stanu, `NavigatorRestoreTest` | Trzy testy Compose i siedem kontroli zwykłego UI zaliczone na A15, referencja UX i TalkBack pozostają w odbiorze |
| UX02 wspólne media i galeria | CH066 | Port `MediaGallery`, testy relacji MMS i HD | Podwidok galerii oczekuje wdrożenia CH066 |
| UX03 kolaże i podgląd | CH067 | Karta HD z trzema miniaturami i licznikiem, lokalne testy mediów | Pełny kolaż MMS i podgląd oczekują CH067 |
| UX04 indywidualny wygląd rozmowy | CH068 | Dziedziczenie kompozycji CH040, wybór z karty CH065 | Pełny zakres CH068 i jego referencja UX pozostają otwarte |
| UX05 gesty i menu z odpowiednikami dostępnymi | CH069 | Menu długiego przytrzymania w S02 | Gesty i ich pełna macierz dostępności oczekują CH069 |
| UX06 nieprzeczytane i zakotwiczenie | CH070 | Oznaczanie widocznych referencji, zakotwiczenie wyniku wyszukiwania | Pełny punkt wejścia do pierwszej nieprzeczytanej oczekuje CH070 |

## Decyzja techniczna

Pełny odbiór produktu pozostaje otwarty. Wymaga zamknięcia dowodów fizycznych, usług HD i Play, porównań wizualnych oraz rozszerzeń CH066–CH070 wskazanych jako zależności CH063 w backlogu. Testy opcjonalnego eksportu i badanie RCS są opisane w CH071–CH072.

Autor przeglądu technicznego — Codex. Akceptacja wydania przez właściciela produktu pozostaje do odnotowania po spełnieniu tych zależności.

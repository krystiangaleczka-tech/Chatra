# CH072 TelephonyMessagingKit i alternatywny transport Androida

Badanie z 3.12.2026 na podstawie oficjalnej dokumentacji Apple i Androida. Zadanie jest spike'iem poza bramką pierwszego wydania (P2). Nie powstał kod produkcyjny.

## Apple TelephonyMessagingKit

| Pytanie | Ustalenie |
| --- | --- |
| Dostępność | iOS 26.0 i nowsze, wyłącznie iPhone. Brak działania na iPadOS, visionOS i Mac Catalyst. |
| Uprawnienie | Entitlement `com.apple.developer.carrier-messaging-app`. API działa dopiero, gdy użytkownik wybierze aplikację jako domyślną aplikację wiadomości operatora. |
| Region | Konto użytkownika zarejestrowane w UE i urządzenie fizycznie w UE. Polska spełnia warunek. Testy deweloperskie są możliwe we wszystkich regionach z profilem dostarczonym przez Apple. |
| Transporty | SMS, MMS i RCS, jeżeli operator udostępnia RCS. RCS obejmuje czaty grupowe i chatboty. |
| Główne API | `TelephonyMessagingSession` (współdzielona sesja), asynchroniczne sekwencje wiadomości przychodzących dla każdej usługi, osobne metody `send` per usługa, `RCSGroupContext`, `RCSFileTransferMetadata`. |
| iMessage | Framework nie daje dostępu do iMessage. Wiadomości iMessage pozostają w aplikacji Wiadomości Apple. |
| Historia | Dokumentacja nie opisuje importu istniejącej historii z Wiadomości. Do potwierdzenia na urządzeniu; zakładamy brak dostępu do historii sprzed wyboru aplikacji. |

Źródła: [TelephonyMessagingKit](https://developer.apple.com/documentation/telephonymessagingkit), [Creating a carrier messaging app](https://developer.apple.com/documentation/telephonymessagingkit/creating-a-carrier-messaging-app), [wątek o testach poza UE](https://developer.apple.com/forums/thread/809432), [heise: otwarcie funkcji telefonu w UE](https://heise.de/-10440745).

### Wniosek dla Chatry

Wersja iOS byłaby osobnym klientem natywnym (Swift/SwiftUI). Część domenowa (licznik SMS, modele, reguły harmonogramu) mogłaby trafić do Kotlin Multiplatform, ale interfejs, magazyn i transport trzeba napisać od nowa. Wymagane są program Apple Developer (99 USD rocznie) i wniosek o entitlement. Rynek jest ograniczony do UE, a użytkownik musi świadomie zmienić domyślną aplikację wiadomości operatora. iMessage dalej obsługuje Apple, więc rozmowy iPhone–iPhone nie przejdą przez Chatrę.

## Android AlternativeMessageTransportService (API 37)

| Pytanie | Ustalenie |
| --- | --- |
| Dostępność | Pakiet `android.service.messaging`, dodany w API 37 (Android 17). |
| Kto implementuje | Domyślna aplikacja SMS. Usługa musi wymagać `android.permission.BIND_ALTERNATIVE_MESSAGE_TRANSPORT_SERVICE` i mieć akcję `android.service.messaging.AlternativeMessageTransportService`. |
| Przebieg | Gdy system wysyła SMS lub MMS, Telephony sprawdza usługę domyślnej aplikacji SMS, wiąże się z nią i prosi o „upgrade” wiadomości na własny transport. Po akceptacji aplikacja sama wysyła wiadomość i przenosi ją z OUTBOX do SENT albo FAILED. |
| API | `onMessageUpgradeRequested(Uri contentUri, Consumer<Integer> upgradeStatus)`, wynik `UPGRADE_STATUS_ACCEPTED` albo `UPGRADE_STATUS_REJECTED`. |
| Interoperacyjność | Usługa nie daje dostępu do RCS Google ani operatora. Alternatywny transport musi należeć do aplikacji, czyli w Chatrze byłby to Chatra HD. |

Źródła: [android.service.messaging](https://developer.android.com/reference/android/service/messaging/package-summary), [AlternativeMessageTransportService](https://developer.android.com/reference/android/service/messaging/AlternativeMessageTransportService), [zmiany API 37 w android.telephony](https://developer.android.com/sdk/api_diff/37/changes/pkg_android.telephony).

### Wniosek dla Chatry

Chatra wysyła własne wiadomości przez własną kolejkę i sama wybiera transport. AMTS przydaje się tylko dla SMS-ów wysyłanych przez system lub inne źródła (Asystent, Android Auto, zegarek, aplikacje używające `SmsManager`), które Chatra mogłaby przejąć do kolejki HD. Chatra HD przenosi dziś media, a nie tekst, więc korzyść jest mała. Test wymaga urządzenia z API 37. Samsung A15 ma API 36. S26 Ultra używany wcześniej w CH035–CH039 ma API 37.

## Macierz ryzyk i decyzja

| Kierunek | Koszt | Główne ryzyka | Bramka prototypu | Decyzja |
| --- | --- | --- | --- | --- |
| iOS przez TelephonyMessagingKit | 40–80 osobodni na klienta iOS, 99 USD/rok, wniosek o entitlement | Tylko UE, brak iMessage, nieznany dostęp do historii, zgłaszane na forum błędy budzenia aplikacji w tle w iOS 26.x | Entitlement przyznany, iPhone z kartą PL, odbiór SMS/MMS/RCS i historia sprawdzone na urządzeniu | **No-go dla 1.0.** Powrót po wydaniu Androida i potwierdzeniu popytu. |
| AMTS na Androidzie 17 | 2–3 osobodni na spike | Mała wartość bez tekstu w HD, zachowanie OEM, ryzyko podwójnej wysyłki przy odrzuceniu po timeoucie | Telefon z API 37, test akceptacji i odrzucenia, brak duplikatu w providerze | **No-go dla 1.0.** Spike w 1.1, jeżeli HD dostanie wiadomości tekstowe. |

Żaden z kierunków nie obiecuje dostępu do iMessage ani RCS Google. Pierwsze wydanie Androida nie zależy od tego badania.

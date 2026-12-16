# Przegląd otwartych PR Codex #19–#27 (8.12.2026)

PR #19–#27 to łańcuch 37 commitów z 20–26.11.2026, zbudowany na `494809d`. Po scaleniu #28 (CH055–CH072) w `main` jest inna, równoległa implementacja tych samych ekranów: szczegóły rozmowy, galeria, eksport, wygląd rozmowy, szybkie akcje. Scalenie łańcucha daje konflikty w 32 plikach, więc przeniesiono tylko poprawki we wspólnym kodzie.

## Przeniesione

| Poprawka | Źródło | Zmiana w `main` |
| --- | --- | --- |
| Ręczne „nieprzeczytane” zostaje lokalne | 60e0b4e, 8542975 | `markUnread` zapisywał `read=0` w providerze dla całego wątku. Plakietka pokazywała wtedy wszystkie przychodzące (np. 450), rozmowa dociągała do 20 stron, a inne aplikacje SMS widziały stare wiadomości jako nowe. Teraz zmienia się tylko flaga `manualUnread`. `ConversationSummary.markedUnread` pozwala CH070 postawić separator „1 nieprzeczytana” nad ostatnią przychodzącą bez dociągania stron. Pokazanie rozmowy zdejmuje flagę. |
| Brak powiadomienia za ręczne „nieprzeczytane” | 8542975 | Powiadomienie pojawia się tylko przy nieprzeczytanych wiadomościach z providera. |
| `unreadRefs` tylko dla przychodzących | 9b6a8ee | Wychodząca wiadomość z `read=0` nie zawyża licznika ani nie jest oznaczana jako przeczytana. |
| HD: `shown` tylko dla przychodzących i nie w koszu | 9b6a8ee | Ten sam warunek co licznik. |
| Karta SIM odczytywana w kolejce SMS | 9899182 | `PersistentSmsQueue` brał etykietę z migawki `SimRepository`. W workerze po restarcie migawka mogła być pusta: sprawdzenie przechodziło, a `first { … }` rzucało wyjątek. Teraz karta jest czytana z `SubscriptionManager` w tym samym miejscu, gdzie jest sprawdzana. |
| Błąd zapisu preferowanej karty | 6029fc5, 2d9c977 | Wyjątek w `preferSim` nie przerywa ekranu. Szkic zostaje, pojawia się komunikat, a ponowny wybór go czyści. |
| Harmonogram „Pytaj” po wymuszonym zatrzymaniu | 1a1ddd0 | Room pamiętał rejestrację alarmu, choć system go skasował. Przy następnym uruchomieniu wiadomość „Pytaj” w tolerancji alarmu wychodziła bez pytania. Teraz bez istniejącego `PendingIntent` przechodzi do „wymaga decyzji”. Alarm już dostarczony, którego callback czeka w WorkManagerze, nadal się liczy: po dostarczeniu system może zwolnić `PendingIntent`, a startowe `reconcile` uruchamia ten sam worker (`PlatformScheduleAlarmsTest`). |
| HD: historia jednej rozmowy | 432a954 | `observeConversation` zamiast wszystkich rekordów HD. Postęp pobierania w innej rozmowie nie przelicza otwartej historii. |
| Podgląd plików wysyłanego MMS-a | 8542975 | Dymek „Wysyłanie” pokazuje załączniki ze szkicu, zanim system zapisze MMS w providerze. |
| Demo nie dzwoni pod numery z danych testowych | 5da816b | „Zadzwoń” jest wyłączone w demo z wyjaśnieniem. |
| Test przerwanej migracji 6→7 | cd7b7ba | Przerwana migracja się wycofuje, a ponowna zachowuje szkic, harmonogram i kosz. |

## Pominięte

- Równoległe implementacje ekranów (szczegóły, galeria, eksport, wygląd z tapetą, szybkie akcje, nawigacja). `main` ma własne, odebrane na A15.
- Per-rozmowa podgląd w powiadomieniach (92cf79c). `main` nie ma tego ustawienia.
- Zmiany arkuszy dla dużego tekstu (c456dfe). `main` ma już `heightIn` w tych miejscach (CH060).
- Skrypty i zadania CI emulatora z łańcucha (`ch062_*`, `ch064_*`, `ch057_*`). `main` ma własne CI, kontrolę 16 KiB i test zasad kopii zapasowej (`BackupPolicyTest`).
- `debounce(50)` w wyszukiwaniu: usunięty w `main` przy optymalizacji CH059.

## Weryfikacja

| Zakres | Wynik |
| --- | --- |
| Testy JVM (core:model, core:testing, app demo i full) | 141, 0 błędów; nowe: `UnreadAnchorTest` (ręczne „nieprzeczytane”), `ScreenModelsTest` (błąd zapisu karty) |
| Kompilacja testów instrumentacyjnych (app full i demo, core:database) | Zaliczona |
| Lint demo i full | Zaliczony |
| `SystemIntegrationTest`, `PersistentSchedulesTest`, `DatabaseTest` | Wymagają emulatora (CI). Lokalnie nie było urządzenia. |

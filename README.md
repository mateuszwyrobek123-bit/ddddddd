# Galaxycode-og-minestar-items 1.1.0

Plugin Spigot/Paper (Bukkit) na 1.21 – 1.21.11, Java 21. CustomModelData to 1001, a itemy na tym samym przedmiocie mają kolejne numery (pod resource pack). Po aktualizacji usuń stary config.yml z serwera.

## Budowanie
- GitHub: po wrzuceniu repo wejdź w zakładkę **Actions** -> build -> pobierz artefakt z JAR-em.
- Lokalnie: `mvn package` (JAR w `target/`).

## Komendy (uprawnienie minestar.admin; reload: minestar.reload)
| Komenda | Opis |
|---|---|
| /galaxycode-minestar-og-items gui | edytor itemów (LPM edycja, PPM odbiór) |
| /galaxycode-minestar-og-items reload, cooldowns, drop, resethearts | narzędzia |
| /galaxycode-minestar-wand | różdżka do zaznaczania (LPM/PPM) |
| /galaxycode-minestar-create <nazwa> | tworzy region |
| /galaxycode-minestar-delete <nazwa> | usuwa region |
| /galaxycode-minestar-panel | panel edycji regionów |
| /galaxycode-minestar-setspawn | miejsce odrodzenia po śmierci z czaszką (/gs-set-spawn) |
| /galaxycode-give <gracz, all, random> <item> [ilość] | daje item |

Dla wszystkich graczy: /galaxycode-minestar-effects, -notices, -stattrack.

## Blokowanie itemów na spawnie
1. /galaxycode-minestar-wand i zaznacz dwa rogi (także wysokość).
2. /galaxycode-minestar-create spawn (nazwa `spawn` jest już w `blockedRegions`).

Łuk kupidyna działa tylko w regionie `event` (`cupidBowRegion` w config.yml).

## Ograniczenia
- Regiony są własne, plugin nie czyta WorldGuarda.
- "Klan" przy miłości na zabój to drużyna ze scoreboardu (/team).
- Eliksir szczęścia działa na dropy tego pluginu (brak integracji z generatorami).
- Ulepszanie smoczej siekiery w kowadle nie jest zrobione.
- `storageConfig`: obsługiwany tylko zapis do plików (FLAT).
- `locations` z data.yml nie jest używane.

## Skróty komend
Każda komenda ma skrót `/ms-...` i `/g-ms-...`, np. `/ms-gui`, `/ms-setspawn`, `/ms-give`.

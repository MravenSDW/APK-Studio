# APK Studio

Aplikacja Android do zamiany lokalnych projektów HTML w podpisane pliki APK.

1. Zaimportuj HTML albo ZIP z plikiem startowym i zasobami.
2. Ustaw nazwę, identyfikator pakietu, wersję i opcjonalnie własną ikonę.
3. Wybierz **Generuj APK** i zapisz plik w wybranym katalogu.

APK Studio przechowuje projekty lokalnie. Podczas generowania używa dołączonego
szablonu aplikacji WebView i podpisuje wynik kluczem z Android Keystore.
Aktualizacje wygenerowanej aplikacji wymagają tego samego identyfikatora oraz
tego samego klucza. Zachowaj dane APK Studio, jeśli chcesz generować aktualizacje
wcześniejszych APK.

ZIP może zawierać HTML, CSS, JavaScript i inne lokalne zasoby, do 64 MB po
rozpakowaniu. Wygenerowane aplikacje używają lokalnej zawartości. Minimalna
wersja systemu to Android 8.0 (API 26).

## Kompilacja

Użyj JDK 17, Gradle 8.9, Android SDK 35 i Build Tools 35.0.0.

```sh
gradle :app:assembleDebug :app:assembleDebugAndroidTest
bash scripts/test-generated-apk.sh
```

Skrypt testowy wymaga uruchomionego emulatora lub urządzenia z ADB. GitHub Actions
buduje APK Studio, a następnie generuje testowy APK na emulatorze i sprawdza jego
podpis, instalację i renderowanie lokalnego HTML.

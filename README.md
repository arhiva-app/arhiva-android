# Arhiva — Android (probna)

Android omotač (Capacitor 8.5.2) oko web Arhive. Probna verzija učitava Arhivu sa
https://arhiva-app.github.io/arhiva/ — izmene u Arhivi stižu ponovnim otvaranjem aplikacije.
Nov APK treba samo kad se menja Android deo (dodaci, dozvole, ikonica).

Most ka telefonu (`cap/capacitor.js`, `cap/arhiva-native.js`) je u web Arhivi i učitava se samo u ovoj aplikaciji.

Oznaka paketa (B1-3, 7.12.2026): `lifearchive.app` (applicationId = namespace; Java u `lifearchive/app/`), ranije `com.arhiva.probna`.
Potpis isti ključ (`sm/kljucevi/arhiva-probna.jks`, SHA-1 53:F8:AF:63:…:D3:23). Drive: Android OAuth klijent u Google Cloud-u za `lifearchive.app` + taj SHA-1.
Nova oznaka = druga aplikacija na telefonu (stara ostaje dok je Zoran ne ukloni; podaci se prenose ZIP kopijom).

Najnoviji APK: https://github.com/arhiva-app/arhiva-android/releases/latest/download/Arhiva-probna.apk

v339: dodat zvanični dodatak `@capacitor/network` (tip mreže za „Drive samo preko Wi-Fi“; dozvola ACCESS_NETWORK_STATE, bez pitanja korisnika).

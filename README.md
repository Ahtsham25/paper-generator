# Paper Generator (PG)

Professional animated paper generator app — monogram logo, launcher splash,
Classes 9–12, subjects and named chapters per class, first chapter free and
the rest locked, Pick & Drop question selection with live marks counter,
separate MCQ / Short / Long / Quick Check sections, Urdu + English + Bilingual,
institute name, A4 paper in 3 versions (Standard / Table / Spacious),
adjustable font size, print / save PDF.

3,578 questions included (Class 9 ICT, Class 10 Computer Science, Chemistry, Physics).

Unlock code for locked chapters: `PG2026` (change it in index.html before publishing).

## Web / GitHub Pages
Upload this repo to GitHub. Settings -> Pages -> Branch: main.
Note: the web app file is `app/src/main/assets/index.html`;
copy it to repo root as `index.html` if you also want GitHub Pages.

## Android APK + AAB (GitHub Actions)
Push to `main` (or run the workflow manually from the Actions tab).
The workflow `.github/workflows/build.yml` builds:
- Debug + Release APK (artifact: paper-generator-apk)
- Release AAB for Play Store (artifact: paper-generator-aab)

## Play Store signing
Create a keystore once:
```
keytool -genkeypair -v -keystore release.keystore -alias papergenerator -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 release.keystore
```
Add GitHub repo Secrets: KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD.
Then the workflow produces a signed AAB ready for Play Console upload.
Keep the keystore safe — losing it means you cannot update the app on Play Store.

## AdMob Ads
Ads are integrated in the Android app:
- **Rewarded ad** — locked chapters unlock only after watching a rewarded ad.
  Unlock lasts for that session only; closing and reopening the app requires watching again.
- **Banner ad** — fixed at the bottom.
- **Interstitial ad** — shown after every second paper generation.
- **App Open ad unit ID** is defined in MainActivity for launch ads.

Before publishing, replace Google's TEST IDs with your own AdMob IDs:
1. AdMob App ID in `app/src/main/AndroidManifest.xml` (APPLICATION_ID meta-data).
2. BANNER_ID, INTERSTITIAL_ID, REWARDED_ID, APP_OPEN_ID in
   `app/src/main/java/com/papergenerator/app/MainActivity.java`.
Create these ad units in your AdMob account: Banner, Interstitial, Rewarded, App Open.
Also add an `app-ads.txt` file to your developer website as AdMob requires.

## Premium Accounts (per class)
Plans: 1 month Rs 500, 3 months Rs 1,000, 1 year Rs 4,000 — per class (9/10/11/12 separately).
Current flow: user enters Gmail in the app, taps Buy, and a WhatsApp message with
class/plan/Gmail is sent to the owner; owner activates the plan for that Gmail.
For full automatic accounts, connect Firebase Authentication (Google Sign-In) +
Firestore (users/{gmail}: class, plan, expiry) and check expiry in the app;
or Google Play Billing for in-app purchases. The UI for plans/login is ready in the app.

## Anti-leak
Copy, cut, right-click and text selection are disabled in the app.
Note: no app can be made 100% leak-proof; for stronger protection, serve questions
from a server (Firebase) after login instead of embedding them, and enable
Play Store app signing + code obfuscation (R8) for release builds.

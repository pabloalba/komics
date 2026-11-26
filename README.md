Comic Magic Reader
======

Android comics reader for ZIP/CBZ and RAR/CBR archives.

## Build

Open the repository in Android Studio or run `./gradlew :app:assembleDebug`.
The project targets Android 16 (API 36) and currently supports Android 5.0
(API 21) and newer.

For a Play release, provide `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`,
`RELEASE_KEY_ALIAS`, and `RELEASE_KEY_PASSWORD` as private Gradle properties
using the existing Play upload key. Do not commit the keystore or passwords.

## Storage access

On first launch, choose a base comics folder with Android's system folder
picker. Komics can browse that folder and its subfolders only. The grant is
remembered across launches; use **Choose comics folder** to change it.

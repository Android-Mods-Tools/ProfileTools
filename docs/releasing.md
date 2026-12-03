# Release APK

Restore the Profile Tools distribution keystore and password under the ignored `.signing/` directory as `release.keystore` and `password`. Keep the existing key for updates. Store the backup in the designated Profile Tools signing folder.

With JDK 21 and Android SDK 37.2 / Build Tools 37.0.0:

```sh
./gradlew :app:assembleRelease :app:lintRelease
tools/sign-release.sh
```

Attach only the signed APK from `dist/` to the GitHub release. You can use Android SDK's `apksigner verify --print-certs` to check the distributed APK after download.

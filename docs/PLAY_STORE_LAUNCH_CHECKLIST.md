# Guía de Lanzamiento en Google Play Console — Fami (`app.somosfami`)

> **Cuenta Developer:** JCP Studio (Account ID `9172137095434747614`)  
> **Flavors configurados en `app/build.gradle.kts` (`v4.0.0`, Build `30`):**
> - `playStore`: `.aab` limpio sin `REQUEST_INSTALL_PACKAGES` y con `BuildConfig.ENABLE_OTA_UPDATES = false`.
> - `directApk`: `.apk` con auto-actualización OTA SHA-256 (`ENABLE_OTA_UPDATES = true`) para `somosfami.app`.

---

## 1. Generar el `.aab` para Google Play Console
- En GitHub Actions, cada push a `main` compila y adjunta automáticamente el artefacto **`Fami-playStore-release-aab`** (`app-playStore-release.aab`).
- En local con Android SDK:
  ```powershell
  .\gradlew.bat bundlePlayStoreRelease
  ```
  El archivo se genera en: `app/build/outputs/bundle/playStoreRelease/app-playStore-release.aab`.

## 2. Desplegar Reglas y Cloud Functions de Firebase (Obligatorio antes del release público)
Ejecuta `./deploy-firebase.sh` o manualmente:
```bash
firebase deploy --only database,storage,functions
```
Configura el secreto de Gemini en el servidor (una sola vez):
```bash
firebase functions:secrets:set GEMINI_API_KEY
```

## 3. Migrar `fami-release-key.jks` fuera de Git a GitHub Secrets (Recomendado antes de Play Store)
1. Activa **Play App Signing** al subir tu primer `.aab` en Google Play Console.
2. En GitHub > *Settings > Secrets and variables > Actions*, agrega:
   - `FAMI_KEYSTORE_BASE64` (contenido base64 de `app/fami-release-key.jks`)
   - `STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`
3. Actualiza `.github/workflows/android-build.yml` para decodificar `FAMI_KEYSTORE_BASE64` antes del build y luego ejecuta:
   ```bash
   git rm --cached app/fami-release-key.jks
   ```

## 4. Formulario Data Safety & Permisos en Play Console
- **Cámara (`CAMERA`):** opcional, solo al escanear facturas o recibos.
- **Notificaciones (`POST_NOTIFICATIONS`):** opcional, avisos de tareas del hogar.
- **Biometría (`USE_BIOMETRIC`):** opcional para desbloqueo local.
- **Telemetría:** First-party agregada y anónima (`analytics_monthly/`), cero PII y **0 SDKs publicitarios**.
- **URL de Privacidad:** `https://somosfami.app/privacy.html`
- **URL de Eliminación de Cuenta:** `https://somosfami.app/delete-account.html`

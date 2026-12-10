# 03 — Capacitor Integration

- **Packages Installed (`frontend/package.json`):**
  - `@capacitor/core@^6.2.0`
  - `@capacitor/android@^6.2.0`
  - `@capacitor/cli@^6.2.0` (devDependency)
- **Configuration (`frontend/capacitor.config.ts`):**
  - `appId`: `com.vaasudhawale.lifelens`
  - `appName`: `LifeLens AI`
  - `webDir`: `dist` (existing Vite production build)
  - `server.androidScheme`: `https`
  - `android.allowMixedContent`: `false`
  - `android.webContentsDebuggingEnabled`: `false`
  - `plugins.SplashScreen.backgroundColor`: `#090b0a`
- **Native Project Location:** `frontend/android/`
- **npm Scripts Added:** `cap:sync`, `android:sync`, `android:open`

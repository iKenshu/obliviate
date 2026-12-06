# CLAUDE.md

Cliente de Twitch de terceros para Android TV. Ver [README.md](README.md) (estado, módulos, medidas) y [PRODUCT.md](PRODUCT.md) (usuarios, principios, restricciones).

## Reglas del proyecto

- **Idioma de la UI: inglés y español.** Todo texto de usuario va en `res/values/strings.xml` (inglés, por defecto) y `res/values-es/strings.xml`, y se lee con `t(R.string.…)` / `tp(R.plurals.…)` de `AppText.kt`; nunca literales en el código. El idioma sigue al de la TV y se cambia en Ajustes. Código y commits en inglés.
- **TV, 10 pies, solo D-pad.** Todo elemento enfocable necesita estado de foco visible; texto legible desde el sofá; márgenes seguros por overscan. El foco no debe cambiar el tamaño del layout (reservar el espacio).
- **Ligereza ante todo.** Nada que cueste rendimiento en el reproductor o el chat. Mide en build **release**; el debug de Compose es mucho más lento.
- **Tema «Transmisión»** (`app/.../ui/Theme.kt`): ciruela (`Bg`, `Panel`, `PanelRaised`), texto `Ink`/`Muted`. El magenta `Signal` es solo para EN VIVO y avisos; no lo uses como decoración.
- **Módulos:** `chat`, `emotes`, `stream` y `api` son Kotlin/JVM puro, sin Android. Mantén ahí la lógica testeable; `app` solo UI, ViewModels y Android.
- El nombre de la app registrada no puede contener "Twitch" ni usar su logo.

## Comandos

```bash
./gradlew :chat:test :emotes:test :stream:test :api:test   # pruebas JVM
./gradlew :app:installDebug                               # instalar en el TV por adb
scripts/perf.sh install | run <canal> | hud 300 | trace 20
```

Si Gradle no encuentra Java: `export JAVA_HOME=/opt/homebrew/opt/openjdk@17`.

## Probar en el TV por adb

- Ruta de adb: `/opt/homebrew/share/android-commandlinetools/platform-tools/adb`. El TV estaba en `192.168.1.8:5555` (la IP cambia; confírmala con `adb devices`) (`adb connect` si no aparece en `adb devices`).
- Lanzar la app con `adb shell monkey -p io.github.ttvclient -c android.intent.category.LEANBACK_LAUNCHER 1`; `am start` con la actividad resuelta falla.
- Espera a que el inicio termine de cargar antes de mandar teclas (`input keyevent`), o van a la barra lateral.
- Capturas: `adb exec-out screencap -p > archivo.png`. El video (`SurfaceView`) sale negro en la captura aunque se reproduzca.
- **No cambies ajustes del sistema del TV por adb** al probar; la reproducción ya mantiene la pantalla encendida. Cuidado con teclas sueltas: han abierto Disney+ u otras apps.
- El reloj del TV puede ir adelantado (se midió +1,5 s con hora automática activada). La app lo compensa con el `SERVER-TIME` de la lista maestra (`stream/ClockSkew`; el valor sale en logcat como `PerfHud: clock_skew_ms`). No compares tiempos del TV con los de Twitch sin restarlo.
- Al abrir la app la primera vez, el input de TV (`com.realtek.tv`) puede quedarse con el foco; reabrir lo arregla.

## Dónde está cada cosa

- Inicio: `app/.../ui/FollowingScreen.kt` (`LiveCard`, `OfflineRail`, cabecera) + `following/FollowingViewModel.kt`.
- Búsqueda: `ui/SearchScreen.kt` + `search/SearchViewModel.kt`. Al pulsar Abajo en el campo, el foco pasa a la primera fila de resultados.
- Reproductor: `ui/PlayerScreen.kt`, `ui/PlayerControls.kt`, `player/`. VODs: `ui/VodPlayerScreen.kt`.
- Anuncios y latencia: `stream/` (`AdPlaylistFilter`, `BackupPlaylist`, `LowLatencyPlaylist`, `ClockSkew`, `CatchUpSpeed`).
- API de Twitch: `api/HelixClient.kt` (Helix), `TwitchIdClient.kt` (device-code).

## Convenciones de git

Rama principal: `main`; el trabajo va en ramas y entra por PR. Commits cortos con prefijo de área (`Chat:`, `Player:`, `Home:`…). No hacer push ni commit sin que se pida.

## Notas de diseño

Las decisiones de diseño tomadas (layout de la fila principal, orden de filas, Continuar viendo, banner, Ajustes) están en [docs/design-decisions.md](docs/design-decisions.md). Léelas antes de cambiar el layout del Inicio.

`.impeccable/` guarda estado de la herramienta de diseño y está en `.gitignore`.

# ttv-client

Cliente de Twitch de terceros para Android TV (Kotlin + Compose for TV), pensado para el control remoto con D-pad. Interfaz en español. Abres la app, ves quién está en vivo, pulsas OK y ves el directo con baja latencia y chat con emotes de terceros al lado.

## Qué hace hoy

- **Inicio (Siguiendo):** cuadrícula de canales seguidos que están en vivo, "Populares en Twitch" debajo, y una barra izquierda con los canales sin conexión (OK abre sus videos). Tema «Transmisión»: ciruela con magenta reservado para EN VIVO.
- **Búsqueda de canales** desde el botón Buscar del inicio; los resultados se navegan con el D-pad.
- **Login** con el flujo de código de dispositivo (código + QR, se aprueba en twitch.tv/activate). El video funciona sin cuenta; con cuenta se añade la lista de seguidos.
- **Reproductor en vivo** (Media3) con latencia objetivo de 5 s, anuncios cosidos omitidos usando una playlist de respaldo, y barra de control reducida.
- **Chat de solo lectura** (IRC anónimo) con emotes de Twitch, 7TV, BTTV y FFZ, enlaces con vista previa, GIFs en línea y resaltado de subs, resubs, regalos, raids y primer mensaje.
- **Página de canal y VODs** con chat reproducido en sincronía y línea de tiempo enfocable con avance acelerado.

## Módulos

| Módulo | Tipo | Contenido |
|---|---|---|
| `chat` | Kotlin/JVM | Parser IRCv3 (`IrcMessage`), `ChatMessage`, `TwitchChatClient` (IRC sobre WebSocket, `justinfan`, reconexión con backoff), resaltados, enlaces, chat de VODs |
| `emotes` | Kotlin/JVM | Clientes de 7TV, BTTV y FFZ, `EmoteRepository` (canal > global, 7TV > BTTV > FFZ), `MessageTokenizer` (incluye zero-width) |
| `stream` | Kotlin/JVM | `TwitchStreamClient` (token GQL + usher), `MasterPlaylist`, filtrado de anuncios (`AdPlaylistFilter`, `BackupPlaylist`), `LowLatencyPlaylist` |
| `api` | Kotlin/JVM | `HelixClient` (seguidos, en vivo, populares, búsqueda, videos), `TwitchIdClient` (device-code), `TwitchSession` |
| `app` | Android | Pantallas Compose (`ui/`), ViewModels por función (`following/`, `search/`, `channel/`, `player/`, `auth/`), imágenes con Coil 3, `PerfMonitor` |

`chat`, `emotes`, `stream` y `api` no dependen de Android: sus pruebas corren en el JVM en segundos.

Más contexto de producto en [PRODUCT.md](PRODUCT.md). Convenciones para trabajar en el repo en [CLAUDE.md](CLAUDE.md).

## Compilar y probar

Requiere un JDK reciente (el proyecto compila con Gradle 9.9.1, AGP 9.5.1 y Kotlin 2.4.21; el bytecode es Java 17) y Android SDK 35 (`local.properties` apunta al SDK).

La app necesita el client id de una aplicación registrada en [dev.twitch.tv](https://dev.twitch.tv/console) (Device Code Grant). No va en git: copia `local.properties.example` a `local.properties` y rellena `twitch.clientId`, o define la variable de entorno `TWITCH_CLIENT_ID`.

```bash
./gradlew :chat:test :emotes:test :stream:test :api:test    # pruebas offline
./gradlew :chat:test :emotes:test :stream:test -PliveTests  # + pruebas contra Twitch IRC, GQL/usher, 7TV, BTTV, FFZ reales
#   canal en vivo para :stream: -Pchannel=<login> (por defecto ohnepixel)
./gradlew :app:installDebug                       # instala el debug en el TV conectado por adb
./gradlew :app:assembleRelease                    # APK firmado con clave debug (solo pruebas locales)
```

## Probar en un TV real

```bash
adb connect <ip-del-tv>:5555
scripts/perf.sh install
scripts/perf.sh run ohnepixel     # canal a probar (por defecto ohnepixel)
scripts/perf.sh hud 300            # CSV de CPU/memoria/FPS cada segundo -> traces/
scripts/perf.sh trace 20           # traza Perfetto -> traces/, abrir en ui.perfetto.dev
```

En el reproductor, video a la izquierda y chat a la derecha. OK/centro muestra u oculta el chat y arriba muestra u oculta el HUD.

Extras de lanzamiento: `--es channel <login>`, `--es screen chat` (pantalla de prueba del paso 1), `--ei maxHeight 720` (limita la resolución en TVs débiles), `--ei chatAnim <n>` y `--ei gridAnim <n>` (máximo de emotes animados simultáneos; 0 = todos estáticos). Compara el CSV con `chatAnim 0` contra el valor por defecto (12) para ver cuánto cuestan las animaciones.

Mide siempre el build **release**: el debug de Compose es varias veces más lento. El manifiesto declara `<profileable android:shell="true"/>` para que Perfetto y Android Studio puedan perfilarlo.

## Reglas de rendimiento aplicadas

- **Animaciones limitadas:** `AnimationBudget` (12 en chat, 8 en la cuadrícula). Si no hay cupo, el emote usa su URL estática (7TV `*_static.webp`, BTTV `/static/`, Twitch `/static/`, FFZ `urls`).
- **Decodificación pequeña:** cada imagen se pide y decodifica al tamaño exacto en píxeles de pantalla y se elige la escala 1x/2x/4x más pequeña que alcance.
- **Caché:** Coil en memoria (15 % del heap) y en disco (64 MB); caché HTTP de OkHttp (10 MB) para el JSON de las APIs.
- **Mensajes limitados:** máximo 150 en pantalla; los mensajes se agrupan y se publican cada 120 ms, no uno por uno.
- **Tokenizado una sola vez,** fuera del hilo principal, al llegar el mensaje.

## Verificado el 14-nov-2026

- Flujo de video: `PlaybackAccessToken_Template` en `gql.twitch.tv` (consulta en texto y hash persistido `ed230aa1…`) devuelve `value` y `signature`; `usher.ttvnw.net/api/channel/hls/<canal>.m3u8` con `sig`/`token` devuelve un master playlist válido con `#EXT-X-TWITCH-INFO` y 6 variantes (1080p60 a audio_only). Las playlists de medios traen `#EXT-X-DATERANGE`, `#EXT-X-TWITCH-ELAPSED-SECS` y `#EXT-X-TWITCH-TOTAL-SECS`. Media3 las reproduce (ver medición abajo).
- IRC anónimo por WebSocket: une al canal, recibe `ROOMSTATE` con `room-id` y mensajes.
- 7TV v3, BTTV v3 y FFZ v1: global y canal responden con el formato que esperan los clientes.

## Medido el 15-nov-2026 (Panasonic 4KTV_3MUP, Google TV, 4 núcleos)

Canal `ohnepixel` a 1080p60 (6,9 Mbps, `avc1.640C28`), build release, 60 s: decodificador por hardware `OMX.realtek.video.decoder`, **0 cuadros perdidos**, CPU media 58 % de un núcleo (máx. 93 % al arrancar), PSS 52–59 MB, UI a ~60 fps con 1 jank, 7,0 s detrás del directo, búfer de 1,3 a 5,3 s.

- El video va en un `PlayerView` con `SurfaceView` (overlay de hardware), así que `adb screencap` lo muestra en negro aunque se esté reproduciendo.
- El objetivo de latencia es 5 s (`TARGET_LIVE_OFFSET_MS`); sin él, ExoPlayer se quedaba a 12,4 s. Las listas de Twitch no traen `EXT-X-SERVER-CONTROL` y ExoPlayer ignora `#EXT-X-TWITCH-PREFETCH`, así que la baja latencia real (~2 s) necesitaría soportar esos segmentos.
- Las sesiones anónimas reciben anuncios cosidos en el stream (`twitch-stitched-ad` en `EXT-X-DATERANGE`, preroll de 30 s); se reproducen como parte del video.

## Pendiente / limitaciones conocidas

- Sin verificar: pulsar OK en un canal en vivo desde los resultados de búsqueda (abrir el reproductor).
- Las tarjetas del inicio no muestran el avatar del canal: `LiveChannel` no lo trae y haría falta una consulta de usuarios en `HelixClient`.
- Latencia: las listas de Twitch no traen `EXT-X-SERVER-CONTROL` y ExoPlayer ignora `#EXT-X-TWITCH-PREFETCH`, así que la baja latencia real (~2 s) necesitaría soportar esos segmentos.
- WebSocket de 7TV (EventAPI) para cambios de emotes en vivo: no implementado (`EmoteRepository.sevenTvChannelSetId` ya guarda el ID del set).
- Modificadores de efecto de FFZ (`ffzHyper`, `ffzSpin`…) se ignoran.
- Los mensajes que llegan antes de cargar los emotes del canal no se vuelven a tokenizar.
- Badges, escritura en chat y selector de calidad: sin hacer.
- WebP animado en Android 7–8 (API 24–27) se muestra estático.
- El nombre público del producto no está decidido (no puede contener "Twitch").

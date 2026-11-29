# Rendimiento y mediciones

Notas de rendimiento de ttv-client en Android TV. Mide siempre el build **release**.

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

Mide siempre el build **release**: el debug de Compose es varias veces más lento. Instala con `scripts/perf.sh install`, que además precompila la app: un `adb install` a secas la deja interpretada hasta que el TV está inactivo y la CPU de arranque sale inflada. El manifiesto declara `<profileable android:shell="true"/>` para que Perfetto y Android Studio puedan perfilarlo.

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

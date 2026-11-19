# ttv-client

Cliente de Twitch de terceros para **Android TV**, hecho con Kotlin y Compose for TV y pensado para el control remoto (D-pad). Abres la app, ves quién está en vivo, pulsas OK y ves el directo con baja latencia y el chat con emotes de terceros al lado. Interfaz en español.

![Pantalla de inicio: canales seguidos en vivo](docs/screenshots/home.png)

> **Aviso:** proyecto independiente, sin relación con Twitch Interactive, Inc. "Twitch" es marca de su titular. La app omite anuncios cosidos usando una playlist de respaldo, lo que puede ir contra los términos de servicio de Twitch: úsala bajo tu responsabilidad.

## Características

- **Inicio (Siguiendo):** canales seguidos en vivo, "Populares en Twitch" debajo y una barra lateral con los canales sin conexión. Tema «Transmisión»: ciruela con magenta reservado para EN VIVO.
- **Búsqueda de canales** navegable con el D-pad.
- **Inicio de sesión** con código de dispositivo (código + QR, se aprueba en twitch.tv/activate). El video funciona sin cuenta; con cuenta se añade la lista de seguidos.
- **Reproductor en vivo** (Media3) con latencia objetivo de 5 s y anuncios cosidos reemplazados por video en vivo de una playlist de respaldo.
- **Chat de solo lectura** (IRC anónimo) con:
  - emotes de Twitch, 7TV, BTTV y FFZ;
  - badges de Twitch, FFZ, BTTV y 7TV;
  - historial reciente al abrir el canal;
  - enlaces con vista previa, GIFs en línea y resaltado de subs, regalos, raids y primer mensaje.
- **Página de canal y VODs** con chat reproducido en sincronía y línea de tiempo enfocable.

## Inicio rápido

Requisitos: JDK reciente, Android SDK 35 y un TV (o emulador) con Android TV accesible por `adb`.

1. Registra una aplicación en la [consola de Twitch](https://dev.twitch.tv/console) (Device Code Grant) y copia su client id. El id no va en git.
2. Crea tu configuración local:

   ```bash
   cp local.properties.example local.properties
   # edita local.properties: sdk.dir y twitch.clientId
   ```

   También puedes definir la variable de entorno `TWITCH_CLIENT_ID`.
3. Instala en el TV:

   ```bash
   adb connect <ip-del-tv>:5555
   ./gradlew :app:installDebug
   ```

## Pruebas

```bash
./gradlew :chat:test :emotes:test :stream:test :api:test    # offline, corren en el JVM en segundos
./gradlew :chat:test :emotes:test :stream:test -PliveTests  # + contra Twitch, 7TV, BTTV y FFZ reales
```

`-Pchannel=<login>` elige el canal en vivo para las pruebas de `:stream` (por defecto `ohnepixel`).

## Estructura

| Módulo | Tipo | Contenido |
|---|---|---|
| `chat` | Kotlin/JVM | Parser IRCv3, `TwitchChatClient` (IRC sobre WebSocket, reconexión con backoff), historial reciente, resaltados, enlaces, chat de VODs |
| `emotes` | Kotlin/JVM | Clientes de 7TV, BTTV y FFZ, badges de terceros, `EmoteRepository` (canal > global, 7TV > BTTV > FFZ), `MessageTokenizer` |
| `stream` | Kotlin/JVM | Token GQL + usher, `MasterPlaylist`, filtrado de anuncios (`AdPlaylistFilter`, `BackupPlaylist`), `LowLatencyPlaylist` |
| `api` | Kotlin/JVM | `HelixClient` (seguidos, en vivo, búsqueda, videos, badges), `TwitchIdClient` (device-code), `TwitchSession` |
| `app` | Android | Pantallas Compose, ViewModels por función, imágenes con Coil 3, `PerfMonitor` |

`chat`, `emotes`, `stream` y `api` no dependen de Android. Más contexto de producto en [PRODUCT.md](PRODUCT.md); convenciones de trabajo en [CLAUDE.md](CLAUDE.md).

## Rendimiento

Reglas aplicadas, cómo medir en un TV real con `scripts/perf.sh` y los resultados verificados están en [docs/PERFORMANCE.md](docs/PERFORMANCE.md).

## Limitaciones conocidas

- Latencia: las listas de Twitch no traen `EXT-X-SERVER-CONTROL` y ExoPlayer ignora `#EXT-X-TWITCH-PREFETCH`; la baja latencia real (~2 s) necesitaría soportar esos segmentos.
- Los mensajes que llegan antes de cargar los emotes del canal no se vuelven a tokenizar (afecta también al historial reciente).
- Los badges de 7TV aparecen desde el segundo mensaje de cada usuario (se consultan por usuario).
- Sin WebSocket de 7TV (EventAPI): los cambios de emotes en vivo no se reflejan hasta reabrir el canal.
- Los modificadores de efecto de FFZ (`ffzHyper`, `ffzSpin`…) se ignoran.
- Sin escritura en chat ni selector de calidad.
- Las tarjetas del inicio no muestran el avatar del canal.
- WebP animado en Android 7–8 (API 24–27) se muestra estático.

## Contribuir

Las issues y los pull requests son bienvenidos. Antes de abrir un PR, corre las pruebas offline de arriba.

## Licencia

Por definir: mientras no haya un archivo `LICENSE`, todos los derechos quedan reservados.

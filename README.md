<h1 align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/brand/obliviate-horizontal.svg">
    <img src="docs/brand/obliviate-horizontal-dark.svg" alt="Obliviate" height="72">
  </picture>
</h1>

<p align="center"><b>Twitch en tu TV, sin interrupciones.</b><br>
Abre la app, pulsa OK y mira el directo con el chat al lado. Todo desde el control remoto.</p>

<p align="center"><img src="docs/screenshots/home.png" alt="Obliviate: canales seguidos en vivo" width="860"></p>

<p align="center">Android TV · Kotlin · Compose for TV · Hecho para el D-pad · Interfaz en español</p>

---

## Por qué Obliviate

- **Directos sin anuncios.** Durante la pausa publicitaria, la app reproduce el directo del canal en lugar del anuncio, así que el video sigue corriendo.
- **Baja latencia.** Estás a un par de segundos del streamer, así que el chat y el directo van a la vez.
- **Un chat completo, no un visor.** Emotes de Twitch, 7TV, BTTV y FFZ, y todos sus badges. Escribe con el control o dictando por voz, y mezcla el chat de YouTube si el canal también emite allí.
- **Pensado para el sofá.** Texto legible a 10 pies, foco visible en todo y navegación solo con el D-pad. Sin ratón, sin teclado.
- **Ligera.** Está pensada para que el reproductor y el chat no se arrastren en un TV modesto.

## Qué puedes hacer

- **Inicio:** tus canales seguidos en vivo, "Populares en Twitch" debajo y los canales sin conexión en una barra lateral.
- **Avisos:** una tarjeta discreta cuando un canal que sigues empieza directo mientras usas la app.
- **Búsqueda** de canales con el D-pad.
- **Directos** con chat en vivo: enlaces con vista previa, GIFs en línea y resaltado de subs, regalos, raids, primer mensaje y Shared Chat.
- **VODs** con el chat reproducido en sincronía, capítulos y línea de tiempo enfocable.
- **Inicio de sesión** con código y QR desde tu móvil, sin escribir contraseñas en el TV. El video funciona sin cuenta; con cuenta aparecen tus seguidos y puedes escribir en el chat.

> **Aviso:** proyecto independiente, sin relación con Twitch Interactive, Inc. "Twitch" es marca de su titular. La app omite anuncios cosidos usando una playlist de respaldo, lo que puede ir contra los términos de servicio de Twitch: úsala bajo tu responsabilidad.

---

## Para desarrolladores

### Pruebas

```bash
./gradlew :chat:test :emotes:test :stream:test :api:test    # offline, corren en el JVM en segundos
./gradlew :chat:test :emotes:test :stream:test -PliveTests  # + contra Twitch, 7TV, BTTV y FFZ reales
```

`-Pchannel=<login>` elige el canal en vivo para las pruebas de `:stream` (por defecto `ohnepixel`).

### Estructura

| Módulo | Tipo | Contenido |
|---|---|---|
| `chat` | Kotlin/JVM | Parser IRCv3, `TwitchChatClient` (IRC sobre WebSocket, reconexión con backoff), historial reciente, resaltados, enlaces, chat de VODs |
| `emotes` | Kotlin/JVM | Clientes de 7TV, BTTV y FFZ, badges de terceros, `EmoteRepository` (canal > global, 7TV > BTTV > FFZ), `MessageTokenizer` |
| `stream` | Kotlin/JVM | Token GQL + usher, `MasterPlaylist`, filtrado de anuncios (`AdPlaylistFilter`, `BackupPlaylist`), `LowLatencyPlaylist` |
| `api` | Kotlin/JVM | `HelixClient` (seguidos, en vivo, búsqueda, videos, badges), `TwitchIdClient` (device-code), `TwitchSession` |
| `app` | Android | Pantallas Compose, ViewModels por función, imágenes con Coil 3, `PerfMonitor` |

`chat`, `emotes`, `stream` y `api` no dependen de Android. Más contexto de producto en [PRODUCT.md](PRODUCT.md); convenciones de trabajo en [CLAUDE.md](CLAUDE.md).

### Rendimiento

Reglas aplicadas, cómo medir en un TV real con `scripts/perf.sh` y los resultados verificados están en [docs/PERFORMANCE.md](docs/PERFORMANCE.md).

### Limitaciones conocidas

- Latencia: las listas de Twitch no traen `EXT-X-SERVER-CONTROL` y ExoPlayer ignora `#EXT-X-TWITCH-PREFETCH`; la baja latencia real (~2 s) necesitaría soportar esos segmentos.
- Los mensajes que llegan antes de cargar los emotes del canal no se vuelven a tokenizar (afecta también al historial reciente).
- Los badges de 7TV aparecen desde el segundo mensaje de cada usuario (se consultan por usuario).
- Sin WebSocket de 7TV (EventAPI): los cambios de emotes en vivo no se reflejan hasta reabrir el canal.
- Los modificadores de efecto de FFZ (`ffzHyper`, `ffzSpin`…) se ignoran.
- Sin selector de calidad.
- Las tarjetas del inicio no muestran el avatar del canal.
- WebP animado en Android 7–8 (API 24–27) se muestra estático.

## Contribuir

Las issues y los pull requests son bienvenidos. Antes de abrir un PR, corre las pruebas offline de arriba.

## Licencia

Por definir: mientras no haya un archivo `LICENSE`, todos los derechos quedan reservados.

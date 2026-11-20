# Design

Sistema visual de la app, derivado de `app/src/main/kotlin/io/github/ttvclient/app/ui/Theme.kt`. Principios de producto en [PRODUCT.md](PRODUCT.md); decisiones de layout en [docs/design-decisions.md](docs/design-decisions.md).

## Tema «Transmisión»

Paleta ciruela de emisión: fondos oscuros, texto claro, un solo acento de alerta.

| Token | Valor | Uso |
|-------|-------|-----|
| `Bg` | `#0F0E17` | Fondo de pantalla |
| `Panel` | `#191726` | Tarjetas y paneles |
| `PanelRaised` | `#25223A` | Paneles elevados, franja inferior de tarjetas |
| `ChatBg` | `#0A0910` | Columna de chat; casi negro para que ceda ante el video |
| `Ink` | `#F2F2EE` | Texto principal |
| `Muted` | `#9D9AB3` | Texto secundario (juego, subtítulos) |
| `Signal` | `#FF4D8D` | **Solo** EN VIVO y avisos. Nunca decoración |
| `Focus` | `#B8A8FF` | Anillo de foco y relleno de controles enfocados (lavanda, distinto del magenta de EN VIVO) |

La barra de progreso de "Continuar viendo" usa `Focus` (lavanda), no `Signal`.

## Tipografía

- **Display:** Barlow Condensed (`Display`, Regular y Bold en `res/font`, licencia OFL en `docs/OFL-BarlowCondensed.txt`), en mayúsculas y negrita, para títulos, etiquetas y la franja inferior. Elegida frente a Saira, Oswald, Rajdhani y Teko por su legibilidad en tamaños pequeños.
- **Caps(texto, color, tamaño):** mayúsculas en español con tracking de 0.04 em y una línea con elipsis.
- **Cuerpo:** la TV renderiza a ~2× de densidad. Mínimo 13sp para texto secundario (juego, título, reloj) y 16sp o más para nombres y rótulos; subir más hace que la UI se sienta inflada.

## Componentes

- **`LiveTag`:** etiqueta `Signal` con texto `Bg` (6,1:1; `Ink` daba 2,8:1) en 13 sp, esquinas de 2 dp. Solo para EN VIVO.
- **Tarjeta en vivo:** miniatura con etiqueta EN VIVO y viewers, y debajo franja `PanelRaised` con nombre, juego y título. Existe en versión grande y compacta.
- **Tarjeta de "Continuar viendo":** mismo ancho y franja que la tarjeta en vivo, más barra de progreso de 6 dp.

## Foco y D-pad

- Todo elemento enfocable tiene estado de foco visible (`Focus`).
- El foco no cambia el tamaño del layout: se reserva el espacio.
- Márgenes seguros por overscan.

## Layout del Inicio

Una tarjeta grande más tarjetas compactas al lado; no se igualan. Detalle y razones en [docs/design-decisions.md](docs/design-decisions.md).

# Decisiones de diseño

## Inicio (FollowingScreen)

### Fila principal de canales en vivo
- Siempre una tarjeta grande a la izquierda y tarjetas compactas apiladas a la derecha.
- **No** convertirlas en dos tarjetas grandes iguales cuando hay solo 2 canales en vivo. Esa opción se probó y se rechazó: la compacta debe verse más pequeña por diseño.
- Con una sola tarjeta compacta, el peso de la grande es `3f` (con 2 o más compactas es `2f`), para que la compacta no se estire a toda la altura de la fila. Ver `FollowingScreen.kt`.
- Estado: verificado en la TV con 3 canales en vivo; el caso de 1 y 2 canales no se ha visto en pantalla.

### Orden de las filas
1. Canales en vivo.
2. "Continuar viendo" (VODs con progreso guardado).
3. "Populares en Twitch".

"Continuar viendo" va antes de "Populares" porque esa fila tiene ~24 tarjetas y haría el acceso con el D-pad muy largo.

### Continuar viendo
- Las tarjetas usan el ancho y la franja inferior de las tarjetas en vivo, con una barra de progreso lavanda de 6 dp sobre la miniatura (mínimo 4 % de ancho para que se vea).
- El progreso se guarda en `shared_prefs/vod_progress.xml` como `posición|duración`, solo si la posición es de al menos 15 s.
- Un VOD que llega al final se quita del historial.

## Banner de canal en vivo
- Solo avisa de canales que empiezan a transmitir con la app a la vista; al abrirla o volver a ella, lo que ya estaba en vivo no avisa.
- Tarjeta pequeña arriba a la derecha; sobre el reproductor queda encima del chat y va sin miniatura. Contiene miniatura, nombre, punto magenta (en vivo) con el título del stream recortado a una línea (sin título: categoría). Desaparece a los 7 s.
- En pantallas de lista es solo informativo. En el reproductor añade "OK para ver" y una línea fina con el tiempo que queda.
- Se rechazó la versión anterior (franja de lado a lado con etiqueta y botón relleno): se veía enorme y alarmista.

- Cada canal se puede silenciar con el botón "Avisos" de su pantalla.

## Pantalla de canal
- Un botón cambia entre Videos y Clips; los clips van del más visto al menos visto y se reproducen sin chat.

## Ajustes
- Se abre con el botón "Ajustes" del encabezado de Inicio, junto a Buscar.
- "Mostrar en Inicio" (sí/no) controla la fila "Continuar viendo".
- "Borrar historial" pide confirmación en dos pasos y también borra las posiciones de VOD guardadas.

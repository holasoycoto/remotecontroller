# Protocolo v2

HTTP/1.1 plano sobre TCP, puerto `8765` por defecto (`PORT` en `config.lua`).
El mod cierra la conexión después de cada respuesta (`Connection: close`), así que cada pedido abre un socket nuevo.

Los cuerpos de los pedidos y de las respuestas son texto `clave=valor&clave=valor` (como un formulario `application/x-www-form-urlencoded`, enviado con `Content-Type: text/plain`). No hay JSON para no depender de ninguna librería en Lua.

## Autenticación

Cada vez que se carga el mod genera un **PIN de 4 dígitos** (`PIN_DIGITS`, de 4 a 8) y lo muestra en el chat junto con la IP. Todos los `POST` llevan `pin=<PIN>`.
Si el pedido trae un header `Origin` (un navegador), tiene que coincidir con `http://<Host>`; la app no lo envía.

## Rutas

| Método | Ruta      | Para qué sirve |
|--------|-----------|----------------|
| GET    | `/`       | Página web de prueba (`AnalogControlWeb.html`), sin cambios respecto de la versión 0.2.0 |
| POST   | `/input`  | Mandos analógicos. La app lo envía ~20 veces por segundo (latido) |
| POST   | `/action` | Acciones discretas: motor, luces, balizas, etc. |

Ambos `POST` responden **`200 OK` con el estado del vehículo** (ver abajo), de modo que `/input` sirve a la vez de latido, de lectura de estado y de medida de ping.

### `POST /input`

| Campo      | Valores        | Notas |
|------------|----------------|-------|
| `pin`      | el PIN         | |
| `enabled`  | `0` / `1`      | `1` mientras el usuario toca volante o pedales. Con `0` el mod suelta dirección, acelerador y freno |
| `gear`     | `R` `N` `D`    | |
| `steering` | `-100..100`    | % de giro; el mod lo convierte a `STEERING_LIMIT` (128 = tope de la tecla de dirección del juego) |
| `throttle` | `0..100`       | |
| `brake`    | `0..100`       | |
| `horn`     | `0` / `1`      | **Nuevo en v2**, opcional (la página web vieja no lo manda). Se atiende aunque `enabled=0` |

**Pérdida de señal.** Si pasan `INPUT_TIMEOUT_MS` (500 ms) sin recibir un `/input`, el mod sigue aplicando la última entrada durante `HOLD_LAST_MS` (1500 ms); luego dirección, acelerador y freno bajan linealmente a cero durante `RELEASE_RAMP_MS` (1000 ms), y al terminar suelta todas las teclas y cancela el crucero. La bocina se suelta apenas se pierde la señal. En cuanto llega un `/input` nuevo se vuelve al control normal.

Reglas de pedales: en `D`, el acelerador acelera y el freno frena (solo con el auto en movimiento, para no pasar a reversa estando detenido). En `R` es al revés: el acelerador usa la tecla de freno del juego (que hace retroceder) y el pedal de freno frena el retroceso (también solo en movimiento). En `N` solo hay dirección.

### `POST /action`

| Campo   | Valores |
|---------|---------|
| `pin`   | el PIN |
| `name`  | ver tabla |
| `value` | entero dentro del rango de la acción |

| `name`      | `value` |
|-------------|---------|
| `engine`    | 0 apagado, 1 encendido. Se ejecuta con el comando `/engine` del servidor (que alterna), solo si el valor pedido difiere del real |
| `lock`      | 0 desbloqueado, 1 bloqueado. Se ejecuta con el comando `/lock` del servidor (que alterna), solo si el valor pedido difiere del que lleva el mod |
| `lights`    | 0 apagadas, 1 posición, 2 baja, 3 alta |
| `highbeam`  | 0 / 1 |
| `hazards`   | 0 / 1 (balizas). Al encenderlas se apaga la luz de giro |
| `signal`    | 0 nada, 1 izquierda, 2 derecha. Al elegir una se apagan las balizas. El mod la apaga solo (`SIGNAL_AUTO_CANCEL`) cuando el `steering` supera `SIGNAL_ARM_PERCENT` hacia su lado y luego vuelve por debajo de `SIGNAL_RELEASE_PERCENT` |
| `belt`      | 0 / 1 |
| `handbrake` | 0 / 1 |
| `wipers`    | 0 / 1 |
| `cruise`    | 0 / 1. Fija como objetivo la velocidad actual (mínimo `CRUISE_MIN_KMH`). Se cancela con el pedal de freno, el freno de mano, cambiando de marcha, apagando el motor o perdiendo la conexión |
| `door`      | 0 / 1 |

La app manda siempre el **valor deseado** (no un "alternar"), así un pedido repetido no deshace el anterior.

## Respuesta de estado

```
v=2&inCar=1&speed=45.2&gear=D&gearNum=3&pax=2&paxMax=3&active=1&engine=1&lock=0&lights=2&highbeam=0&hazards=0&signal=0&belt=0&handbrake=0&wipers=0&cruise=1&cruiseSpeed=72&door=0
```

| Campo         | Significado |
|---------------|-------------|
| `v`           | versión del protocolo (`2`). Si falta, el servidor es una versión anterior |
| `inCar`       | el jugador está dentro de un vehículo |
| `speed`       | km/h (`getCarSpeed() * SPEED_TO_KMH`) |
| `gear`        | última marcha recibida (`R` `N` `D`) |
| `gearNum`     | marcha real del auto según `getCarCurrentGear` (0 si no se conoce) |
| `pax` / `paxMax` | pasajeros (sin contar al conductor) y asientos de pasajero |
| `active`      | el mod está aplicando los mandos analógicos ahora mismo |
| `engine` … `door` | estado actual de cada acción. `engine` se lee del juego con `isCarEngineOn` (mientras se espera la confirmación de `/engine` se informa el valor pedido); `lock` lo lleva el propio mod |
| `cruiseSpeed` | velocidad objetivo del crucero (0 si está apagado) |

El estado de las acciones se reinicia al subir o bajar de un vehículo.

## Roleo (susurros al servidor)

Las acciones que el juego no tiene (cinturón, luces de giro, balizas, limpiaparabrisas, luz alta) no se pierden: cada vez que cambian de valor el mod envía un mensaje de susurro al servidor con `sampSendChat`, por ejemplo `~Driving belt: on`. También lo hacen `lights` (con el nivel) y `door`, que además tienen efecto nativo. Se configura en `config.lua` → `ROLE`:

- `FORMAT`: cómo se arma el mensaje (`'~%s'` por defecto; `'~[%s]'` si el servidor pide corchetes).
- `MESSAGES[acción][valor]`: el texto. Si falta la entrada, esa acción no susurra.
- `MIN_INTERVAL_MS`: separación mínima entre mensajes (anti-flood). Si una acción cambia varias veces mientras espera, solo se envía el estado final; y si vuelve al estado que el servidor ya conocía, no se envía nada.
- No se susurra con el chat o un diálogo abierto (queda en cola) ni fuera de un vehículo; al cambiar de vehículo la cola se descarta.

## Códigos de error

| Código | Cuándo |
|--------|--------|
| `400`  | Campos faltantes o fuera de rango |
| `403`  | PIN incorrecto u `Origin` ajeno |
| `429`  | Demasiados intentos fallidos (`AUTH_MAX_FAILURES` en `AUTH_WINDOW_MS`); responde así a todo, incluso con el PIN correcto, hasta que pase la ventana |
| `404`  | Ruta desconocida |
| `409`  | La acción no se puede hacer ahora: no está en un vehículo, chat o diálogo abierto, crucero sin marcha `D` o con poca velocidad |
| `413`  | Pedido demasiado grande |
| `501`  | La acción usa un backend `native` que no existe en esta versión de MoonLoader |

## Compatibilidad

La página web `AnalogControlWeb.html` sigue funcionando: ignora el cuerpo de las respuestas (antes eran `204` vacías, ahora `200` con estado) y no manda `horn`.

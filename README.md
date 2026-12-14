# Remote Controller

App Android para manejar un vehículo de GTA:SA (SA:MP) desde el celular, y el mod de MoonLoader al que se conecta.

```
 celular (Wi-Fi) ──HTTP──▶ mod MoonLoader (webdrive.lua) ──▶ GTA:SA
   app/                      mod/moonloader/
```

## Contenido del repositorio

| Carpeta | Qué hay |
|---------|---------|
| `app/` | App Android (Kotlin + Jetpack Compose), pantalla horizontal |
| `mod/moonloader/` | El mod: `webdrive.lua` + `lib/webdrive/` (protocolo v2) y la página web de prueba original |
| `mod/tests/` | Pruebas del mod (Lua 5.1 + LuaSocket) |
| `docs/PROTOCOL.md` | Protocolo entre la app y el mod |
| `tools/icons.py` | Fuente de los íconos (vectores dibujados a mano); genera los `res/drawable/ic_*.xml` |
| `.github/workflows/android.yml` | Compila el APK y corre las pruebas |

## Compilar la app

### En GitHub (sin instalar nada)

1. Sube este repositorio a GitHub.
2. Pestaña **Actions → Android CI** (corre solo en cada `push`; también con *Run workflow*).
3. Cuando termine, el APK está en **Artifacts → remote-controller-debug** (`app-debug.apk`).
4. Para publicarlo como release: `git tag v1.0.0 && git push origin v1.0.0`. El workflow adjunta el APK al release.

El APK es de **debug** (firmado con la clave de debug del repo; se instala directo). Si más adelante quieres un APK de release firmado con tu propia clave, hay que agregar el keystore como *secret* del repo y un paso de firma al workflow.

### Instalar el APK en el celular

1. **Artifacts** baja un `.zip`: descomprímelo y toca el `app-debug.apk` que hay dentro (no el `.zip`).
2. Android pide permitir "instalar apps desconocidas" para la app desde la que lo abras (navegador, Archivos...).
3. Funciona desde Android 5.0 (API 21).

Todos los builds se firman con la clave de debug incluida en el repo (`app/debug.keystore`), así que las versiones nuevas se instalan **encima** de las anteriores sin perder nada.

**Si sale "No se instaló la app"**:

- **Ya tenías instalado un APK anterior** hecho por Actions *antes* de agregar `app/debug.keystore`: esos APK estaban firmados con una clave distinta en cada corrida. Desinstala la app una vez y vuelve a instalar. A partir de ahí no vuelve a pasar.
- Revisa que no sea el `.zip` y que el archivo se haya descargado completo (pesa varios MB).
- Poco espacio libre en el celular.
- Para ver el motivo exacto, con el celular por USB y depuración USB activada: `adb install -r app-debug.apk`. Muestra un código como `INSTALL_FAILED_UPDATE_INCOMPATIBLE` (firma distinta) o `INSTALL_FAILED_OLDER_SDK` (Android demasiado viejo).

### En tu PC

Con JDK 17 y el Android SDK (o abriendo la carpeta con Android Studio):

```
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # pruebas del protocolo
```

## Instalar el mod

1. Copia el contenido de `mod/moonloader/` dentro de la carpeta `moonloader` de tu GTA:SA (reemplaza `webdrive.lua`, `lib/webdrive/*` y deja `AnalogControlWeb.html` junto a `webdrive.lua`).
2. Hace falta **LuaSocket** (`require 'socket'`), igual que con la versión anterior.
3. Al entrar al juego, el chat muestra algo así:
   ```
   [WebDrive] App: IP 192.168.0.15 | puerto 8765 | PIN: 0481
   ```
   El PIN (4 dígitos por defecto, `PIN_DIGITS` en `config.lua`) cambia cada vez que se carga el script. Como un PIN corto se puede adivinar probando, tras 5 intentos fallidos en 10 segundos el mod responde 429 a todo (incluso con el PIN correcto) hasta que pase esa ventana (`AUTH_MAX_FAILURES`, `AUTH_WINDOW_MS`).

## Usar la app

1. Celular y PC en la **misma red Wi-Fi**. Si Windows pregunta por el firewall al cargar el mod, permite el acceso en redes privadas (puerto `8765`).
2. Abre la app, escribe IP, puerto y PIN y toca **Conectar**. Se recuerdan la IP y el puerto.
3. Sube a un vehículo en el juego.
4. Para **desconectar**, mantén presionado el panel de información de la app (arriba a la izquierda). El gesto "atrás" está desactivado a propósito para no salir manejando.

Si la conexión se corta, aparece un aviso y la app reintenta sola. El mod suelta los mandos a los 500 ms sin señal.

## Si se corta la señal

El Wi-Fi puede tener microcortes y el juego puede tardar en responder. Para que eso no se note:

- **En el mod** (`config.lua`): cuando dejan de llegar datos (`INPUT_TIMEOUT_MS`, 500 ms) se sigue aplicando la **última entrada recibida** durante `HOLD_LAST_MS` (1,5 s); después se **suelta de forma gradual** durante `RELEASE_RAMP_MS` (1 s) y recién ahí se sueltan los mandos y se cancela el crucero. La bocina nunca se mantiene. Poniendo ambos valores en 0 vuelve al comportamiento anterior (soltar todo a los 500 ms).
- **En la app**: tras un fallo reintenta enseguida (antes esperaba 0,4 s), con tiempos de espera más cortos, y siempre manda el estado actual de los mandos; apenas vuelve la señal, el vehículo retoma lo que estés tocando. Si pasan más de 1,5 s sin respuesta aparece el aviso "Conexión perdida". Además pide al celular que mantenga el Wi-Fi en baja latencia mientras manejas (evita el ahorro de energía del Wi-Fi, que causa picos de latencia).
- En el panel de arriba a la izquierda puedes ver `Err` (pedidos fallidos) y `Jit` (variación de la latencia) para saber si los cortes siguen ocurriendo.

## Distribución de botones

Los números son los de `esquema.png`.

| Nº | Función | Comportamiento |
|----|---------|----------------|
| 1 | Información de la app | Estado, IP:puerto, ping, promedio, jitter, frecuencia (Hz) y errores. Mantener presionado = desconectar |
| 6 | Luces | Cada toque avanza: apagadas → posición → baja → alta |
| 7 | Balizas | Alternar. Apaga las luces de giro |
| 9 / 10 | Luz de giro izquierda / derecha | Alternar. Apagan las balizas. **Se apagan solas** como en un auto real: giras el volante hacia su lado (más de 30 %) y al volver casi al centro (menos de 8 %) se apagan (`SIGNAL_*` en `config.lua`) |
| 11 | Volante | Arrastra el dedo alrededor del centro. Vuelta y media (540°) hacia cada lado = giro completo (±128 en el juego). Al soltar vuelve suavemente al centro y la dirección baja con él |
| 12 | Bocina | Suena mientras la mantienes presionada |
| 13 | Información del vehículo | Velocidad (km/h), marcha (R/N/D y número real), pasajeros y velocidad del crucero |
| 14 | Cinturón | Alternar |
| 15 | Motor | Encender / apagar con el comando `/engine` del servidor. Se muestra el estado real del motor, así que también refleja lo que hagas a mano en el juego |
| 16 | Bloqueo | Bloquear / desbloquear el vehículo con el comando `/lock` del servidor |
| 17 | Freno de mano | Alternar |
| 18 | Limpiaparabrisas | Alternar |
| 20 | Velocidad crucero | Fija la velocidad actual (mínimo 15 km/h, solo en `D`). Se cancela al frenar |
| 21 | Luz alta | Alternar |
| 22 | Abrir puerta (bus) | Alternar (abre / cierra la puerta y susurra `Door: open / closed`) |
| 26 | Caja de cambios | R arriba, N en el medio, D abajo. Es una palanca: hay que **agarrar la perilla y deslizarla** (un toque no hace nada). No deja entrar en reversa con el vehículo en movimiento (más de 5 km/h). Está en el centro de la pantalla, lejos de los pedales |
| 27 | Pedal de freno | La intensidad depende de la altura del dedo. Funciona también en reversa |
| 28 | Pedal de acelerador | Ídem |
| 5 | Colapsar fila | Esconde / muestra la fila de botones hacia el borde |
| 2, 3, 4, 8, 19, 23, 24, 25 | Sin función por ahora | Aparecen como círculos vacíos |

**Para asignar una función a un botón libre**: agrega una entrada en `app/src/main/java/app/webdrive/remote/ui/Slots.kt` (clave = número del esquema) y la acción en `Protocol.kt` / `control_core.lua` (`Core.ACTIONS`).

## Qué hace cada acción dentro del juego

Está en `mod/moonloader/lib/webdrive/config.lua`. Hay dos mecanismos que se combinan:

**1. `BACKENDS`: el efecto real en el juego**

| `type` | Qué hace |
|--------|----------|
| `native` | Usa funciones de MoonLoader (solo para `engine`, `lights` y `door`; el motor ya no va por acá, ver abajo) |
| `key` | Mantiene presionada una tecla de `game.keys.vehicle` mientras la acción esté activa |
| `chat` | Envía un comando al servidor cuando cambia el valor: `{ type = 'chat', command = '/baliza' }` o uno por valor: `{ type = 'chat', commands = { [0] = '/luces off', [2] = '/luces baja' } }` |
| `none` | No hace nada en el juego; solo guarda y reporta el estado |

**2. `ROLE`: el "roleo" por susurro**

Lo que el juego no tiene de forma nativa se simula con un mensaje al servidor cada vez que la acción cambia: `sampSendChat('~Driving belt: on')`. Los textos están en `ROLE.MESSAGES` y el formato en `ROLE.FORMAT` (`'~%s'`; usa `'~[%s]'` si tu servidor quiere corchetes). Hay un anti-flood (`MIN_INTERVAL_MS`, 800 ms): si algo cambia varias veces mientras espera, solo se envía el estado final. Detalles en `docs/PROTOCOL.md`.

| Acción | Efecto en el juego | Susurro |
|--------|--------------------|---------------------------|
| Motor | `chat`: `/engine` (el servidor alterna). Solo se envía si el estado pedido es distinto del real (`isCarEngineOn`) y un doble toque no lo manda dos veces | no |
| Bloqueo | `chat`: `/lock` (el servidor alterna). Solo se envía si el estado pedido es distinto del que lleva el mod | no |
| Luces | `forceCarLights` (apagadas / encendidas) | `Lights: off / parking / low beam / high beam` |
| Puerta | `openCarDoor` (ids en `DOOR_IDS`, por defecto la delantera derecha) / `closeAllCarDoors` | `Door: open / closed` |
| Freno de mano | tecla `HANDBRAKE` | no |
| Bocina | tecla `HORN` | no |
| Crucero | lo resuelve el mod (controlador PI sobre la tecla de acelerar) | no |
| Cinturón | — | `Driving belt: on / off` |
| Luces de giro | — | `Turn signal: off / left / right` |
| Balizas | — | `Hazard lights: on / off` |
| Limpiaparabrisas | — | `Wipers: on / off` |
| Luz alta | — | `High beam: on / off` |

**Sobre el bloqueo:** MoonLoader no tiene ninguna función para *leer* si el vehículo está bloqueado (`lockCarDoors` solo escribe), así que el mod lleva la cuenta de lo que él mismo pidió y asume "desbloqueado" al subir a un vehículo. Si bloqueas o desbloqueas a mano con `/lock`, el botón puede quedar invertido: tócalo una vez más para volver a sincronizar. Con el motor no pasa: se lee el estado real (si ves el botón invertido, pon `READ_REAL_STATE = { engine = false }` en `config.lua`).

Las funciones nativas que usa el mod están todas en la lista de MoonLoader que compartiste. Lo único que esa lista no cubre son los **nombres de las teclas** de `game.keys.vehicle` (`HANDBRAKE`, `HORN`, y `GOLEFT_GORIGHT`, `ACCELERATE`, `BRAKE` de la versión anterior): si alguno no existe en tu versión, el mod avisa en el chat.

Otros ajustes de `config.lua`: `STEERING_LIMIT` (128 = giro completo del juego), `HOLD_LAST_MS` / `RELEASE_RAMP_MS` (pérdida de señal), `SPEED_TO_KMH` (si el velocímetro no coincide con el de tu servidor), `CRUISE_*` (respuesta del crucero), `PORT`.

## Cambios respecto del mod original (0.2.0)

- `POST /input` responde `200` con el estado del vehículo (antes `204` vacío) y acepta `horn`.
- Ruta nueva `POST /action`.
- En marcha `R`, el pedal de freno ahora frena el retroceso (antes quedaba deshabilitado).
- `webdrive.lua` muestra IP, puerto y PIN para la app.
- Roleo por susurro para las acciones sin equivalente nativo, y puerta con `openCarDoor`.
- El panel del vehículo muestra también la marcha real (`getCarCurrentGear`).
- Dirección de ±128 (antes ±105) y volante de vuelta y media; retorno suave al soltar.
- Tolerancia a cortes de señal (mantener la última entrada y soltar gradualmente).
- Volante con curva de respuesta: más sensible cerca del centro, para empezar a doblar sin girar de más (`STEERING_CURVE` en `Wheel.kt`).
- Luces de giro que se apagan solas.
- PIN de 4 dígitos (con protección contra intentos repetidos).
- Motor con `/engine` y botón de bloqueo con `/lock`.
- Íconos en los botones, nuevo modelo de volante y de pedales, y caja de cambios por deslizamiento con bloqueo de reversa en movimiento.
- La página web `AnalogControlWeb.html` sigue funcionando sin cambios.

## Pruebas

```
cd mod
lua5.1 tests/core_test.lua            # lógica pura: protocolo, mapeo de pedales, crucero
python3 tests/integration_test.py     # arranca webdrive.lua con la API del juego simulada y le habla por HTTP
```

Necesitan `lua5.1` y `lua-socket` (`sudo apt install lua5.1 lua-socket`). El workflow las corre en cada push.

Estas pruebas simulan la API de MoonLoader (`tests/mock_game.lua`); no reemplazan probar el mod dentro de GTA:SA.

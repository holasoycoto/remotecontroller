return {
    -- Servidor HTTP
    PORT = 8765,
    -- Largo del PIN que se muestra en el chat (4 a 8 digitos).
    PIN_DIGITS = 4,
    -- Un PIN corto se puede adivinar probando: tras AUTH_MAX_FAILURES intentos fallidos dentro de
    -- AUTH_WINDOW_MS se responde 429 a todo (incluso con el PIN correcto) hasta que pase la ventana.
    AUTH_MAX_FAILURES = 5,
    AUTH_WINDOW_MS = 10000,
    MAX_REQUEST_BYTES = 8192,
    MAX_CLIENTS = 8,
    CLIENT_TIMEOUT_SECONDS = 3,

    -- Mandos analogicos
    -- STEERING_LIMIT: valor maximo de la tecla de direccion del juego (rango -128..128).
    STEERING_LIMIT = 128,
    THROTTLE_LIMIT = 255,
    BRAKE_LIMIT = 120,
    STOP_BRAKE_SPEED = 0.5,

    -- Perdida de senal. Si dejan de llegar datos de la app:
    --   1) pasados INPUT_TIMEOUT_MS se considera "senal perdida";
    --   2) durante HOLD_LAST_MS se sigue aplicando la ultima entrada recibida
    --      (aguanta microcortes del Wi-Fi sin soltar acelerador ni volante);
    --   3) despues se suelta de forma gradual durante RELEASE_RAMP_MS;
    --   4) pasado eso se sueltan los mandos y se cancela el crucero.
    -- La bocina nunca se mantiene. Pon HOLD_LAST_MS = 0 y RELEASE_RAMP_MS = 0 para
    -- soltar todo apenas se pierda la senal (comportamiento de la version 0.3).
    INPUT_TIMEOUT_MS = 500,
    HOLD_LAST_MS = 1500,
    RELEASE_RAMP_MS = 1000,

    -- Luces de giro que se apagan solas, como en un auto real: se "arman" cuando el volante
    -- supera SIGNAL_ARM_PERCENT hacia el lado de la luz y se apagan cuando vuelve por debajo
    -- de SIGNAL_RELEASE_PERCENT. (Porcentajes de giro de la app, 0..100.)
    SIGNAL_AUTO_CANCEL = true,
    SIGNAL_ARM_PERCENT = 30,
    SIGNAL_RELEASE_PERCENT = 8,

    -- Informacion del vehiculo
    -- getCarSpeed() * SPEED_TO_KMH = km/h mostrados en la app. Ajustalo si el
    -- velocimetro de tu servidor no coincide.
    SPEED_TO_KMH = 3.6,
    INFO_REFRESH_MS = 250,

    -- Estado "real" que se lee del juego para mantener la app sincronizada (por ejemplo si
    -- prendes el motor a mano con /engine). Ponlo en false si el estado se ve invertido.
    -- CONFIRM_TIMEOUT_MS: tras mandar el comando se muestra el valor pedido hasta que el juego
    -- lo confirme o pase este tiempo (evita que un doble toque mande el comando dos veces).
    READ_REAL_STATE = { engine = true },
    CONFIRM_TIMEOUT_MS = 2500,

    -- Velocidad crucero (controlador PI)
    CRUISE_MIN_KMH = 15,
    CRUISE_KP = 10,
    CRUISE_KI = 20,
    CRUISE_I_MAX = 12,

    -- Puerta (accion 'door'): ids para openCarDoor.
    -- 0 capo, 1 baul, 2 delantera izq., 3 delantera der., 4 trasera izq., 5 trasera der.
    DOOR_IDS = { 3 },

    -- "Roleo": mensajes de susurro que simulan acciones que el juego no tiene
    -- (cinturon, luces de giro, balizas...). Cada vez que una accion cambia de valor
    -- se envia FORMAT con el texto de MESSAGES[accion][valor] (si existe). Va por
    -- sampSendChat, o sea que lo recibe el servidor como si lo escribieras.
    --   FORMAT          '~%s'  -> "~Driving belt: on". Si tu servidor quiere corchetes: '~[%s]'
    --   MIN_INTERVAL_MS separacion minima entre mensajes (anti-flood del servidor)
    -- Si cambian varias veces seguidas mientras espera, solo se envia el estado final.
    -- Para dejar de rolear una accion, borra su entrada de MESSAGES.
    ROLE = {
        FORMAT = '~%s',
        MIN_INTERVAL_MS = 800,
        MESSAGES = {
            belt     = { [0] = 'Driving belt: off', [1] = 'Driving belt: on' },
            signal   = { [0] = 'Turn signal: off', [1] = 'Turn signal: left', [2] = 'Turn signal: right' },
            hazards  = { [0] = 'Hazard lights: off', [1] = 'Hazard lights: on' },
            wipers   = { [0] = 'Wipers: off', [1] = 'Wipers: on' },
            highbeam = { [0] = 'High beam: off', [1] = 'High beam: on' },
            lights   = { [0] = 'Lights: off', [1] = 'Lights: parking', [2] = 'Lights: low beam', [3] = 'Lights: high beam' },
            door     = { [0] = 'Door: closed', [1] = 'Door: open' }
        }
    },

    -- Como se ejecuta cada accion dentro del juego.
    --   { type = 'native' }                    funciones de MoonLoader (cliente)
    --   { type = 'key', key = 'HANDBRAKE' }    mantiene una tecla de game.keys.vehicle
    --   { type = 'chat', command = '/motor' }  envia un comando al servidor cuando cambia
    --   { type = 'chat', commands = { [0] = '/luces off', [1] = '/luces pos' } }
    --                                          un comando distinto por valor
    --   { type = 'none' }                      solo guarda y reporta el estado
    -- Los comandos que ALTERNAN (/engine, /lock) se mandan solo cuando el estado pedido es
    -- distinto del actual. 'native' existe para engine, lights y door. Las acciones que el juego no tiene
    -- quedan en 'none': su efecto es el mensaje de ROLE (arriba). Si ademas tu servidor
    -- tiene un comando para alguna, ponle 'chat'.
    BACKENDS = {
        engine    = { type = 'chat', command = '/engine' },   -- el servidor alterna el motor
        lock      = { type = 'chat', command = '/lock' },     -- el servidor alterna el bloqueo
        lights    = { type = 'native' },
        highbeam  = { type = 'none' },
        hazards   = { type = 'none' },
        signal    = { type = 'none' },
        belt      = { type = 'none' },
        wipers    = { type = 'none' },
        door      = { type = 'native' },
        cruise    = { type = 'none' },  -- lo resuelve el propio mod
        handbrake = { type = 'key', key = 'HANDBRAKE' },
        horn      = { type = 'key', key = 'HORN' }
    }
}

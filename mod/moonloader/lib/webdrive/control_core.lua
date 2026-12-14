local Core = {}

Core.PROTOCOL_VERSION = 2

local UINT32_RANGE = 4294967296

-- Acciones discretas que la app puede pedir con POST /action.
-- value va de min a max (enteros).
Core.ACTIONS = {
    engine    = { min = 0, max = 1 },  -- 0 apagado, 1 encendido
    lock      = { min = 0, max = 1 },  -- 0 abierto, 1 bloqueado
    lights    = { min = 0, max = 3 },  -- 0 apagadas, 1 posicion, 2 baja, 3 alta
    highbeam  = { min = 0, max = 1 },
    hazards   = { min = 0, max = 1 },  -- balizas
    signal    = { min = 0, max = 2 },  -- 0 nada, 1 izquierda, 2 derecha
    belt      = { min = 0, max = 1 },
    handbrake = { min = 0, max = 1 },
    wipers    = { min = 0, max = 1 },
    cruise    = { min = 0, max = 1 },
    door      = { min = 0, max = 1 }
}

-- Orden de los campos en las respuestas (formato clave=valor&clave=valor).
local STATE_KEYS = {
    'v', 'inCar', 'speed', 'gear', 'gearNum', 'pax', 'paxMax', 'active',
    'engine', 'lock', 'lights', 'highbeam', 'hazards', 'signal', 'belt',
    'handbrake', 'wipers', 'cruise', 'cruiseSpeed', 'door'
}

local STATUS_LINES = {
    [200] = '200 OK',
    [400] = '400 Bad Request',
    [403] = '403 Forbidden',
    [409] = '409 Conflict',
    [429] = '429 Too Many Requests',
    [500] = '500 Internal Server Error',
    [501] = '501 Not Implemented'
}

local VALID_BACKEND_TYPES = { native = true, key = true, chat = true, none = true }

local function isFiniteNumber(value)
    return type(value) == 'number'
        and value == value
        and math.abs(value) ~= math.huge
end

local function clamp(value, minimum, maximum)
    if value < minimum then return minimum end
    if value > maximum then return maximum end
    return value
end

local function round(value)
    if value >= 0 then
        return math.floor(value + 0.5)
    end
    return math.ceil(value - 0.5)
end

local function decodeFormValue(value)
    value = value:gsub('%+', ' ')
    return value:gsub('%%(%x%x)', function(hex)
        return string.char(tonumber(hex, 16))
    end)
end

local function parseForm(body)
    local fields = {}
    for pair in body:gmatch('[^&]+') do
        local key, value = pair:match('^([^=]*)=(.*)$')
        if key then
            fields[decodeFormValue(key)] = decodeFormValue(value)
        end
    end
    return fields
end

function Core.statusLine(code)
    return STATUS_LINES[code] or STATUS_LINES[500]
end

local function validateBackends(backends)
    if type(backends) ~= 'table' then
        return nil, 'BACKENDS must be a table'
    end
    for name, backend in pairs(backends) do
        if type(backend) ~= 'table' or not VALID_BACKEND_TYPES[backend.type] then
            return nil, 'BACKENDS.' .. tostring(name) .. ' has an invalid type'
        end
        if backend.type == 'key' and type(backend.key) ~= 'string' then
            return nil, 'BACKENDS.' .. tostring(name) .. ' needs a key name'
        end
        if backend.type == 'chat'
            and type(backend.command) ~= 'string'
            and type(backend.commands) ~= 'table' then
            return nil, 'BACKENDS.' .. tostring(name) .. ' needs command or commands'
        end
    end
    return true
end

local function validateRole(role, doorIds)
    if type(role) ~= 'table' then
        return nil, 'ROLE must be a table'
    end
    if type(role.FORMAT) ~= 'string'
        or not role.FORMAT:find('%s', 1, true)
        or not pcall(string.format, role.FORMAT, 'x') then
        return nil, 'ROLE.FORMAT must be a format string with one %s'
    end
    if not isFiniteNumber(role.MIN_INTERVAL_MS)
        or role.MIN_INTERVAL_MS < 0
        or role.MIN_INTERVAL_MS > 10000 then
        return nil, 'ROLE.MIN_INTERVAL_MS must be from 0 to 10000'
    end
    if type(role.MESSAGES) ~= 'table' then
        return nil, 'ROLE.MESSAGES must be a table'
    end
    for name, byValue in pairs(role.MESSAGES) do
        local definition = Core.ACTIONS[name]
        if not definition or type(byValue) ~= 'table' then
            return nil, 'ROLE.MESSAGES.' .. tostring(name) .. ' is not a valid action'
        end
        for value, text in pairs(byValue) do
            if type(value) ~= 'number'
                or value < definition.min
                or value > definition.max
                or type(text) ~= 'string' then
                return nil, 'ROLE.MESSAGES.' .. tostring(name) .. ' has an invalid entry'
            end
        end
    end

    if type(doorIds) ~= 'table' or #doorIds == 0 then
        return nil, 'DOOR_IDS must be a list of door ids'
    end
    for _, id in ipairs(doorIds) do
        if not isFiniteNumber(id) or id ~= math.floor(id) or id < 0 or id > 5 then
            return nil, 'DOOR_IDS entries must be integers from 0 to 5'
        end
    end
    return true
end

function Core.validateConfig(config)
    if type(config) ~= 'table' then
        return nil, 'Configuration must return a table'
    end

    local function isIntegerInRange(value, minimum, maximum)
        return isFiniteNumber(value)
            and value == math.floor(value)
            and value >= minimum
            and value <= maximum
    end

    if not isIntegerInRange(config.PORT, 1, 65535) then
        return nil, 'PORT must be an integer from 1 to 65535'
    end
    if not isIntegerInRange(config.STEERING_LIMIT, 1, 255)
        or not isIntegerInRange(config.THROTTLE_LIMIT, 1, 255)
        or not isIntegerInRange(config.BRAKE_LIMIT, 1, 255) then
        return nil, 'Control limits must be integers from 1 to 255'
    end
    if not isIntegerInRange(config.INPUT_TIMEOUT_MS, 100, 5000) then
        return nil, 'INPUT_TIMEOUT_MS must be from 100 to 5000'
    end
    if not isIntegerInRange(config.HOLD_LAST_MS, 0, 10000)
        or not isIntegerInRange(config.RELEASE_RAMP_MS, 0, 10000) then
        return nil, 'HOLD_LAST_MS and RELEASE_RAMP_MS must be from 0 to 10000'
    end
    if not isFiniteNumber(config.STOP_BRAKE_SPEED)
        or config.STOP_BRAKE_SPEED < 0
        or config.STOP_BRAKE_SPEED > 10 then
        return nil, 'STOP_BRAKE_SPEED must be from 0 to 10'
    end
    if not isIntegerInRange(config.MAX_REQUEST_BYTES, 1024, 65536)
        or not isIntegerInRange(config.MAX_CLIENTS, 1, 32)
        or not isFiniteNumber(config.CLIENT_TIMEOUT_SECONDS)
        or config.CLIENT_TIMEOUT_SECONDS <= 0
        or config.CLIENT_TIMEOUT_SECONDS > 60 then
        return nil, 'Invalid HTTP server limits'
    end
    if not isIntegerInRange(config.PIN_DIGITS, 4, 8) then
        return nil, 'PIN_DIGITS must be from 4 to 8'
    end
    if not isIntegerInRange(config.AUTH_MAX_FAILURES, 1, 100)
        or not isIntegerInRange(config.AUTH_WINDOW_MS, 1000, 600000) then
        return nil, 'Invalid AUTH_MAX_FAILURES / AUTH_WINDOW_MS'
    end
    if type(config.SIGNAL_AUTO_CANCEL) ~= 'boolean'
        or not isFiniteNumber(config.SIGNAL_ARM_PERCENT)
        or not isFiniteNumber(config.SIGNAL_RELEASE_PERCENT)
        or config.SIGNAL_ARM_PERCENT < 1 or config.SIGNAL_ARM_PERCENT > 100
        or config.SIGNAL_RELEASE_PERCENT < 0
        or config.SIGNAL_RELEASE_PERCENT >= config.SIGNAL_ARM_PERCENT then
        return nil, 'Invalid turn signal auto-cancel settings'
    end
    if type(config.READ_REAL_STATE) ~= 'table'
        or not isIntegerInRange(config.CONFIRM_TIMEOUT_MS, 200, 10000) then
        return nil, 'Invalid READ_REAL_STATE / CONFIRM_TIMEOUT_MS'
    end
    if not isFiniteNumber(config.SPEED_TO_KMH) or config.SPEED_TO_KMH <= 0 then
        return nil, 'SPEED_TO_KMH must be a positive number'
    end
    if not isIntegerInRange(config.INFO_REFRESH_MS, 20, 5000) then
        return nil, 'INFO_REFRESH_MS must be from 20 to 5000'
    end
    if not isFiniteNumber(config.CRUISE_MIN_KMH) or config.CRUISE_MIN_KMH < 0
        or not isFiniteNumber(config.CRUISE_KP) or config.CRUISE_KP < 0
        or not isFiniteNumber(config.CRUISE_KI) or config.CRUISE_KI < 0
        or not isFiniteNumber(config.CRUISE_I_MAX) or config.CRUISE_I_MAX <= 0 then
        return nil, 'Invalid cruise control settings'
    end
    local backendsOk, backendsError = validateBackends(config.BACKENDS)
    if not backendsOk then
        return nil, backendsError
    end
    return validateRole(config.ROLE, config.DOOR_IDS)
end

-- Origen y PIN. Devuelve la tabla de campos del formulario o nil, error, status.
local function authenticate(body, expectedPin, headers)
    headers = headers or {}
    local host = headers.host
    local origin = headers.origin
    if origin and (not host
        or string.lower(origin) ~= 'http://' .. string.lower(host)) then
        return nil, 'Origin rejected', 403
    end

    local fields = parseForm(body)
    if fields.pin ~= expectedPin then
        return nil, 'PIN rejected', 403
    end
    return fields
end

function Core.parseInput(body, expectedPin, headers)
    local fields, authError, authStatus = authenticate(body, expectedPin, headers)
    if not fields then
        return nil, authError, authStatus
    end

    local steering = tonumber(fields.steering)
    local throttle = tonumber(fields.throttle)
    local brake = tonumber(fields.brake)
    if not isFiniteNumber(steering)
        or not isFiniteNumber(throttle)
        or not isFiniteNumber(brake)
        or steering < -100 or steering > 100
        or throttle < 0 or throttle > 100
        or brake < 0 or brake > 100
        or (fields.gear ~= 'N' and fields.gear ~= 'D' and fields.gear ~= 'R')
        or (fields.enabled ~= '0' and fields.enabled ~= '1')
        or (fields.horn ~= nil and fields.horn ~= '0' and fields.horn ~= '1') then
        return nil, 'Invalid controls', 400
    end

    return {
        enabled = fields.enabled == '1',
        gear = fields.gear,
        steering = steering,
        throttle = throttle,
        brake = brake,
        horn = fields.horn == '1'
    }
end

function Core.parseAction(body, expectedPin, headers)
    local fields, authError, authStatus = authenticate(body, expectedPin, headers)
    if not fields then
        return nil, authError, authStatus
    end

    local definition = Core.ACTIONS[fields.name or '']
    local value = tonumber(fields.value)
    if not definition
        or not isFiniteNumber(value)
        or value ~= math.floor(value)
        or value < definition.min
        or value > definition.max then
        return nil, 'Invalid action', 400
    end
    return { name = fields.name, value = value }
end

-- Milisegundos entre dos lecturas de getGameTimer() (que da la vuelta a los 2^32).
function Core.elapsedMs(now, since)
    local elapsed = now - since
    if elapsed < 0 then
        elapsed = elapsed + UINT32_RANGE
    end
    return elapsed
end

function Core.isInputFresh(now, lastInputAt, timeout)
    if not isFiniteNumber(now) or not isFiniteNumber(lastInputAt) then
        return false
    end
    return Core.elapsedMs(now, lastInputAt) <= timeout
end

-- Estado de la senal segun la antiguedad (ms) de la ultima entrada recibida.
-- Devuelve factor, modo:
--   1, 'live'   llegan datos con normalidad
--   1, 'hold'   senal perdida: se sigue aplicando la ultima entrada
--   0..1,'ramp' se esta soltando de forma gradual
--   0, 'lost'   ya se solto todo
function Core.signalState(ageMs, config)
    if ageMs <= config.INPUT_TIMEOUT_MS then
        return 1, 'live'
    end
    local lostFor = ageMs - config.INPUT_TIMEOUT_MS
    if lostFor <= config.HOLD_LAST_MS then
        return 1, 'hold'
    end
    local ramp = lostFor - config.HOLD_LAST_MS
    if ramp < config.RELEASE_RAMP_MS then
        return 1 - ramp / config.RELEASE_RAMP_MS, 'ramp'
    end
    return 0, 'lost'
end

-- Multiplica un valor de tecla (puede ser negativo) por un factor 0..1.
function Core.scaleInput(value, factor)
    return round(value * factor)
end

function Core.percentToInput(percent, limit)
    local value = percent * limit / 100
    return round(value)
end

-- En D el acelerador acelera y el freno frena (solo si el auto se mueve, para
-- no pasar a marcha atras con el auto detenido). En R es al reves: la tecla de
-- freno del juego hace retroceder y la de acelerar frena el retroceso.
function Core.mapInput(input, speed, config)
    local result = {
        steering = 0,
        accelerate = 0,
        brake = 0
    }
    if not input or not input.enabled then
        return result
    end

    result.steering = Core.percentToInput(input.steering, config.STEERING_LIMIT)
    local moving = math.abs(speed) > config.STOP_BRAKE_SPEED
    if input.gear == 'D' then
        result.accelerate = Core.percentToInput(input.throttle, config.THROTTLE_LIMIT)
        if moving then
            result.brake = Core.percentToInput(input.brake, config.BRAKE_LIMIT)
        end
    elseif input.gear == 'R' then
        result.brake = Core.percentToInput(input.throttle, config.BRAKE_LIMIT)
        if moving then
            result.accelerate = Core.percentToInput(input.brake, config.BRAKE_LIMIT)
        end
    end
    return result
end

-- Estado de las acciones discretas -------------------------------------------

function Core.newState()
    local state = {}
    for name in pairs(Core.ACTIONS) do
        state[name] = 0
    end
    return state
end

function Core.resetState(state)
    for name in pairs(Core.ACTIONS) do
        state[name] = 0
    end
end

-- Guarda el valor y resuelve exclusiones (balizas <-> luces de giro).
-- Devuelve la lista de cambios extra que hay que ejecutar en el juego.
function Core.applyAction(state, name, value)
    local sideEffects = {}
    state[name] = value
    if name == 'hazards' and value == 1 and state.signal ~= 0 then
        sideEffects[#sideEffects + 1] = { name = 'signal', value = 0, previous = state.signal }
        state.signal = 0
    elseif name == 'signal' and value ~= 0 and state.hazards ~= 0 then
        sideEffects[#sideEffects + 1] = { name = 'hazards', value = 0, previous = state.hazards }
        state.hazards = 0
    end
    return sideEffects
end

-- Roleo: mensajes de susurro que simulan acciones -----------------------------

-- Texto completo a enviar al servidor para (accion, valor), o nil si no hay.
function Core.roleMessage(config, name, value)
    local role = config.ROLE
    local byValue = role and role.MESSAGES and role.MESSAGES[name]
    local text = byValue and byValue[value]
    if not text then
        return nil
    end
    return string.format(role.FORMAT, text)
end

function Core.newRoleQueue()
    return { items = {}, announced = {}, lastAt = nil }
end

-- Al cambiar de vehiculo el estado vuelve a cero: se olvida lo pendiente y lo anunciado.
-- (lastAt se conserva para que el anti-flood siga valiendo.)
function Core.roleReset(queue)
    queue.items = {}
    queue.announced = {}
end

function Core.roleEnqueue(queue, config, name, value)
    local text = Core.roleMessage(config, name, value)
    if not text then
        return
    end
    -- un mensaje pendiente de la misma accion se reemplaza (solo importa el ultimo estado)
    for _, item in ipairs(queue.items) do
        if item.name == name then
            item.value = value
            item.text = text
            return
        end
    end
    queue.items[#queue.items + 1] = { name = name, value = value, text = text }
end

-- Devuelve el texto que hay que enviar ahora, o nil. Llamar una vez por frame.
function Core.roleNext(queue, now, config)
    while #queue.items > 0 do
        local item = queue.items[1]
        if (queue.announced[item.name] or 0) == item.value then
            -- el servidor ya "sabe" ese estado (p. ej. se prendio y se apago antes de enviar)
            table.remove(queue.items, 1)
        else
            if queue.lastAt and Core.elapsedMs(now, queue.lastAt) < config.ROLE.MIN_INTERVAL_MS then
                return nil
            end
            table.remove(queue.items, 1)
            queue.announced[item.name] = item.value
            queue.lastAt = now
            return item.text
        end
    end
    return nil
end

-- Luces de giro que se apagan solas ---------------------------------------------

function Core.newTurnTracker()
    return { signal = 0, armed = false }
end

-- steering: porcentaje de giro de la app (-100 izquierda .. 100 derecha).
-- Devuelve true cuando la luz debe apagarse: el volante se giro hacia el lado de la luz
-- (>= SIGNAL_ARM_PERCENT) y despues volvio casi al centro (<= SIGNAL_RELEASE_PERCENT).
function Core.turnSignalShouldCancel(tracker, signal, steering, config)
    if signal == 0 then
        tracker.signal = 0
        tracker.armed = false
        return false
    end
    if tracker.signal ~= signal then
        tracker.signal = signal
        tracker.armed = false
    end

    local direction = (signal == 1) and -1 or 1
    local toward = steering * direction
    if not tracker.armed then
        if toward >= config.SIGNAL_ARM_PERCENT then
            tracker.armed = true
        end
        return false
    end
    return toward <= config.SIGNAL_RELEASE_PERCENT
end

-- Proteccion contra adivinar el PIN ---------------------------------------------

function Core.newAuthGuard()
    return { failures = {} }
end

function Core.authAllowed(guard, now, config)
    local kept = {}
    for _, at in ipairs(guard.failures) do
        if Core.elapsedMs(now, at) <= config.AUTH_WINDOW_MS then
            kept[#kept + 1] = at
        end
    end
    guard.failures = kept
    return #kept < config.AUTH_MAX_FAILURES
end

function Core.authFailed(guard, now)
    guard.failures[#guard.failures + 1] = now
end

-- Velocidad crucero (PI) -----------------------------------------------------

function Core.newCruise()
    return { target = nil, integral = 0, lastAt = nil }
end

-- Devuelve el valor de la tecla de acelerar (0 a THROTTLE_LIMIT).
function Core.cruiseStep(cruise, speedKmh, nowSeconds, config)
    local dt = 0
    if cruise.lastAt then
        dt = nowSeconds - cruise.lastAt
    end
    cruise.lastAt = nowSeconds
    if dt < 0 or dt > 0.5 then
        dt = 0
    end

    local err = cruise.target - speedKmh
    cruise.integral = clamp(cruise.integral + err * dt, 0, config.CRUISE_I_MAX)
    local output = err * config.CRUISE_KP + cruise.integral * config.CRUISE_KI
    return clamp(round(output), 0, config.THROTTLE_LIMIT)
end

-- Respuesta -------------------------------------------------------------------

function Core.buildSnapshot(state, info, input)
    local engine = state.engine
    if info.engine ~= nil then
        engine = info.engine and 1 or 0
    end
    return {
        v = Core.PROTOCOL_VERSION,
        inCar = info.inCar and 1 or 0,
        speed = info.speed or 0,
        gear = input and input.gear or 'N',
        gearNum = info.gearNum or 0,
        pax = info.pax or 0,
        paxMax = info.paxMax or 0,
        active = info.active and 1 or 0,
        engine = engine,
        lock = state.lock,
        lights = state.lights,
        highbeam = state.highbeam,
        hazards = state.hazards,
        signal = state.signal,
        belt = state.belt,
        handbrake = state.handbrake,
        wipers = state.wipers,
        cruise = state.cruise,
        cruiseSpeed = info.cruiseSpeed or 0,
        door = state.door
    }
end

local function formatValue(value)
    if type(value) == 'number' then
        if value == math.floor(value) then
            return string.format('%d', value)
        end
        return string.format('%.1f', value)
    end
    return tostring(value)
end

function Core.encodeState(snapshot)
    local parts = {}
    for _, key in ipairs(STATE_KEYS) do
        local value = snapshot[key]
        if value ~= nil then
            parts[#parts + 1] = key .. '=' .. formatValue(value)
        end
    end
    return table.concat(parts, '&')
end

return Core

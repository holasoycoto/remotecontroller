-- Pruebas unitarias de la logica pura del mod. Uso (desde mod/):
--   lua5.1 tests/core_test.lua
package.path = 'moonloader/?.lua;' .. package.path

local core = require 'lib.webdrive.control_core'
local config = require 'lib.webdrive.config'

local failures = 0
local function check(name, condition, detail)
    if condition then
        print('ok   ' .. name)
    else
        failures = failures + 1
        print('FAIL ' .. name .. (detail and (' -> ' .. tostring(detail)) or ''))
    end
end

local function form(fields)
    local parts = {}
    for key, value in pairs(fields) do parts[#parts + 1] = key .. '=' .. value end
    return table.concat(parts, '&')
end

-- config -----------------------------------------------------------------
check('config valida', core.validateConfig(config) == true)
local broken = setmetatable({ BACKENDS = { engine = { type = 'chat' } } }, { __index = config })
check('config rechaza chat sin comando', core.validateConfig(broken) == nil)

-- parseInput ---------------------------------------------------------------
local good = { pin = '12345678', enabled = '1', gear = 'D', steering = '-40', throttle = '50', brake = '0' }
local input = core.parseInput(form(good), '12345678', { host = 'a:1' })
check('parseInput ok', input and input.enabled and input.gear == 'D' and input.steering == -40 and input.horn == false)

good.horn = '1'
input = core.parseInput(form(good), '12345678', {})
check('parseInput horn', input and input.horn == true)

local _, _, status = core.parseInput(form(good), '00000000', {})
check('parseInput pin incorrecto -> 403', status == 403)

_, _, status = core.parseInput(form(good), '12345678', { host = 'a:1', origin = 'http://evil.com' })
check('parseInput origen ajeno -> 403', status == 403)

good.steering = '500'
_, _, status = core.parseInput(form(good), '12345678', {})
check('parseInput fuera de rango -> 400', status == 400)
good.steering = '0'; good.horn = '2'
_, _, status = core.parseInput(form(good), '12345678', {})
check('parseInput horn invalido -> 400', status == 400)

-- parseAction ---------------------------------------------------------------
local action = core.parseAction('pin=1&name=lights&value=3', '1', {})
check('parseAction ok', action and action.name == 'lights' and action.value == 3)
_, _, status = core.parseAction('pin=1&name=lights&value=4', '1', {})
check('parseAction valor fuera de rango', status == 400)
_, _, status = core.parseAction('pin=1&name=nitro&value=1', '1', {})
check('parseAction nombre desconocido', status == 400)
_, _, status = core.parseAction('pin=1&name=engine&value=1.5', '1', {})
check('parseAction valor no entero', status == 400)
_, _, status = core.parseAction('pin=2&name=engine&value=1', '1', {})
check('parseAction pin incorrecto', status == 403)

-- mapInput ----------------------------------------------------------------
local function map(gear, throttle, brake, speed, enabled)
    return core.mapInput({ enabled = enabled ~= false, gear = gear, steering = 100, throttle = throttle, brake = brake }, speed, config)
end
local m = map('D', 100, 0, 0)
check('D acelera', m.accelerate == 255 and m.brake == 0 and m.steering == 128)
m = map('D', 0, 100, 0)
check('D detenido: freno no hace marcha atras', m.brake == 0 and m.accelerate == 0)
m = map('D', 0, 100, 5)
check('D en movimiento: frena', m.brake == 120)
m = map('R', 100, 0, 0)
check('R: acelerador = tecla de freno del juego', m.brake == 120 and m.accelerate == 0)
m = map('R', 0, 100, 5)
check('R en movimiento: pedal de freno frena el retroceso', m.accelerate == 120 and m.brake == 0)
m = map('R', 0, 100, 0)
check('R detenido: pedal de freno no avanza', m.accelerate == 0)
m = map('N', 100, 100, 5)
check('N: sin traccion pero con direccion', m.accelerate == 0 and m.brake == 0 and m.steering == 128)
m = map('D', 100, 0, 0, false)
check('deshabilitado: todo en 0', m.accelerate == 0 and m.steering == 0)

-- frescura de entrada --------------------------------------------------------
check('fresco', core.isInputFresh(1000, 800, 500))
check('vencido', not core.isInputFresh(1000, 100, 500))
check('wrap uint32', core.isInputFresh(10, 4294967290, 500))

-- senal perdida: mantener la ultima entrada y soltar gradualmente -------------
local function signal(age) local factor, mode = core.signalState(age, config) return factor, mode end
local f, mode = signal(0)
check('senal normal', f == 1 and mode == 'live')
f, mode = signal(config.INPUT_TIMEOUT_MS)
check('justo en el limite sigue normal', f == 1 and mode == 'live')
f, mode = signal(config.INPUT_TIMEOUT_MS + 1)
check('recien perdida: mantiene la ultima entrada', f == 1 and mode == 'hold')
f, mode = signal(config.INPUT_TIMEOUT_MS + config.HOLD_LAST_MS)
check('fin del mantenimiento', f == 1 and mode == 'hold')
f, mode = signal(config.INPUT_TIMEOUT_MS + config.HOLD_LAST_MS + config.RELEASE_RAMP_MS / 2)
check('a mitad de la rampa el factor es 0.5', mode == 'ramp' and math.abs(f - 0.5) < 1e-9, f)
f, mode = signal(config.INPUT_TIMEOUT_MS + config.HOLD_LAST_MS + config.RELEASE_RAMP_MS)
check('terminada la rampa se suelta todo', f == 0 and mode == 'lost')
local instant = setmetatable({ HOLD_LAST_MS = 0, RELEASE_RAMP_MS = 0 }, { __index = config })
f, mode = core.signalState(instant.INPUT_TIMEOUT_MS + 1, instant)
check('HOLD=0 y RAMP=0: se suelta apenas se pierde la senal', f == 0 and mode == 'lost')
check('config con HOLD invalido se rechaza', core.validateConfig(setmetatable({ HOLD_LAST_MS = -1 }, { __index = config })) == nil)
check('scaleInput positivo', core.scaleInput(255, 0.5) == 128)
check('scaleInput negativo', core.scaleInput(-128, 0.25) == -32)
check('scaleInput a cero', core.scaleInput(-100, 0) == 0)

-- exclusion balizas / giro --------------------------------------------------
local state = core.newState()
core.applyAction(state, 'signal', 1)
local effects = core.applyAction(state, 'hazards', 1)
check('balizas apagan el giro', state.hazards == 1 and state.signal == 0 and effects[1].name == 'signal' and effects[1].previous == 1)
effects = core.applyAction(state, 'signal', 2)
check('giro apaga las balizas', state.hazards == 0 and state.signal == 2 and effects[1].name == 'hazards')
core.resetState(state)
check('resetState', state.signal == 0 and state.engine == 0)

-- crucero: simula un auto simple y comprueba que converge al objetivo ---------
local cruise = core.newCruise()
cruise.target = 80
local speed, t = 60, 0
for _ = 1, 60 * 40 do
    local accelerate = core.cruiseStep(cruise, speed, t, config)
    local drive = accelerate / 255 * 160      -- empuje
    local drag = speed * 0.9                  -- resistencia
    speed = speed + (drive - drag) * (1 / 60)
    t = t + 1 / 60
end
check('crucero converge a +-1 km/h', math.abs(speed - 80) <= 1, speed)

cruise = core.newCruise()
cruise.target = 80
check('crucero no frena ni acelera de mas', core.cruiseStep(cruise, 100, 0, config) == 0)

-- respuesta ------------------------------------------------------------------
state = core.newState()
state.lights = 2
local snapshot = core.buildSnapshot(state, { inCar = true, speed = 45.25, pax = 2, paxMax = 3, engine = true, cruiseSpeed = 0, active = true }, { gear = 'D' })
local body = core.encodeState(snapshot)
check('encodeState', body:find('^v=2&inCar=1&speed=45.2&gear=D&gearNum=0&pax=2&paxMax=3&active=1&engine=1&lock=0&lights=2&') ~= nil, body)

-- config: ROLE y DOOR_IDS ---------------------------------------------------
local function withRole(changes)
    local role = { FORMAT = config.ROLE.FORMAT, MIN_INTERVAL_MS = config.ROLE.MIN_INTERVAL_MS, MESSAGES = config.ROLE.MESSAGES }
    for key, value in pairs(changes) do role[key] = value end
    return setmetatable({ ROLE = role }, { __index = config })
end
check('ROLE sin %s se rechaza', core.validateConfig(withRole({ FORMAT = '~' })) == nil)
check('ROLE con formato roto se rechaza', core.validateConfig(withRole({ FORMAT = '~%d%d' })) == nil)
check('ROLE con corchetes es valido', core.validateConfig(withRole({ FORMAT = '~[%s]' })) == true)
check('ROLE con accion inexistente se rechaza', core.validateConfig(withRole({ MESSAGES = { nitro = { [1] = 'x' } } })) == nil)
check('ROLE con valor fuera de rango se rechaza', core.validateConfig(withRole({ MESSAGES = { belt = { [5] = 'x' } } })) == nil)
check('DOOR_IDS invalido se rechaza', core.validateConfig(setmetatable({ DOOR_IDS = { 9 } }, { __index = config })) == nil)

-- roleo ------------------------------------------------------------------------
check('roleMessage cinturon', core.roleMessage(config, 'belt', 1) == '~Driving belt: on')
check('roleMessage cinturon off', core.roleMessage(config, 'belt', 0) == '~Driving belt: off')
check('roleMessage sin entrada -> nil', core.roleMessage(config, 'engine', 1) == nil)
local bracket = setmetatable({ ROLE = { FORMAT = '~[%s]', MIN_INTERVAL_MS = 0, MESSAGES = config.ROLE.MESSAGES } }, { __index = config })
check('roleMessage respeta FORMAT', core.roleMessage(bracket, 'belt', 1) == '~[Driving belt: on]')

local queue = core.newRoleQueue()
core.roleEnqueue(queue, config, 'belt', 1)
check('roleNext envia el primero enseguida', core.roleNext(queue, 1000, config) == '~Driving belt: on')
core.roleEnqueue(queue, config, 'wipers', 1)
check('anti-flood: espera el intervalo', core.roleNext(queue, 1400, config) == nil)
check('anti-flood: pasa al cumplirse', core.roleNext(queue, 1800, config) == '~Wipers: on')

core.roleEnqueue(queue, config, 'hazards', 1)
core.roleEnqueue(queue, config, 'hazards', 0)
check('encendido y apagado antes de enviar -> no se dice nada', core.roleNext(queue, 5000, config) == nil and #queue.items == 0)

core.roleEnqueue(queue, config, 'signal', 1)
core.roleEnqueue(queue, config, 'belt', 0)
core.roleEnqueue(queue, config, 'signal', 2)
check('mismo mensaje pendiente se reemplaza', core.roleNext(queue, 6000, config) == '~Turn signal: right')
check('mantiene el orden de los demas', core.roleNext(queue, 7000, config) == '~Driving belt: off')

core.roleReset(queue)
core.roleEnqueue(queue, config, 'belt', 1)
check('tras reiniciar (otro vehiculo) vuelve a anunciar', core.roleNext(queue, 9000, config) == '~Driving belt: on')

queue = core.newRoleQueue()
core.roleEnqueue(queue, config, 'belt', 1)
core.roleNext(queue, 4294967000, config)
core.roleEnqueue(queue, config, 'wipers', 1)
check('anti-flood con vuelta del temporizador', core.roleNext(queue, 100, config) == nil and core.roleNext(queue, 600, config) == '~Wipers: on')

-- PIN y proteccion contra fuerza bruta ------------------------------------------
check('PIN_DIGITS=4 es valido', core.validateConfig(config) == true and config.PIN_DIGITS == 4)
check('PIN_DIGITS=3 se rechaza', core.validateConfig(setmetatable({ PIN_DIGITS = 3 }, { __index = config })) == nil)
check('PIN_DIGITS=9 se rechaza', core.validateConfig(setmetatable({ PIN_DIGITS = 9 }, { __index = config })) == nil)

local guard = core.newAuthGuard()
local small = setmetatable({ AUTH_MAX_FAILURES = 3, AUTH_WINDOW_MS = 1000 }, { __index = config })
check('sin fallos se permite', core.authAllowed(guard, 100, small))
core.authFailed(guard, 100); core.authFailed(guard, 200)
check('2 fallos de 3: aun se permite', core.authAllowed(guard, 300, small))
core.authFailed(guard, 300)
check('3 fallos: se bloquea', not core.authAllowed(guard, 400, small))
check('sigue bloqueado casi al final de la ventana', not core.authAllowed(guard, 1050, small))
check('al vencer el primer fallo se libera', core.authAllowed(guard, 1150, small))
check('config con AUTH invalido se rechaza', core.validateConfig(setmetatable({ AUTH_MAX_FAILURES = 0 }, { __index = config })) == nil)

-- luces de giro que se apagan solas -----------------------------------------------
local tracker = core.newTurnTracker()
check('sin luz no hace nada', core.turnSignalShouldCancel(tracker, 0, -80, config) == false)
check('izquierda: volante aun al centro no cancela', core.turnSignalShouldCancel(tracker, 1, 0, config) == false)
check('izquierda: giro chico no arma', core.turnSignalShouldCancel(tracker, 1, -20, config) == false and tracker.armed == false)
check('izquierda: giro a la izquierda arma', core.turnSignalShouldCancel(tracker, 1, -50, config) == false and tracker.armed == true)
check('izquierda: sigue girando, no cancela', core.turnSignalShouldCancel(tracker, 1, -35, config) == false)
check('izquierda: volviendo (20%), todavia no', core.turnSignalShouldCancel(tracker, 1, -20, config) == false)
check('izquierda: vuelve al centro, cancela', core.turnSignalShouldCancel(tracker, 1, -5, config) == true)
tracker = core.newTurnTracker()
core.turnSignalShouldCancel(tracker, 2, -70, config)
check('derecha: girar al lado contrario no arma', tracker.armed == false and core.turnSignalShouldCancel(tracker, 2, 0, config) == false)
core.turnSignalShouldCancel(tracker, 2, 60, config)
check('derecha: giro a la derecha arma', tracker.armed == true)
check('derecha: vuelve al centro, cancela', core.turnSignalShouldCancel(tracker, 2, 3, config) == true)
tracker = core.newTurnTracker()
core.turnSignalShouldCancel(tracker, 1, -60, config)
check('cambiar de luz reinicia el armado', core.turnSignalShouldCancel(tracker, 2, 0, config) == false and tracker.armed == false)
check('config con RELEASE >= ARM se rechaza', core.validateConfig(setmetatable({ SIGNAL_RELEASE_PERCENT = 40 }, { __index = config })) == nil)
check('lock es una accion valida', core.parseAction('pin=1&name=lock&value=1', '1', {}) ~= nil)
check('lock=2 se rechaza', select(3, core.parseAction('pin=1&name=lock&value=2', '1', {})) == 400)

if failures > 0 then
    print(failures .. ' prueba(s) fallaron')
    os.exit(1)
end
print('todas las pruebas pasaron')

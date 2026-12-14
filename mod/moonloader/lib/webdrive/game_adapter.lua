local vehicleKeys = require 'game.keys'.vehicle

local GameAdapter = {}

local owned = {}            -- teclas que este modulo esta escribiendo (keyId -> true)
local lastVehicle = nil
local cruise = nil
local roleQueue = nil
local turnTracker = nil
local pending = {}          -- accion -> { value, since }: comando enviado, esperando que el juego lo confirme
local lastPassengersAt = nil
local warned = {}
local warn = function() end

local info = {
    inCar = false,
    speed = 0,          -- km/h
    gearNum = 0,        -- marcha real del auto segun getCarCurrentGear
    pax = 0,
    paxMax = 0,
    engine = nil,       -- true/false (valor pedido hasta que el juego lo confirme), nil si no se puede leer
    cruiseSpeed = 0,
    active = false      -- true mientras se aplican los mandos analogicos
}

function GameAdapter.setWarn(callback)
    warn = callback or function() end
end

local function warnOnce(key, message)
    if not warned[key] then
        warned[key] = true
        warn(message)
    end
end

local function native(name)
    local candidate = _G[name]
    if type(candidate) == 'function' then
        return candidate
    end
    return nil
end

local function currentVehicle()
    if isCharInAnyCar(PLAYER_PED) then
        return storeCarCharIsInNoSave(PLAYER_PED)
    end
    return nil
end

local function countPassengers(vehicle)
    local maximum = native('getMaximumNumberOfPassengers')
    local isFree = native('isCarPassengerSeatFree')
    if not maximum or not isFree then
        return 0, 0
    end

    local seats = maximum(vehicle)
    local count = 0
    for seat = 0, seats - 1 do
        if not isFree(vehicle, seat) then
            count = count + 1
        end
    end
    return count, seats
end

local function refreshInfo(core, vehicle, now, config)
    if not vehicle then
        info.inCar = false
        info.speed = 0
        info.gearNum = 0
        info.pax = 0
        info.paxMax = 0
        info.engine = nil
        lastPassengersAt = nil
        return
    end

    info.inCar = true
    info.speed = getCarSpeed(vehicle) * config.SPEED_TO_KMH

    local currentGear = native('getCarCurrentGear')
    info.gearNum = currentGear and currentGear(vehicle) or 0

    -- El motor lo maneja el servidor (/engine): se lee el estado real. Mientras se espera que
    -- el comando haga efecto se muestra el valor pedido, para que un segundo toque no lo revierta.
    local engineOn = config.READ_REAL_STATE.engine and native('isCarEngineOn')
    if engineOn then
        local real = engineOn(vehicle) and 1 or 0
        local waiting = pending.engine
        if waiting and (real == waiting.value
            or core.elapsedMs(now, waiting.since) > config.CONFIRM_TIMEOUT_MS) then
            pending.engine = nil
            waiting = nil
        end
        local shown = waiting and waiting.value or real
        info.engine = (shown == 1)
    else
        info.engine = nil
    end

    if not lastPassengersAt or now - lastPassengersAt >= config.INFO_REFRESH_MS then
        lastPassengersAt = now
        info.pax, info.paxMax = countPassengers(vehicle)
    end
end

-- Escribe las teclas deseadas este frame y suelta las que dejaron de usarse.
local function reconcile(desired)
    for keyId, value in pairs(desired) do
        setGameKeyState(keyId, value)
        owned[keyId] = true
    end
    for keyId in pairs(owned) do
        if desired[keyId] == nil then
            setGameKeyState(keyId, 0)
            owned[keyId] = nil
        end
    end
end

function GameAdapter.release()
    for keyId in pairs(owned) do
        setGameKeyState(keyId, 0)
        owned[keyId] = nil
    end
    info.active = false
end

-- La bocina solo suena con senal normal: si se perdio la conexion no debe quedar trabada.
local function currentValue(name, state, input, mode)
    if name == 'horn' then
        return (input.horn and mode == 'live') and 1 or 0
    end
    return state[name] or 0
end

local function stopCruise(state)
    state.cruise = 0
    cruise.target = nil
    cruise.integral = 0
    cruise.lastAt = nil
    info.cruiseSpeed = 0
end

-- Devuelve el valor de acelerar que pide el crucero, o nil si no esta activo.
local function updateCruise(core, state, input, mapped, speedKmh, now, config)
    if state.cruise ~= 1 then
        cruise.target = nil
        cruise.integral = 0
        cruise.lastAt = nil
        info.cruiseSpeed = 0
        return nil
    end

    if input.gear ~= 'D'
        or state.handbrake == 1
        or info.engine == false
        or (input.enabled and input.brake > 0) then
        stopCruise(state)
        return nil
    end

    if cruise.target == nil then
        if speedKmh < config.CRUISE_MIN_KMH then
            stopCruise(state)
            return nil
        end
        cruise.target = math.floor(speedKmh + 0.5)
        -- arranca con el acelerador que ya se estaba usando, para no "saltar"
        local seed = mapped.accelerate / config.CRUISE_KI
        if seed > config.CRUISE_I_MAX then seed = config.CRUISE_I_MAX end
        cruise.integral = seed
    elseif speedKmh < config.CRUISE_MIN_KMH * 0.5 then
        stopCruise(state)
        return nil
    end

    info.cruiseSpeed = cruise.target
    return core.cruiseStep(cruise, speedKmh, now / 1000, config)
end

-- Acciones discretas ----------------------------------------------------------

local NATIVE = {
    door = function(vehicle, value, config)
        local openDoor = native('openCarDoor')
        local closeAll = native('closeAllCarDoors')
        if not openDoor or not closeAll then return false end
        if value == 1 then
            for _, id in ipairs(config.DOOR_IDS) do
                openDoor(vehicle, id)
            end
        else
            closeAll(vehicle)
        end
        return true
    end,
    engine = function(vehicle, value)
        local switchEngine = native('switchCarEngine')
        if not switchEngine then return false end
        switchEngine(vehicle, value == 1)
        return true
    end,
    lights = function(vehicle, value)
        local forceLights = native('forceCarLights')
        if not forceLights then return false end
        -- 1 = forzar apagadas, 2 = forzar encendidas. El juego no distingue
        -- posicion / baja / alta: para eso usa un backend 'chat' o 'key'.
        forceLights(vehicle, value == 0 and 1 or 2)
        return true
    end
}

local function runBackend(name, value, previous, vehicle, config)
    local backend = config.BACKENDS[name] or { type = 'none' }

    if backend.type == 'native' then
        local handler = NATIVE[name]
        if not handler then
            return nil, 'No native implementation for ' .. name, 501
        end
        local ok, result = pcall(handler, vehicle, value, config)
        if not ok or result == false then
            return nil, 'Native call unavailable for ' .. name, 501
        end
    elseif backend.type == 'chat' then
        if value ~= previous then
            local command = backend.commands and backend.commands[value] or backend.command
            local send = native('sampSendChat')
            if command and send then
                send(command)
                return true, true
            end
        end
    end
    -- 'key' y 'none': el estado se guarda y, para 'key', update() sostiene la tecla.
    return true, false
end

-- Valor que se considera vigente para decidir si hace falta mandar un comando.
local function shownValue(name, state)
    if name == 'engine' and info.engine ~= nil then
        return info.engine and 1 or 0
    end
    return state[name]
end

-- Ejecuta una accion (efecto en el juego + estado + roleo). Lo usan la app (/action) y la
-- cancelacion automatica de las luces de giro. Devuelve true o nil, mensaje, codigo.
local function performAction(core, name, value, state, config, vehicle, now)
    local ok, sent, status = runBackend(name, value, shownValue(name, state), vehicle, config)
    if not ok then
        return nil, sent, status
    end
    if sent and name == 'engine' and info.engine ~= nil then
        pending.engine = { value = value, since = now }
        info.engine = (value == 1)
    end

    roleQueue = roleQueue or core.newRoleQueue()
    core.roleEnqueue(roleQueue, config, name, value)
    for _, effect in ipairs(core.applyAction(state, name, value)) do
        runBackend(effect.name, effect.value, effect.previous, vehicle, config)
        core.roleEnqueue(roleQueue, config, effect.name, effect.value)
    end
    return true
end


-- Envia, si toca, el siguiente mensaje de roleo pendiente.
local function pumpRole(core, now, config)
    local text = core.roleNext(roleQueue, now, config)
    if text then
        local send = native('sampSendChat')
        if send then
            send(text)
        end
    end
end

function GameAdapter.update(core, input, lastInputAt, config, state)
    cruise = cruise or core.newCruise()
    roleQueue = roleQueue or core.newRoleQueue()
    turnTracker = turnTracker or core.newTurnTracker()
    local now = getGameTimer()
    local vehicle = currentVehicle()

    if vehicle ~= lastVehicle then
        lastVehicle = vehicle
        core.resetState(state)
        core.roleReset(roleQueue)
        cruise = core.newCruise()
        turnTracker = core.newTurnTracker()
        pending = {}
    end
    refreshInfo(core, vehicle, now, config)

    local blocked = sampIsChatInputActive() or sampIsDialogActive()
    if vehicle and not blocked then
        pumpRole(core, now, config)
    end

    local factor, mode = 0, 'lost'
    if input then
        factor, mode = core.signalState(core.elapsedMs(now, lastInputAt), config)
    end

    if not vehicle or not input or mode == 'lost' then
        if state.cruise == 1 then
            stopCruise(state)
        end
        GameAdapter.release()
        return
    end

    if blocked then
        GameAdapter.release()
        return
    end

    -- Luz de giro que se apaga sola al girar el volante hacia su lado y volver al centro.
    if mode == 'live' and config.SIGNAL_AUTO_CANCEL then
        local steering = input.enabled and input.steering or 0
        if core.turnSignalShouldCancel(turnTracker, state.signal, steering, config) then
            performAction(core, 'signal', 0, state, config, vehicle, now)
        end
    end

    local rawSpeed = getCarSpeed(vehicle)
    local mapped = core.mapInput(input, rawSpeed, config)
    local desired = {}

    if input.enabled then
        desired[vehicleKeys.GOLEFT_GORIGHT] = mapped.steering
        desired[vehicleKeys.ACCELERATE] = mapped.accelerate
        desired[vehicleKeys.BRAKE] = mapped.brake
    end

    local cruiseAccelerate = updateCruise(core, state, input, mapped, info.speed, now, config)
    if cruiseAccelerate then
        desired[vehicleKeys.ACCELERATE] = math.max(desired[vehicleKeys.ACCELERATE] or 0, cruiseAccelerate)
    end

    -- senal perdida y soltando de a poco: se baja direccion, acelerador y freno
    if factor < 1 then
        for keyId, value in pairs(desired) do
            desired[keyId] = core.scaleInput(value, factor)
        end
    end

    for name, backend in pairs(config.BACKENDS) do
        if backend.type == 'key' then
            local keyId = vehicleKeys[backend.key]
            if keyId == nil then
                warnOnce('key:' .. name, 'game.keys.vehicle.' .. tostring(backend.key)
                    .. ' no existe (accion ' .. name .. ')')
            elseif currentValue(name, state, input, mode) ~= 0 then
                desired[keyId] = 255
            end
        end
    end

    reconcile(desired)
    info.active = input.enabled
end

function GameAdapter.applyAction(core, name, value, state, config, input)
    if not core.ACTIONS[name] then
        return nil, 'Unknown action', 400
    end

    local vehicle = currentVehicle()
    if not vehicle then
        return nil, 'Not in a vehicle', 409
    end
    if sampIsChatInputActive() or sampIsDialogActive() then
        return nil, 'Game input is busy', 409
    end

    if name == 'cruise' and value == 1 then
        if not input or input.gear ~= 'D' then
            return nil, 'Cruise control needs gear D', 409
        end
        if getCarSpeed(vehicle) * config.SPEED_TO_KMH < config.CRUISE_MIN_KMH then
            return nil, 'Speed too low for cruise control', 409
        end
    end

    local ok, message, status = performAction(core, name, value, state, config, vehicle, getGameTimer())
    if not ok then
        return nil, message, status
    end
    return true
end

function GameAdapter.snapshot(core, state, input)
    return core.buildSnapshot(state, info, input)
end

return GameAdapter

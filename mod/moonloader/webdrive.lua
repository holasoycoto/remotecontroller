script_name('Analog Web Control')
script_author('OpenAI')
script_version('0.3.0')
script_description('Control vehicular remoto (app Android y pagina web local)')

require 'lib.moonloader'

local socketOk, socketResult = pcall(require, 'socket')
local socket = socketOk and socketResult or nil
local core = nil
local gameAdapter = nil
local httpServer = nil
local config = nil
local pin = nil
local authGuard = nil
local lastInputAt = 0
local vehicleState = nil
local currentInput = {
    enabled = false,
    gear = 'N',
    steering = 0,
    throttle = 0,
    brake = 0,
    horn = false
}

local function chat(message, color)
    sampAddChatMessage('[WebDrive] ' .. message, color or 0xD6EAF8)
end

local function loadModule(moduleName, label)
    local loaded, result = pcall(require, moduleName)
    if not loaded then
        chat('No pude cargar ' .. label .. ': ' .. tostring(result), 0xFF6666)
        return nil
    end
    return result
end

local function loadPage()
    local pagePath = getGameDirectory() .. '\\moonloader\\AnalogControlWeb.html'
    local file, openError = io.open(pagePath, 'rb')
    if not file then
        chat('No pude abrir ' .. pagePath .. ': ' .. tostring(openError), 0xFF6666)
        return nil
    end

    local contents, readError = file:read('*a')
    file:close()
    if not contents then
        chat('No pude leer la pagina: ' .. tostring(readError), 0xFF6666)
        return nil
    end
    return contents
end

local function loadRuntimeModules()
    config = loadModule('lib.webdrive.config', 'lib\\webdrive\\config.lua')
    if not config then return nil end

    core = loadModule(
        'lib.webdrive.control_core',
        'lib\\webdrive\\control_core.lua'
    )
    if not core then return nil end

    gameAdapter = loadModule(
        'lib.webdrive.game_adapter',
        'lib\\webdrive\\game_adapter.lua'
    )
    if not gameAdapter then return nil end

    local httpModule = loadModule(
        'lib.webdrive.http_server',
        'lib\\webdrive\\http_server.lua'
    )
    if not httpModule then return nil end

    local valid, configError = core.validateConfig(config)
    if not valid then
        chat('Configuracion invalida: ' .. tostring(configError), 0xFF6666)
        return nil
    end
    return httpModule
end

-- Truco para conocer la IP local sin enviar nada: "conectar" un socket UDP
-- solo elige la interfaz de salida.
local function localIp()
    local ok, ip = pcall(function()
        local udp = socket.udp()
        udp:setpeername('192.0.2.1', 80)
        local address = udp:getsockname()
        udp:close()
        return address
    end)
    if ok and ip and ip ~= '0.0.0.0' then
        return ip
    end
    return nil
end

local function snapshotBody()
    return core.encodeState(gameAdapter.snapshot(core, vehicleState, currentInput))
end

local function createHttpServer(httpModule, pageContents)
    local handlers = {}

    -- POST /input: mandos analogicos (latido ~10-20 Hz). Responde el estado.
    function handlers.input(body, headers)
        local now = getGameTimer()
        if not core.authAllowed(authGuard, now, config) then
            return core.statusLine(429), 'Too many failed attempts'
        end

        local input, inputError, status = core.parseInput(body, pin, headers)
        if not input then
            if status == 403 then core.authFailed(authGuard, now) end
            return core.statusLine(status), inputError
        end

        currentInput = input
        lastInputAt = getGameTimer()
        return core.statusLine(200), snapshotBody()
    end

    -- POST /action: acciones discretas (motor, luces, balizas...). Responde el estado.
    function handlers.action(body, headers)
        local now = getGameTimer()
        if not core.authAllowed(authGuard, now, config) then
            return core.statusLine(429), 'Too many failed attempts'
        end

        local action, actionError, status = core.parseAction(body, pin, headers)
        if not action then
            if status == 403 then core.authFailed(authGuard, now) end
            return core.statusLine(status), actionError
        end

        local ok, message, code = gameAdapter.applyAction(
            core, action.name, action.value, vehicleState, config, currentInput
        )
        if not ok then
            return core.statusLine(code), message
        end
        return core.statusLine(200), snapshotBody()
    end

    local errorReported = false
    local function onServerError(message)
        if errorReported then return end
        errorReported = true
        chat(message, 0xFF6666)
    end

    local server, serverError = httpModule.new(
        socket,
        config,
        pageContents,
        handlers,
        onServerError
    )
    if not server then
        chat('No pude iniciar el servidor en el puerto '
            .. config.PORT .. ': ' .. tostring(serverError), 0xFF6666)
        return nil
    end
    return server
end

function main()
    while not isSampAvailable() do wait(100) end

    if not socket then
        chat('Falta LuaSocket (require "socket"); no se inicio el servidor.', 0xFF6666)
        return
    end

    local httpModule = loadRuntimeModules()
    if not httpModule then return end

    local pageContents = loadPage()
    if not pageContents then return end

    gameAdapter.setWarn(function(message) chat(message, 0xFFCC66) end)
    vehicleState = core.newState()

    math.randomseed(os.time() + math.floor(os.clock() * 1000))
    pin = string.format('%0' .. config.PIN_DIGITS .. 'd', math.random(0, math.floor(10 ^ config.PIN_DIGITS) - 1))
    authGuard = core.newAuthGuard()
    httpServer = createHttpServer(httpModule, pageContents)
    if not httpServer then return end

    local ip = localIp() or '<IP-de-esta-PC>'
    chat('Servidor listo en puerto ' .. config.PORT .. '. Misma Wi-Fi; solo red local.')
    chat('App: IP ' .. ip .. ' | puerto ' .. config.PORT .. ' | PIN: ' .. pin, 0x99CCFF)
    chat('Pagina web: http://' .. ip .. ':' .. config.PORT, 0x99CCFF)

    while true do
        wait(0)
        httpServer:update()
        gameAdapter.update(core, currentInput, lastInputAt, config, vehicleState)
    end
end

function onExitScript()
    if gameAdapter then
        gameAdapter.release()
    end
    if httpServer then
        httpServer:close()
        httpServer = nil
    end
end

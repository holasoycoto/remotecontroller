-- Simula la API de MoonLoader / SA:MP lo justo para ejecutar webdrive.lua fuera
-- del juego. El estado "del juego" se controla escribiendo $MOCK_DIR/control.txt
-- (lineas clave=valor) y lo que el mod hace se vuelca en $MOCK_DIR/*.txt|log.
local socket = require 'socket'

local dir = assert(os.getenv('MOCK_DIR'), 'falta MOCK_DIR')
local gameDir = assert(os.getenv('MOCK_GAME_DIR'), 'falta MOCK_GAME_DIR')

local realOpen = io.open
io.open = function(path, mode)
    return realOpen((path:gsub('\\', '/')), mode)
end

local keyIds = { GOLEFT_GORIGHT = 1, ACCELERATE = 2, BRAKE = 3, HANDBRAKE = 4, HORN = 5 }
local keyNames = {}
for name, id in pairs(keyIds) do keyNames[id] = name end
package.preload['game.keys'] = function() return { vehicle = keyIds } end
package.preload['lib.moonloader'] = function() return {} end

local control = {}
local lastControlRead = 0
local function readControl()
    local now = socket.gettime()
    if now - lastControlRead < 0.02 then return end
    lastControlRead = now
    local file = realOpen(dir .. '/control.txt', 'r')
    if not file then return end
    local fresh = {}
    local count = 0
    for line in file:lines() do
        local key, value = line:match('^(%w+)=(.*)$')
        if key then
            fresh[key] = value
            count = count + 1
        end
    end
    file:close()
    -- una lectura vacia (archivo recien truncado) no cuenta: se conserva lo anterior
    if count > 0 then control = fresh end
end

local function append(name, line)
    local file = realOpen(dir .. '/' .. name, 'a')
    file:write(line, '\n')
    file:close()
end

local keyState = {}
local function dumpKeys()
    -- escritura atomica (archivo temporal + rename): el test lo lee en cualquier momento
    local temp = dir .. '/keys.tmp'
    local file = realOpen(temp, 'w')
    for id, name in pairs(keyNames) do
        file:write(name, '=', tostring(keyState[id] or 0), '\n')
    end
    file:close()
    os.rename(temp, dir .. '/keys.txt')
end

local engineOn = true

PLAYER_PED = 1
function isSampAvailable() return true end
function wait() socket.sleep(0.004) end
function getGameDirectory() return gameDir end
function getGameTimer() return math.floor(socket.gettime() * 1000) % 4294967296 end

function isCharInAnyCar() readControl(); return control.inCar == '1' end
function storeCarCharIsInNoSave() return tonumber(control.vehicle or '100') end
function getCarSpeed() return tonumber(control.speed or '0') end
function sampIsChatInputActive() return control.chat == '1' end
function sampIsDialogActive() return false end

function setGameKeyState(id, value)
    if keyState[id] ~= value then
        keyState[id] = value
        dumpKeys()
    end
end

-- El "servidor" alterna el motor con /engine (con retardo, como en la vida real).
local toggles = {}
function sampSendChat(text)
    append('chat_sent.log', text)
    if text == '/engine' then
        toggles[#toggles + 1] = { at = socket.gettime() + 0.3 }
    end
end
function sampAddChatMessage(text) append('chat_messages.log', text) end

local forcedEngine = nil
function isCarEngineOn()
    local now = socket.gettime()
    for i = #toggles, 1, -1 do
        if now >= toggles[i].at then
            engineOn = not engineOn
            table.remove(toggles, i)
        end
    end
    -- el test puede "prender el motor a mano" con setengine=0/1 (se aplica una sola vez por cambio)
    if control.setengine ~= nil and control.setengine ~= forcedEngine then
        forcedEngine = control.setengine
        engineOn = (control.setengine == '1')
    end
    return engineOn
end
function switchCarEngine(_, on)
    engineOn = on and true or false
    append('natives.log', 'switchCarEngine ' .. tostring(engineOn))
end
function forceCarLights(_, mode) append('natives.log', 'forceCarLights ' .. tostring(mode)) end
function openCarDoor(_, door) append('natives.log', 'openCarDoor ' .. tostring(door)) end
function closeAllCarDoors() append('natives.log', 'closeAllCarDoors') end
function getCarCurrentGear() return tonumber(control.gearnum or '0') end
function getMaximumNumberOfPassengers() return 3 end
function isCarPassengerSeatFree(_, seat) return seat >= tonumber(control.pax or '0') end

dumpKeys()

-- metadatos que MoonLoader define antes de cargar el script
function script_name() end
function script_author() end
function script_version() end
function script_description() end

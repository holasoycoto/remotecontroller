-- Ejecuta el webdrive.lua real con la API simulada. Uso (desde mod/):
--   MOCK_DIR=/tmp/wd MOCK_GAME_DIR=$PWD lua5.1 tests/run_server.lua
package.path = 'moonloader/?.lua;tests/?.lua;' .. package.path
require 'mock_game'
dofile('moonloader/webdrive.lua')
main()

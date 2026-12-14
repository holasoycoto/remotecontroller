#!/usr/bin/env python3
"""Prueba de integracion: arranca el webdrive.lua real con la API del juego
simulada (mock_game.lua) y le habla por HTTP igual que lo hace la app.

Uso (desde mod/):  python3 tests/integration_test.py
Requiere lua5.1 y lua-socket.
"""
import http.client
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time

MOD = os.path.abspath(os.path.join(os.path.dirname(__file__), '..'))
WORK = tempfile.mkdtemp(prefix='webdrive_')
PORT = 8765
failures = 0


def check(name, condition, detail=''):
    global failures
    if condition:
        print('ok   ' + name)
    else:
        failures += 1
        print('FAIL ' + name + (' -> ' + str(detail) if detail else ''))


def set_control(**values):
    # Escritura atomica: el mock lee este archivo en cualquier momento y no debe
    # ver nunca uno vacio o a medio escribir (eso parece "el jugador se bajo del auto").
    tmp = os.path.join(WORK, 'control.tmp')
    with open(tmp, 'w') as f:
        for key, value in values.items():
            f.write('%s=%s\n' % (key, value))
    os.replace(tmp, os.path.join(WORK, 'control.txt'))


def read_lines(name):
    path = os.path.join(WORK, name)
    if not os.path.exists(path):
        return []
    with open(path) as f:
        return [l.strip() for l in f if l.strip()]


def keys():
    for _ in range(20):   # por si justo se esta reemplazando el archivo
        lines = read_lines('keys.txt')
        if lines:
            return dict(l.split('=') for l in lines)
        time.sleep(0.01)
    raise RuntimeError('keys.txt vacio')


def request(method, path, body='', headers=None):
    conn = http.client.HTTPConnection('127.0.0.1', PORT, timeout=2)
    conn.request(method, path, body=body, headers=headers or {})
    response = conn.getresponse()
    text = response.read().decode()
    conn.close()
    return response.status, text


def sent_chat():
    return read_lines('chat_sent.log')


def parse_state(text):
    return dict(pair.split('=') for pair in text.split('&'))


pin = None


def send_input(**overrides):
    fields = dict(pin=pin, enabled=0, gear='N', steering=0, throttle=0, brake=0, horn=0)
    fields.update(overrides)
    return request('POST', '/input', '&'.join('%s=%s' % kv for kv in fields.items()))


def send_action(name, value, **overrides):
    fields = dict(pin=pin, name=name, value=value)
    fields.update(overrides)
    return request('POST', '/action', '&'.join('%s=%s' % kv for kv in fields.items()))


def hold(seconds, **input_fields):
    """Manda el latido durante unos segundos (como la app)."""
    end = time.time() + seconds
    result = None
    while time.time() < end:
        result = send_input(**input_fields)
        time.sleep(0.05)
    return result


set_control(inCar=1, speed=0, pax=2, vehicle=100)
env = dict(os.environ, MOCK_DIR=WORK, MOCK_GAME_DIR=MOD)
server = subprocess.Popen(['lua5.1', 'tests/run_server.lua'], cwd=MOD, env=env,
                          stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
try:
    for _ in range(100):
        for line in read_lines('chat_messages.log'):
            match = re.search(r'PIN: (\d+)', line)
            if match:
                pin = match.group(1)
        if pin:
            break
        time.sleep(0.05)
    check('el servidor arranca y muestra el PIN', pin is not None)
    check('el PIN tiene 4 digitos', pin is not None and len(pin) == 4, pin)
    if pin is None:
        print(server.stdout.read().decode())
        sys.exit(1)

    # --- HTTP basico -------------------------------------------------------
    status, body = request('GET', '/')
    check('GET / sirve la pagina web', status == 200 and '<html' in body)
    status, _ = request('GET', '/nada')
    check('ruta desconocida -> 404', status == 404)
    status, _ = request('POST', '/input', 'pin=00000000&enabled=0&gear=N&steering=0&throttle=0&brake=0')
    check('PIN incorrecto -> 403', status == 403)
    status, _ = send_input(steering=500)
    check('valor fuera de rango -> 400', status == 400)
    status, _ = request('POST', '/input', 'pin=%s&enabled=0&gear=N&steering=0&throttle=0&brake=0' % pin,
                        {'Origin': 'http://evil.example'})
    check('Origin ajeno -> 403', status == 403)

    # --- compatibilidad con la pagina web vieja (sin campo horn) -----------
    status, body = request('POST', '/input',
                           'pin=%s&enabled=0&gear=N&steering=0&throttle=0&brake=0' % pin)
    check('cliente viejo (sin horn) -> 200', status == 200 and body.startswith('v=2&'), body)

    # --- estado ------------------------------------------------------------
    status, body = send_input()
    state = parse_state(body)
    check('/input responde estado v2', status == 200 and state['v'] == '2' and state['inCar'] == '1', body)
    check('pasajeros', state['pax'] == '2' and state['paxMax'] == '3', body)
    set_control(inCar=1, speed=10, pax=2, vehicle=100)
    time.sleep(0.1)
    state = parse_state(send_input()[1])
    check('velocidad en km/h (10 * 3.6)', state['speed'] == '36', state['speed'])

    # --- mandos analogicos -------------------------------------------------
    hold(0.3, enabled=1, gear='D', steering=-40, throttle=50, brake=0)
    k = keys()
    check('steering/accelerate mapeados', k['GOLEFT_GORIGHT'] == '-51' and k['ACCELERATE'] == '128' and k['BRAKE'] == '0', k)
    hold(0.3, enabled=1, gear='D', steering=0, throttle=0, brake=50)
    check('freno en D con auto en movimiento', keys()['BRAKE'] == '60', keys())
    hold(0.3, enabled=1, gear='D', horn=1)
    check('bocina sostiene la tecla', keys()['HORN'] == '255', keys())
    hold(0.3, enabled=0, gear='D', horn=0)
    k = keys()
    check('soltar libera todo', k['HORN'] == '0' and k['ACCELERATE'] == '0' and k['GOLEFT_GORIGHT'] == '0', k)
    # --- perdida de senal: mantener la ultima entrada y soltar de a poco ----------
    hold(0.2, enabled=1, gear='D', steering=100, throttle=100, horn=1)
    time.sleep(1.0)   # edad ~1.0 s: pasado el limite (0.5 s) pero dentro del mantenimiento (hasta 2.0 s)
    k = keys()
    check('sin senal: se mantiene el acelerador', k['ACCELERATE'] == '255', k)
    check('sin senal: se mantiene la direccion', k['GOLEFT_GORIGHT'] == '128', k)
    check('sin senal: la bocina NO queda trabada', k['HORN'] == '0', k)
    time.sleep(1.45)  # edad ~2.5 s: a mitad de la rampa (2.0 s a 3.0 s)
    value = int(keys()['ACCELERATE'])
    check('sin senal: se suelta de forma gradual', 10 < value < 245, value)
    time.sleep(1.2)   # edad ~3.7 s
    k = keys()
    check('sin senal: pasada la rampa se sueltan los mandos', k['ACCELERATE'] == '0' and k['GOLEFT_GORIGHT'] == '0', k)
    hold(0.2, enabled=1, gear='D', steering=-100, throttle=50)
    check('al volver la senal se retoman los mandos', keys()['ACCELERATE'] == '128' and keys()['GOLEFT_GORIGHT'] == '-128', keys())
    hold(0.1, enabled=0)

    # --- acciones ----------------------------------------------------------
    # --- motor y bloqueo: los maneja el servidor con /engine y /lock ------------------
    status, body = send_action('engine', 0)          # el mock arranca con el motor encendido
    check('engine=0: se muestra de inmediato', status == 200 and parse_state(body)['engine'] == '0', body)
    check('engine=0: manda "/engine" una vez', sent_chat().count('/engine') == 1, sent_chat())
    status, body = send_action('engine', 0)          # doble toque antes de que el juego confirme
    check('doble toque: NO manda "/engine" otra vez', sent_chat().count('/engine') == 1, sent_chat())
    check('doble toque: sigue mostrando apagado', parse_state(body)['engine'] == '0', body)
    time.sleep(0.8)                                  # el "servidor" ya apago el motor
    state = parse_state(send_input()[1])
    check('el estado real del motor llega a la app (apagado)', state['engine'] == '0', state)
    check('el motor sigue apagado, no se revirtio', sent_chat().count('/engine') == 1, sent_chat())
    status, body = send_action('engine', 1)
    check('engine=1: manda "/engine" otra vez', status == 200 and sent_chat().count('/engine') == 2, sent_chat())
    time.sleep(0.8)
    state = parse_state(send_input()[1])
    check('el estado real del motor llega a la app (encendido)', state['engine'] == '1', state)
    send_action('engine', 1)
    check('pedir lo que ya esta no manda comando', sent_chat().count('/engine') == 2, sent_chat())
    set_control(inCar=1, speed=10, pax=2, vehicle=100, setengine=0)   # alguien lo apaga a mano en el juego
    time.sleep(0.2)
    state = parse_state(send_input()[1])
    check('un cambio hecho a mano en el juego se refleja en la app', state['engine'] == '0', state)
    set_control(inCar=1, speed=10, pax=2, vehicle=100, setengine=1)
    time.sleep(0.2)
    check('...y al reves', parse_state(send_input()[1])['engine'] == '1')
    set_control(inCar=1, speed=10, pax=2, vehicle=100, setengine=1)

    status, body = send_action('lock', 1)
    check('lock=1 aceptado', status == 200 and parse_state(body)['lock'] == '1', body)
    check('lock=1: manda "/lock"', sent_chat().count('/lock') == 1, sent_chat())
    send_action('lock', 1)
    check('lock=1 repetido no manda otro "/lock"', sent_chat().count('/lock') == 1, sent_chat())
    status, body = send_action('lock', 0)
    check('lock=0: manda "/lock" para desbloquear', parse_state(body)['lock'] == '0' and sent_chat().count('/lock') == 2, sent_chat())
    send_action('lock', 1)

    status, body = send_action('lights', 2)
    check('lights=2 -> forceCarLights(2)', status == 200 and parse_state(body)['lights'] == '2'
          and 'forceCarLights 2' in read_lines('natives.log'), body)
    send_action('lights', 0)
    check('lights=0 -> forceCarLights(1)', 'forceCarLights 1' in read_lines('natives.log'))
    status, body = send_action('lights', 3)
    check('lights=3 reportado', parse_state(body)['lights'] == '3')

    send_action('signal', 1)
    status, body = send_action('hazards', 1)
    state = parse_state(body)
    check('balizas apagan el giro', state['hazards'] == '1' and state['signal'] == '0', body)
    status, body = send_action('signal', 2)
    state = parse_state(body)
    check('giro apaga las balizas', state['hazards'] == '0' and state['signal'] == '2', body)

    check('accion desconocida -> 400', send_action('nitro', 1)[0] == 400)
    check('valor invalido -> 400', send_action('lights', 9)[0] == 400)
    check('accion con PIN incorrecto -> 403', send_action('engine', 1, pin='00000000')[0] == 403)

    status, body = send_action('handbrake', 1)
    check('handbrake aceptado', status == 200 and parse_state(body)['handbrake'] == '1')
    hold(0.3, enabled=0)
    check('freno de mano sostiene la tecla', keys()['HANDBRAKE'] == '255', keys())
    send_action('handbrake', 0)
    hold(0.3, enabled=0)
    check('freno de mano se suelta', keys()['HANDBRAKE'] == '0', keys())

    # --- escribir en el chat: se sueltan los mandos -------------------------
    set_control(inCar=1, speed=10, pax=2, vehicle=100, chat=1)
    hold(0.3, enabled=1, gear='D', throttle=100)
    check('chat abierto suelta los mandos', keys()['ACCELERATE'] == '0', keys())
    set_control(inCar=1, speed=10, pax=2, vehicle=100, chat=0)
    time.sleep(0.15)
    status, body = send_action('belt', 1)
    check('accion normal despues del chat', status == 200)

    # --- crucero -----------------------------------------------------------
    set_control(inCar=1, speed=20, pax=2, vehicle=100)  # 72 km/h
    time.sleep(0.1)
    hold(0.1, enabled=0, gear='N')
    status, body = send_action('cruise', 1)
    check('crucero exige marcha D', status == 409, body)
    hold(0.1, enabled=0, gear='D')
    status, body = send_action('cruise', 1)
    state = parse_state(body)
    check('crucero se activa', status == 200 and state['cruise'] == '1', body)
    set_control(inCar=1, speed=15, pax=2, vehicle=100)  # 54 km/h < objetivo
    status, body = hold(0.4, enabled=0, gear='D')
    state = parse_state(body)
    check('crucero fija el objetivo', state['cruiseSpeed'] == '72', body)
    check('crucero acelera si va mas lento', int(keys()['ACCELERATE']) >= 150, keys())
    status, body = hold(0.2, enabled=1, gear='D', brake=20)
    check('tocar el freno cancela el crucero', parse_state(body)['cruise'] == '0', body)

    set_control(inCar=1, speed=2, pax=2, vehicle=100)  # 7 km/h
    time.sleep(0.1)
    hold(0.1, enabled=0, gear='D')
    status, _ = send_action('cruise', 1)
    check('crucero rechaza velocidad baja', status == 409)

    # --- cambio de vehiculo / bajarse -----------------------------------------
    send_action('hazards', 1)
    set_control(inCar=1, speed=10, pax=2, vehicle=200)
    time.sleep(0.15)
    state = parse_state(send_input()[1])
    check('al cambiar de vehiculo se reinicia el estado', state['hazards'] == '0' and state['lock'] == '0', state)
    set_control(inCar=0, speed=0, pax=0, vehicle=200)
    time.sleep(0.15)
    state = parse_state(send_input()[1])
    check('fuera del vehiculo: inCar=0', state['inCar'] == '0', state)
    status, body = send_action('engine', 0)
    check('accion fuera del vehiculo -> 409', status == 409, body)

    # --- roleo: mensajes de susurro ---------------------------------------------
    def wait_for_chat(text, timeout=2.0, times=1):
        """Espera hasta que `text` haya salido al menos `times` veces."""
        end = time.time() + timeout
        while time.time() < end:
            if sent_chat().count(text) >= times:
                return True
            time.sleep(0.02)
        return False

    open(os.path.join(WORK, 'chat_sent.log'), 'w').close()
    open(os.path.join(WORK, 'natives.log'), 'w').close()
    set_control(inCar=1, speed=0, pax=0, vehicle=400, gearnum=3)
    time.sleep(1.0)  # deja pasar el anti-flood de lo anterior
    state = parse_state(send_input()[1])
    check('gearNum viene de getCarCurrentGear', state['gearNum'] == '3', state)

    t0 = time.time()
    status, body = send_action('belt', 1)
    check('cinturon: accion aceptada', status == 200 and parse_state(body)['belt'] == '1', body)
    check('cinturon: susurra "~Driving belt: on"', wait_for_chat('~Driving belt: on'), sent_chat())
    send_action('belt', 0)
    check('cinturon off: susurra "~Driving belt: off"', wait_for_chat('~Driving belt: off', 2.5), sent_chat())
    gap = time.time() - t0
    check('anti-flood: los dos mensajes salen separados >= 0.75 s', gap >= 0.75, gap)

    send_action('hazards', 1)
    send_action('hazards', 0)
    time.sleep(1.3)
    check('baliza prendida y apagada antes de enviar: no se dice nada',
          not any('Hazard' in line for line in sent_chat()), sent_chat())

    send_action('signal', 2)
    check('giro derecho: "~Turn signal: right"', wait_for_chat('~Turn signal: right', 2.0), sent_chat())
    time.sleep(0.9)
    send_action('hazards', 1)
    check('baliza: "~Hazard lights: on"', wait_for_chat('~Hazard lights: on', 2.0), sent_chat())
    check('baliza apaga el giro y lo anuncia', wait_for_chat('~Turn signal: off', 2.5), sent_chat())
    time.sleep(0.9)

    send_action('lights', 2)
    check('luces: nativo forceCarLights(2)', 'forceCarLights 2' in read_lines('natives.log'))
    check('luces: susurra "~Lights: low beam"', wait_for_chat('~Lights: low beam', 2.0), sent_chat())
    time.sleep(0.9)
    send_action('door', 1)
    check('puerta: nativo openCarDoor(3)', 'openCarDoor 3' in read_lines('natives.log'), read_lines('natives.log'))
    check('puerta: susurra "~Door: open"', wait_for_chat('~Door: open', 2.0), sent_chat())
    time.sleep(0.9)
    send_action('door', 0)
    check('puerta: nativo closeAllCarDoors', 'closeAllCarDoors' in read_lines('natives.log'))
    check('puerta: susurra "~Door: closed"', wait_for_chat('~Door: closed', 2.0), sent_chat())

    # lo pendiente se descarta al cambiar de vehiculo
    time.sleep(0.9)
    before = len(sent_chat())
    send_action('wipers', 1)   # sale enseguida
    wait_for_chat('~Wipers: on')
    send_action('highbeam', 1)  # queda esperando por el anti-flood
    set_control(inCar=1, speed=0, pax=0, vehicle=401, gearnum=0)
    time.sleep(1.3)
    check('al cambiar de vehiculo no sale lo pendiente', '~High beam: on' not in sent_chat(), sent_chat())

    # con el chat abierto no se susurra: el mensaje queda en cola hasta poder enviarlo
    time.sleep(0.9)
    send_action('wipers', 1)
    wait_for_chat('~Wipers: on', times=2)
    send_action('belt', 1)                      # queda esperando por el anti-flood...
    set_control(inCar=1, speed=0, pax=0, vehicle=401, chat=1)   # ...y se abre el chat
    time.sleep(1.3)
    check('chat abierto: el susurro espera', sent_chat().count('~Driving belt: on') == 1, sent_chat())
    set_control(inCar=1, speed=0, pax=0, vehicle=401, chat=0)
    check('al cerrar el chat se envia lo pendiente',
          wait_for_chat('~Driving belt: on', 1.5, times=2) and sent_chat().count('~Driving belt: on') == 2, sent_chat())

    # --- luces de giro que se apagan solas ------------------------------------------
    time.sleep(0.9)
    set_control(inCar=1, speed=0, pax=0, vehicle=402)
    time.sleep(0.3)
    send_action('signal', 1)
    check('giro izquierdo: "~Turn signal: left"', wait_for_chat('~Turn signal: left', 2.0), sent_chat())
    state = parse_state(hold(0.3, enabled=1, gear='D', steering=-15)[1])
    check('un giro chico del volante no la apaga', state['signal'] == '1', state)
    hold(0.3, enabled=1, gear='D', steering=-60)
    state = parse_state(hold(0.2, enabled=1, gear='D', steering=-40)[1])
    check('girando hacia el lado de la luz sigue encendida', state['signal'] == '1', state)
    state = parse_state(hold(0.3, enabled=1, gear='D', steering=0)[1])
    check('al volver el volante al centro se apaga sola', state['signal'] == '0', state)
    check('...y lo "rolea": "~Turn signal: off"', wait_for_chat('~Turn signal: off', 2.5), sent_chat())

    time.sleep(0.9)
    send_action('signal', 2)
    wait_for_chat('~Turn signal: right', 2.0)
    hold(0.3, enabled=1, gear='D', steering=-70)    # girar al lado contrario no cuenta
    state = parse_state(hold(0.3, enabled=1, gear='D', steering=0)[1])
    check('girar al lado contrario no la apaga', state['signal'] == '2', state)
    hold(0.3, enabled=1, gear='D', steering=55)
    state = parse_state(hold(0.3, enabled=1, gear='D', steering=0)[1])
    check('derecha: gira a la derecha y vuelve, se apaga', state['signal'] == '0', state)
    hold(0.1, enabled=0)

    # --- latencia ----------------------------------------------------------
    set_control(inCar=1, speed=0, pax=0, vehicle=300)
    time.sleep(0.15)
    samples = []
    for _ in range(40):
        t0 = time.time()
        send_input(enabled=1, gear='D', throttle=10)
        samples.append((time.time() - t0) * 1000)
        time.sleep(0.02)
    avg = sum(samples) / len(samples)
    print('     latencia local /input: promedio %.1f ms, max %.1f ms' % (avg, max(samples)))
    check('latencia local razonable (<30 ms)', avg < 30, avg)
    # --- proteccion contra adivinar el PIN ------------------------------------------------
    time.sleep(10.5)   # que venza cualquier fallo anterior de la ventana (10 s)
    codes = [request('POST', '/input', 'pin=0000%d&enabled=0&gear=N&steering=0&throttle=0&brake=0' % i)[0]
             for i in range(5)]
    check('5 PIN incorrectos seguidos: 403 cada uno', codes == [403] * 5, codes)
    status, _ = send_input()
    check('despues, incluso con el PIN correcto: 429', status == 429, status)
    check('tambien las acciones: 429', send_action('belt', 1)[0] == 429)
    time.sleep(10.6)
    status, _ = send_input()
    check('al pasar la ventana vuelve a funcionar', status == 200, status)
finally:
    server.terminate()
    server.wait()
    shutil.rmtree(WORK, ignore_errors=True)

if failures:
    print('%d prueba(s) fallaron' % failures)
    sys.exit(1)
print('todas las pruebas de integracion pasaron')

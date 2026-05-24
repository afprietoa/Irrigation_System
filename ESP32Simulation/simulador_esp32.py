#!/usr/bin/env python3
"""
Simulador del ESP32 para Sistema de Riego MQTT
================================================
Sustituye al ESP32 real para poder probar la app Android sin hardware.

Publica datos falsos cada 2 segundos en:
    riego/proyecto123/esp32/data       (JSON con sensores y estado)
    riego/proyecto123/esp32/status     (online/offline)
    riego/proyecto123/esp32/bomba      (ON/OFF cuando cambia)

Escucha comandos desde Android en:
    riego/proyecto123/app/comando/bomba    -> "ON" / "OFF"
    riego/proyecto123/app/comando/modo     -> "auto" / "manual"
    riego/proyecto123/app/comando/umbral   -> "45"

Requisitos:
    pip install paho-mqtt
"""

import json
import random
import threading
import time
import signal
import sys

import paho.mqtt.client as mqtt

# ============================================================
# CONFIGURACIÓN
# ============================================================
BROKER = "broker.hivemq.com"
PORT   = 1883
CLIENT_ID = "sim-esp32-riego-proyecto123"

BASE_TOPIC      = "riego/proyecto123"
TOPIC_DATA      = f"{BASE_TOPIC}/esp32/data"
TOPIC_STATUS    = f"{BASE_TOPIC}/esp32/status"
TOPIC_BOMBA_EVT = f"{BASE_TOPIC}/esp32/bomba"
TOPIC_CMD_BOMBA = f"{BASE_TOPIC}/app/comando/bomba"
TOPIC_CMD_MODO  = f"{BASE_TOPIC}/app/comando/modo"
TOPIC_CMD_UMBRAL = f"{BASE_TOPIC}/app/comando/umbral"

PUBLISH_INTERVAL = 2.0  # segundos

# ============================================================
# ESTADO COMPARTIDO
# ============================================================
state = {
    "humedad_suelo": 55.0,
    "temperatura": 24.0,
    "humedad_aire": 70.0,
    "nivel_luz": 60.0,
    "bomba": False,
    "modo": "auto",
    "umbral": 40,
    "comando_bomba_manual": False,  # solo aplica si modo=manual
}
state_lock = threading.Lock()
last_bomba_published = None

# ============================================================
# CALLBACKS
# ============================================================
def on_connect(client, userdata, flags, rc, properties=None):
    if rc == 0:
        print(f"[MQTT] Conectado a {BROKER}:{PORT}")
        # Publicar online con retain
        client.publish(TOPIC_STATUS, "online", qos=1, retain=True)
        # Suscripciones
        client.subscribe([(TOPIC_CMD_BOMBA, 1),
                          (TOPIC_CMD_MODO, 1),
                          (TOPIC_CMD_UMBRAL, 1)])
        print(f"[MQTT] Suscrito a comandos")
    else:
        print(f"[MQTT] Error de conexión rc={rc}")


def on_message(client, userdata, msg):
    payload = msg.payload.decode("utf-8", errors="ignore").strip()
    topic = msg.topic
    print(f"[RX] {topic} = {payload!r}")

    with state_lock:
        if topic == TOPIC_CMD_BOMBA:
            if payload.upper() == "ON":
                state["comando_bomba_manual"] = True
            elif payload.upper() == "OFF":
                state["comando_bomba_manual"] = False
            else:
                print(f"   ↳ payload bomba inválido: {payload!r}")
        elif topic == TOPIC_CMD_MODO:
            if payload.lower() in ("auto", "manual"):
                state["modo"] = payload.lower()
            else:
                print(f"   ↳ payload modo inválido: {payload!r}")
        elif topic == TOPIC_CMD_UMBRAL:
            try:
                u = float(payload)
                if 0 < u <= 100:
                    state["umbral"] = int(u)
                else:
                    print(f"   ↳ umbral fuera de rango: {u}")
            except ValueError:
                print(f"   ↳ umbral no es número: {payload!r}")


def on_disconnect(client, userdata, rc, properties=None, reasonCode=None):
    print(f"[MQTT] Desconectado (rc={rc}). paho-mqtt reintentará automáticamente.")


# ============================================================
# SIMULACIÓN DE SENSORES
# ============================================================
def step_simulacion():
    """Avanza un paso la simulación de los sensores."""
    with state_lock:
        # Humedad suelo: si la bomba está ON, sube; si está OFF, baja lentamente
        if state["bomba"]:
            state["humedad_suelo"] += random.uniform(1.5, 3.0)
        else:
            state["humedad_suelo"] -= random.uniform(0.3, 0.8)
        state["humedad_suelo"] = max(0.0, min(100.0, state["humedad_suelo"]))

        # Temperatura: caminata aleatoria suave alrededor de 24°C
        state["temperatura"] += random.uniform(-0.2, 0.2)
        state["temperatura"] = max(15.0, min(35.0, state["temperatura"]))

        # Humedad aire: caminata aleatoria
        state["humedad_aire"] += random.uniform(-0.5, 0.5)
        state["humedad_aire"] = max(30.0, min(95.0, state["humedad_aire"]))

        # Luz: simula ciclo día/noche aproximado
        t = time.time() % 60  # ciclo de 60 segundos para ver cambios rápido
        state["nivel_luz"] = 50 + 40 * (1 if 10 < t < 50 else 0) + random.uniform(-5, 5)
        state["nivel_luz"] = max(0.0, min(100.0, state["nivel_luz"]))

        # Lógica de la bomba (espejo del ESP32)
        if state["modo"] == "manual":
            state["bomba"] = state["comando_bomba_manual"]
        else:  # auto
            state["bomba"] = state["humedad_suelo"] < state["umbral"]


def build_payload():
    with state_lock:
        return {
            "humedad_suelo": round(state["humedad_suelo"], 1),
            "temperatura":   round(state["temperatura"], 1),
            "humedad_aire":  round(state["humedad_aire"], 1),
            "nivel_luz":     round(state["nivel_luz"], 1),
            "bomba":         state["bomba"],
            "modo":          state["modo"],
            "umbral":        state["umbral"],
        }


# ============================================================
# MAIN LOOP
# ============================================================
def main():
    global last_bomba_published

    # paho-mqtt 2.x usa CallbackAPIVersion explícito
    try:
        client = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2,
                             client_id=CLIENT_ID)
    except AttributeError:
        # paho-mqtt 1.x
        client = mqtt.Client(client_id=CLIENT_ID)

    client.on_connect = on_connect
    client.on_message = on_message
    client.on_disconnect = on_disconnect

    # Last Will Testament
    client.will_set(TOPIC_STATUS, payload="offline", qos=1, retain=True)

    print(f"[MQTT] Conectando a {BROKER}:{PORT}...")
    client.connect(BROKER, PORT, keepalive=30)
    client.loop_start()  # hilo de red en background

    # Salida limpia
    def cleanup(*_):
        print("\n[SIM] Cerrando...")
        client.publish(TOPIC_STATUS, "offline", qos=1, retain=True)
        time.sleep(0.5)
        client.loop_stop()
        client.disconnect()
        sys.exit(0)

    signal.signal(signal.SIGINT, cleanup)
    signal.signal(signal.SIGTERM, cleanup)

    print("[SIM] Iniciando bucle de publicación. Ctrl+C para salir.")
    while True:
        step_simulacion()
        payload = build_payload()

        msg = json.dumps(payload)
        client.publish(TOPIC_DATA, msg, qos=0, retain=True)
        print(f"[TX] {TOPIC_DATA} -> {msg}")

        # Publicar evento de bomba si cambió
        if last_bomba_published != payload["bomba"]:
            last_bomba_published = payload["bomba"]
            evt = "ON" if payload["bomba"] else "OFF"
            client.publish(TOPIC_BOMBA_EVT, evt, qos=1, retain=True)
            print(f"[TX] {TOPIC_BOMBA_EVT} -> {evt}")

        time.sleep(PUBLISH_INTERVAL)


if __name__ == "__main__":
    main()

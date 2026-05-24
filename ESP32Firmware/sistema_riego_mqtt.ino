/*****************************************************************************
 * Sistema de Riego Inteligente - ESP32 + MQTT
 * 
 * Arquitectura: FreeRTOS (tareas + colas + mutex) + WiFi + MQTT
 * Comunicación: 100% MQTT (sin Firebase)
 * 
 * Tópicos:
 *   Publica (ESP32 -> mundo):
 *     riego/proyecto123/esp32/data    -> JSON con todas las lecturas
 *     riego/proyecto123/esp32/status  -> "online" / "offline" (LWT)
 *     riego/proyecto123/esp32/bomba   -> "ON" / "OFF" eventos
 *   Suscribe (mundo -> ESP32):
 *     riego/proyecto123/app/comando/bomba    -> "ON" / "OFF"
 *     riego/proyecto123/app/comando/modo     -> "auto" / "manual"
 *     riego/proyecto123/app/comando/umbral   -> número (ej. "45")
 *****************************************************************************/

#include <Arduino.h>
#include <WiFi.h>
#include <PubSubClient.h>
#include <ArduinoJson.h>
#include "DHT.h"
#include <Wire.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#include <ESP32Servo.h>
#include "DFRobotDFPlayerMini.h"
#include <Adafruit_NeoPixel.h>

// ============================================================
// CONFIGURACIÓN DE RED - EDITA ESTOS VALORES
// ============================================================
const char* WIFI_SSID     = "TU_SSID";
const char* WIFI_PASSWORD = "TU_PASSWORD";

// Broker MQTT público (HiveMQ) - cámbialo por el tuyo si tienes uno
const char* MQTT_BROKER   = "broker.hivemq.com";
const uint16_t MQTT_PORT  = 1883;
const char* MQTT_USER     = "";          // vacío si no requiere auth
const char* MQTT_PASS     = "";
const char* MQTT_CLIENT_ID = "esp32-riego-proyecto123";

// ============================================================
// TÓPICOS
// ============================================================
#define BASE_TOPIC          "riego/proyecto123"
#define TOPIC_DATA          BASE_TOPIC "/esp32/data"
#define TOPIC_STATUS        BASE_TOPIC "/esp32/status"
#define TOPIC_BOMBA_EVT     BASE_TOPIC "/esp32/bomba"
#define TOPIC_CMD_BOMBA     BASE_TOPIC "/app/comando/bomba"
#define TOPIC_CMD_MODO      BASE_TOPIC "/app/comando/modo"
#define TOPIC_CMD_UMBRAL    BASE_TOPIC "/app/comando/umbral"

// ============================================================
// DEFINICIONES HARDWARE
// ============================================================
#define DHTTYPE DHT11
#define ANCHO 128
#define ALTO 64
#define OLED_RESET -1
#define NUM_LEDS 8

#define HUMEDAD_SUELO_PIN 33
#define TEMPERATURA_Y_HUMEDAD_PIN 32
#define FOTO_SENSOR_PIN 25
#define BOMBA_PIN 15
#define NEO_PIN 5
#define SERVO_PIN 13

#define BUFFER_SIZE 10
#define MINIMO_HUMEDAD_DEFAULT 40

#define FPSerial Serial1

// ============================================================
// ESTRUCTURAS Y ESTADOS
// ============================================================
typedef struct {
  float humedadSuelo;
  float temperatura;
  float humedadAire;
  float nivelLuz;
} condicionesPlanta;

typedef enum : uint8_t { FELIZ, TRISTE } servoEstados;
typedef enum : uint8_t { FELIZ2, ABURRIDA, TRISTE2, ENOJADA } oledRenders;
typedef enum : uint8_t { PRENDIDA, APAGADA } bombaEstados;
typedef enum : uint8_t { TEMPERATURA, FOTOSENSIBILIDAD, SUELO, AIRE } bufferUsed;

// Estado global de modo y umbral (controlado por MQTT)
typedef enum : uint8_t { MODO_AUTO, MODO_MANUAL } modoOperacion;

// ============================================================
// VARIABLES GLOBALES
// ============================================================
// Buffers circulares para promedios
float bufferTempe[BUFFER_SIZE];  int indiceTempe = 0;  int cuentaTempe = 0;
float bufferFoto[BUFFER_SIZE];   int indiceFoto  = 0;  int cuentaFoto  = 0;
float bufferSuelo[BUFFER_SIZE];  int indiceSuelo = 0;  int cuentaSuelo = 0;
float bufferAire[BUFFER_SIZE];   int indiceAire  = 0;  int cuentaAire  = 0;

volatile condicionesPlanta cp;

// Estado controlado por MQTT (protegido por mutex)
volatile modoOperacion modoActual = MODO_AUTO;
volatile float umbralHumedad = MINIMO_HUMEDAD_DEFAULT;
volatile bool comandoBombaManual = false; // solo aplica si modo == MANUAL

// ============================================================
// MUTEX Y COLAS
// ============================================================
SemaphoreHandle_t xmutexSuelo;
SemaphoreHandle_t xmutexHumyTemp;
SemaphoreHandle_t xmutexFotosensibilidad;
SemaphoreHandle_t xmutexConfig;      // NUEVO: protege modo/umbral/comandoBomba
SemaphoreHandle_t xmutexMqtt;        // NUEVO: serializa accesos a PubSubClient

QueueHandle_t xqueueOled;
QueueHandle_t xqueueServo;
QueueHandle_t xqueueBomba;

// ============================================================
// OBJETOS DE HARDWARE
// ============================================================
Adafruit_SSD1306 display(ANCHO, ALTO, &Wire, OLED_RESET);
DHT dht(TEMPERATURA_Y_HUMEDAD_PIN, DHTTYPE);
Servo miServo;
DFRobotDFPlayerMini myDFPlayer;
Adafruit_NeoPixel tira(NUM_LEDS, NEO_PIN, NEO_GRB + NEO_KHZ800);

WiFiClient wifiClient;
PubSubClient mqtt(wifiClient);

// ============================================================
// BITMAPS OLED (acortados aquí por espacio - usa los tuyos)
// ============================================================
extern const unsigned char epd_bitmap_gafas[] PROGMEM;
extern const unsigned char epd_bitmap_crying_eyes[] PROGMEM;

// ============================================================
// PROTOTIPOS
// ============================================================
void procesadorTask(void *pvParameters);
void bombaTask(void *pvParameters);
void sueloTask(void *pvParameters);
void fotoSenTask(void *pvParameters);
void humYtempTask(void *pvParameters);
void dashBoardTask(void *pvParameters);   // ahora publica por MQTT
void servoTask(void *pvParameters);
void oledTask(void *pvParameters);
void mqttTask(void *pvParameters);        // NUEVA: mantiene conexión MQTT
void wifiTask(void *pvParameters);        // NUEVA: monitorea WiFi

void agregarBuffer(bufferUsed buffer, float nuevo);
float leerPromedioMuestras(bufferUsed buffer);
void moverServoSuave(Servo &servo, int desde, int hasta, int velocidad);
void verde();
void azul();

void conectarWiFi();
void conectarMQTT();
void mqttCallback(char* topic, byte* payload, unsigned int length);

// ============================================================
// SETUP
// ============================================================
void setup() {
  Serial.begin(115200);
  Serial.println("\n=== Sistema de Riego MQTT ===");

  pinMode(BOMBA_PIN, OUTPUT);
  digitalWrite(BOMBA_PIN, LOW);

  // Mutex
  xmutexSuelo            = xSemaphoreCreateMutex();
  xmutexHumyTemp         = xSemaphoreCreateMutex();
  xmutexFotosensibilidad = xSemaphoreCreateMutex();
  xmutexConfig           = xSemaphoreCreateMutex();
  xmutexMqtt             = xSemaphoreCreateMutex();

  // Colas
  xqueueOled  = xQueueCreate(1, sizeof(oledRenders));
  xqueueServo = xQueueCreate(1, sizeof(servoEstados));
  xqueueBomba = xQueueCreate(1, sizeof(bombaEstados));

  // Hardware
  dht.begin();
  display.begin(SSD1306_SWITCHCAPVCC, 0x3C);
  display.clearDisplay();

  ESP32PWM::allocateTimer(0);
  miServo.setPeriodHertz(50);
  miServo.attach(SERVO_PIN, 500, 2400);

  FPSerial.begin(9600, SERIAL_8N1, 16, 17);
  if (myDFPlayer.begin(FPSerial)) {
    Serial.println(F("DFPlayer Mini online."));
    myDFPlayer.volume(25);
    myDFPlayer.play(1);
  } else {
    Serial.println(F("DFPlayer Mini NO disponible (continuando sin audio)"));
  }

  tira.begin();
  tira.setBrightness(220);
  tira.clear();
  tira.show();

  // Red
  conectarWiFi();
  mqtt.setServer(MQTT_BROKER, MQTT_PORT);
  mqtt.setCallback(mqttCallback);
  mqtt.setBufferSize(512);  // JSON puede crecer; default 256 es justo
  mqtt.setKeepAlive(30);

  // Tareas - stacks ampliados (1024 era muy pequeño)
  xTaskCreate(procesadorTask, "procesador", 4096, NULL, 3, NULL);
  xTaskCreate(bombaTask,      "bomba",      2048, NULL, 2, NULL);
  xTaskCreate(sueloTask,      "suelo",      2048, NULL, 1, NULL);
  xTaskCreate(fotoSenTask,    "foto",       2048, NULL, 1, NULL);
  xTaskCreate(humYtempTask,   "humytemp",   2048, NULL, 1, NULL);
  xTaskCreate(dashBoardTask,  "dashboard",  4096, NULL, 2, NULL);
  xTaskCreate(servoTask,      "servo",      2048, NULL, 1, NULL);
  xTaskCreate(oledTask,       "oled",       4096, NULL, 1, NULL);
  xTaskCreate(mqttTask,       "mqtt",       4096, NULL, 2, NULL);
  xTaskCreate(wifiTask,       "wifi",       2048, NULL, 1, NULL);
}

void loop() { /* todo va en tareas */ }

// ============================================================
// WIFI
// ============================================================
void conectarWiFi() {
  Serial.printf("Conectando a WiFi '%s'...\n", WIFI_SSID);
  WiFi.mode(WIFI_STA);
  WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
  uint8_t intentos = 0;
  while (WiFi.status() != WL_CONNECTED && intentos < 40) {
    delay(500);
    Serial.print(".");
    intentos++;
  }
  if (WiFi.status() == WL_CONNECTED) {
    Serial.printf("\nWiFi OK - IP: %s\n", WiFi.localIP().toString().c_str());
  } else {
    Serial.println("\nWiFi FALLÓ - se reintentará en wifiTask");
  }
}

void wifiTask(void *pvParameters) {
  for (;;) {
    if (WiFi.status() != WL_CONNECTED) {
      Serial.println("WiFi perdido. Reconectando...");
      WiFi.disconnect();
      WiFi.reconnect();
    }
    vTaskDelay(pdMS_TO_TICKS(10000));
  }
}

// ============================================================
// MQTT
// ============================================================
void conectarMQTT() {
  // Last Will: si el ESP32 se desconecta abruptamente, el broker
  // publicará "offline" en el topic de status con retain.
  if (xSemaphoreTake(xmutexMqtt, portMAX_DELAY) == pdTRUE) {
    bool ok;
    if (strlen(MQTT_USER) > 0) {
      ok = mqtt.connect(MQTT_CLIENT_ID, MQTT_USER, MQTT_PASS,
                        TOPIC_STATUS, 1, true, "offline");
    } else {
      ok = mqtt.connect(MQTT_CLIENT_ID, NULL, NULL,
                        TOPIC_STATUS, 1, true, "offline");
    }
    if (ok) {
      Serial.println("MQTT conectado");
      mqtt.publish(TOPIC_STATUS, "online", true);
      mqtt.subscribe(TOPIC_CMD_BOMBA, 1);
      mqtt.subscribe(TOPIC_CMD_MODO, 1);
      mqtt.subscribe(TOPIC_CMD_UMBRAL, 1);
    } else {
      Serial.printf("MQTT falló, rc=%d\n", mqtt.state());
    }
    xSemaphoreGive(xmutexMqtt);
  }
}

void mqttCallback(char* topic, byte* payload, unsigned int length) {
  // Construir string seguro
  char msg[64];
  unsigned int n = (length < sizeof(msg) - 1) ? length : sizeof(msg) - 1;
  memcpy(msg, payload, n);
  msg[n] = '\0';

  Serial.printf("MQTT RX [%s]: %s\n", topic, msg);

  if (strcmp(topic, TOPIC_CMD_BOMBA) == 0) {
    bool encender = (strcasecmp(msg, "ON") == 0);
    if (xSemaphoreTake(xmutexConfig, portMAX_DELAY) == pdTRUE) {
      comandoBombaManual = encender;
      xSemaphoreGive(xmutexConfig);
    }
  }
  else if (strcmp(topic, TOPIC_CMD_MODO) == 0) {
    modoOperacion nuevo = (strcasecmp(msg, "manual") == 0) ? MODO_MANUAL : MODO_AUTO;
    if (xSemaphoreTake(xmutexConfig, portMAX_DELAY) == pdTRUE) {
      modoActual = nuevo;
      xSemaphoreGive(xmutexConfig);
    }
  }
  else if (strcmp(topic, TOPIC_CMD_UMBRAL) == 0) {
    float u = atof(msg);
    if (u > 0 && u <= 100) {
      if (xSemaphoreTake(xmutexConfig, portMAX_DELAY) == pdTRUE) {
        umbralHumedad = u;
        xSemaphoreGive(xmutexConfig);
      }
    }
  }
}

void mqttTask(void *pvParameters) {
  uint32_t lastIntento = 0;
  for (;;) {
    if (WiFi.status() == WL_CONNECTED) {
      if (!mqtt.connected()) {
        if (millis() - lastIntento > 5000) {
          lastIntento = millis();
          conectarMQTT();
        }
      } else {
        if (xSemaphoreTake(xmutexMqtt, pdMS_TO_TICKS(100)) == pdTRUE) {
          mqtt.loop();
          xSemaphoreGive(xmutexMqtt);
        }
      }
    }
    vTaskDelay(pdMS_TO_TICKS(20));
  }
}

// ============================================================
// TAREA PROCESADOR - aplica lógica auto/manual
// ============================================================
void procesadorTask(void *pvParameters) {
  float lastSueloReadValue = -1;
  oledRenders lastEstadoOled = FELIZ2;
  servoEstados lastServoEstado = FELIZ;
  bombaEstados lastBombaEstado = APAGADA;
  int cancion = 0;

  for (;;) {
    // Leer humedad de suelo
    float h = lastSueloReadValue;
    if (xSemaphoreTake(xmutexSuelo, pdMS_TO_TICKS(25)) == pdTRUE) {
      h = cp.humedadSuelo;
      xSemaphoreGive(xmutexSuelo);
    }

    // Leer configuración (modo, umbral, comando manual)
    modoOperacion modo = MODO_AUTO;
    float umbral = MINIMO_HUMEDAD_DEFAULT;
    bool cmdManual = false;
    if (xSemaphoreTake(xmutexConfig, pdMS_TO_TICKS(25)) == pdTRUE) {
      modo = modoActual;
      umbral = umbralHumedad;
      cmdManual = comandoBombaManual;
      xSemaphoreGive(xmutexConfig);
    }

    // Decidir si bomba debe estar prendida
    bool bombaDeseada;
    if (modo == MODO_MANUAL) {
      bombaDeseada = cmdManual;
    } else {
      bombaDeseada = (h < umbral);
    }

    // Estados visuales según humedad (igual que antes, no depende del modo)
    bool plantaSeca = (h < umbral);

    if (plantaSeca) {
      if (cancion == 0) { myDFPlayer.play(2); cancion = 1; azul(); }
      oledRenders e = TRISTE2;  servoEstados s = TRISTE;
      if (e != lastEstadoOled) { lastEstadoOled = e; xQueueOverwrite(xqueueOled, &e); }
      if (s != lastServoEstado) { lastServoEstado = s; xQueueOverwrite(xqueueServo, &s); }
    } else {
      if (cancion == 1) { myDFPlayer.play(1); cancion = 0; verde(); }
      oledRenders e = FELIZ2;  servoEstados s = FELIZ;
      if (e != lastEstadoOled) { lastEstadoOled = e; xQueueOverwrite(xqueueOled, &e); }
      if (s != lastServoEstado) { lastServoEstado = s; xQueueOverwrite(xqueueServo, &s); }
    }

    bombaEstados nuevoEstadoBomba = bombaDeseada ? PRENDIDA : APAGADA;
    if (nuevoEstadoBomba != lastBombaEstado) {
      lastBombaEstado = nuevoEstadoBomba;
      xQueueOverwrite(xqueueBomba, &nuevoEstadoBomba);

      // Publicar evento de bomba por MQTT
      if (xSemaphoreTake(xmutexMqtt, pdMS_TO_TICKS(200)) == pdTRUE) {
        if (mqtt.connected()) {
          mqtt.publish(TOPIC_BOMBA_EVT, bombaDeseada ? "ON" : "OFF", true);
        }
        xSemaphoreGive(xmutexMqtt);
      }
    }

    lastSueloReadValue = h;
    vTaskDelay(pdMS_TO_TICKS(100));
  }
}

// ============================================================
// TAREA BOMBA
// ============================================================
void bombaTask(void *pvParameters) {
  bombaEstados last = APAGADA;
  for (;;) {
    bombaEstados nuevo;
    if (xQueueReceive(xqueueBomba, &nuevo, portMAX_DELAY)) {
      if (nuevo != last) {
        last = nuevo;
        digitalWrite(BOMBA_PIN, (nuevo == PRENDIDA) ? HIGH : LOW);
      }
    }
  }
}

// ============================================================
// TAREA SENSOR DE SUELO  (BUG CORREGIDO)
// ============================================================
void sueloTask(void *pvParameters) {
  float lastMean = -1;
  for (;;) {
    int raw = analogRead(HUMEDAD_SUELO_PIN);
    float v = map(raw, 4095, 0, 0, 100);
    if (v < 0) v = 0; if (v > 100) v = 100;
    agregarBuffer(SUELO, v);
    float mean = leerPromedioMuestras(SUELO);
    if (fabs(mean - lastMean) > 0.01f) {
      if (xSemaphoreTake(xmutexSuelo, portMAX_DELAY) == pdTRUE) {
        lastMean = mean;
        cp.humedadSuelo = mean;
        xSemaphoreGive(xmutexSuelo);
      }
    }
    vTaskDelay(pdMS_TO_TICKS(200));
  }
}

// ============================================================
// TAREA FOTOSENSOR
// ============================================================
void fotoSenTask(void *pvParameters) {
  float lastMean = -1;
  for (;;) {
    int raw = analogRead(FOTO_SENSOR_PIN);
    float v = map(raw, 0, 4095, 0, 100);
    if (v < 0) v = 0; if (v > 100) v = 100;
    agregarBuffer(FOTOSENSIBILIDAD, v);
    float mean = leerPromedioMuestras(FOTOSENSIBILIDAD);
    if (fabs(mean - lastMean) > 0.01f) {
      if (xSemaphoreTake(xmutexFotosensibilidad, portMAX_DELAY) == pdTRUE) {
        lastMean = mean;
        cp.nivelLuz = mean;
        xSemaphoreGive(xmutexFotosensibilidad);
      }
    }
    vTaskDelay(pdMS_TO_TICKS(200));
  }
}

// ============================================================
// TAREA DHT11  (BUGS CORREGIDOS: humedadAire correcta + valida NaN)
// ============================================================
void humYtempTask(void *pvParameters) {
  float lastT = -1, lastH = -1;
  for (;;) {
    float t = dht.readTemperature();
    float h = dht.readHumidity();

    // Validar NaN antes de meter al buffer
    if (!isnan(t)) {
      agregarBuffer(TEMPERATURA, t);
      float mT = leerPromedioMuestras(TEMPERATURA);
      if (fabs(mT - lastT) > 0.01f) {
        if (xSemaphoreTake(xmutexHumyTemp, portMAX_DELAY) == pdTRUE) {
          lastT = mT;
          cp.temperatura = mT;
          xSemaphoreGive(xmutexHumyTemp);
        }
      }
    } else {
      Serial.println("DHT: temperatura NaN, descartada");
    }

    if (!isnan(h)) {
      agregarBuffer(AIRE, h);
      float mH = leerPromedioMuestras(AIRE);
      if (fabs(mH - lastH) > 0.01f) {
        if (xSemaphoreTake(xmutexHumyTemp, portMAX_DELAY) == pdTRUE) {
          lastH = mH;
          cp.humedadAire = mH;   // <-- BUG CORREGIDO: era newValueTempeMean
          xSemaphoreGive(xmutexHumyTemp);
        }
      }
    } else {
      Serial.println("DHT: humedad NaN, descartada");
    }

    // DHT11 no admite muestreo más rápido que ~1Hz
    vTaskDelay(pdMS_TO_TICKS(1200));
  }
}

// ============================================================
// TAREA DASHBOARD - PUBLICA POR MQTT CADA 1 SEGUNDO
// ============================================================
void dashBoardTask(void *pvParameters) {
  // Esperar un poco a que las primeras lecturas lleguen
  vTaskDelay(pdMS_TO_TICKS(3000));

  for (;;) {
    // Snapshot atómico (tomando los 3 mutex de sensores)
    float h_suelo = 0, temp = 0, h_aire = 0, luz = 0;
    if (xSemaphoreTake(xmutexSuelo, pdMS_TO_TICKS(50)) == pdTRUE) {
      h_suelo = cp.humedadSuelo;
      xSemaphoreGive(xmutexSuelo);
    }
    if (xSemaphoreTake(xmutexHumyTemp, pdMS_TO_TICKS(50)) == pdTRUE) {
      temp = cp.temperatura;
      h_aire = cp.humedadAire;
      xSemaphoreGive(xmutexHumyTemp);
    }
    if (xSemaphoreTake(xmutexFotosensibilidad, pdMS_TO_TICKS(50)) == pdTRUE) {
      luz = cp.nivelLuz;
      xSemaphoreGive(xmutexFotosensibilidad);
    }

    modoOperacion modo = MODO_AUTO;
    float umbral = MINIMO_HUMEDAD_DEFAULT;
    bool cmdBomba = false;
    if (xSemaphoreTake(xmutexConfig, pdMS_TO_TICKS(50)) == pdTRUE) {
      modo = modoActual;
      umbral = umbralHumedad;
      cmdBomba = comandoBombaManual;
      xSemaphoreGive(xmutexConfig);
    }

    bool bombaOn = (modo == MODO_MANUAL) ? cmdBomba : (h_suelo < umbral);

    // Construir JSON
    StaticJsonDocument<256> doc;
    doc["humedad_suelo"] = round(h_suelo * 10) / 10.0;
    doc["temperatura"]   = round(temp * 10) / 10.0;
    doc["humedad_aire"]  = round(h_aire * 10) / 10.0;
    doc["nivel_luz"]     = round(luz * 10) / 10.0;
    doc["bomba"]         = bombaOn;
    doc["modo"]          = (modo == MODO_AUTO) ? "auto" : "manual";
    doc["umbral"]        = (int)umbral;

    char payload[256];
    size_t len = serializeJson(doc, payload, sizeof(payload));

    if (xSemaphoreTake(xmutexMqtt, pdMS_TO_TICKS(200)) == pdTRUE) {
      if (mqtt.connected()) {
        mqtt.publish(TOPIC_DATA, (uint8_t*)payload, len, true);  // retain=true
      }
      xSemaphoreGive(xmutexMqtt);
    }

    vTaskDelay(pdMS_TO_TICKS(1000));
  }
}

// ============================================================
// TAREA SERVO  (BUG CORREGIDO: ya no usa delay() bloqueante)
// ============================================================
void moverServoNoBloq(int desde, int hasta, int stepDelayMs) {
  if (desde < hasta) {
    for (int p = desde; p <= hasta; p++) {
      miServo.write(p);
      vTaskDelay(pdMS_TO_TICKS(stepDelayMs)); // no bloquea otras tareas
    }
  } else {
    for (int p = desde; p >= hasta; p--) {
      miServo.write(p);
      vTaskDelay(pdMS_TO_TICKS(stepDelayMs));
    }
  }
}

void servoTask(void *pvParameters) {
  servoEstados last = FELIZ;
  for (;;) {
    servoEstados nuevo;
    if (xQueueReceive(xqueueServo, &nuevo, portMAX_DELAY)) {
      if (nuevo != last) {
        last = nuevo;
        if (nuevo == TRISTE) moverServoNoBloq(0, 180, 5);
        else moverServoNoBloq(180, 0, 5);
      }
    }
  }
}

// ============================================================
// TAREA OLED
// ============================================================
void oledTask(void *pvParameters) {
  oledRenders last = FELIZ2;
  for (;;) {
    oledRenders nuevo;
    if (xQueueReceive(xqueueOled, &nuevo, portMAX_DELAY)) {
      if (nuevo != last) {
        last = nuevo;
        display.clearDisplay();
        if (nuevo == TRISTE2) {
          display.drawBitmap(0, 0, epd_bitmap_crying_eyes, ANCHO, ALTO, WHITE);
        } else {
          display.drawBitmap(0, 0, epd_bitmap_gafas, ANCHO, ALTO, WHITE);
        }
        display.display();
      }
    }
  }
}

// ============================================================
// UTILIDAD: BUFFERS  (BUGS CORREGIDOS)
// ============================================================
void agregarBuffer(bufferUsed buffer, float nuevo) {
  switch (buffer) {
    case TEMPERATURA:
      bufferTempe[indiceTempe] = nuevo;
      indiceTempe = (indiceTempe + 1) % BUFFER_SIZE;
      if (cuentaTempe < BUFFER_SIZE) cuentaTempe++;
      break;
    case SUELO:
      // BUG CORREGIDO: antes usaba bufferTempe/indiceTempe/cuentaTempe
      bufferSuelo[indiceSuelo] = nuevo;
      indiceSuelo = (indiceSuelo + 1) % BUFFER_SIZE;
      if (cuentaSuelo < BUFFER_SIZE) cuentaSuelo++;
      break;
    case AIRE:
      bufferAire[indiceAire] = nuevo;
      indiceAire = (indiceAire + 1) % BUFFER_SIZE;
      if (cuentaAire < BUFFER_SIZE) cuentaAire++;
      break;
    case FOTOSENSIBILIDAD:
      bufferFoto[indiceFoto] = nuevo;
      indiceFoto = (indiceFoto + 1) % BUFFER_SIZE;
      if (cuentaFoto < BUFFER_SIZE) cuentaFoto++;
      break;
  }
}

float leerPromedioMuestras(bufferUsed buffer) {
  float suma = 0;
  switch (buffer) {
    case TEMPERATURA:
      if (cuentaTempe == 0) return 0;
      for (int i = 0; i < cuentaTempe; i++) suma += bufferTempe[i];
      return suma / cuentaTempe;
    case SUELO:
      if (cuentaSuelo == 0) return 0;
      for (int i = 0; i < cuentaSuelo; i++) suma += bufferSuelo[i];
      return suma / cuentaSuelo;
    case AIRE:
      if (cuentaAire == 0) return 0;
      for (int i = 0; i < cuentaAire; i++) suma += bufferAire[i];
      return suma / cuentaAire;
    case FOTOSENSIBILIDAD:
      if (cuentaFoto == 0) return 0;
      for (int i = 0; i < cuentaFoto; i++) suma += bufferFoto[i];
      return suma / cuentaFoto;
  }
  return 0;  // <-- BUG CORREGIDO: return seguro por defecto
}

void verde() { tira.fill(tira.Color(0, 255, 0)); tira.show(); }
void azul()  { tira.fill(tira.Color(0, 0, 255)); tira.show(); }

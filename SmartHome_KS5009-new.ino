/*
  Smart Home — Keyestudio KS5009 (ESP32 PLUS) — BLE + Wi-Fi
  ---------------------------------------------------------------
  Піни й модулі взято з документації KS5009 (розділ Wiring та проєкт 13.2).
  Платформа: ESP32 Arduino core 3.x (у документації набору — 3.1.0).
  Бібліотеки: LiquidCrystal_I2C, Adafruit NeoPixel, dht11 (з ресурсного пакета KS5009).
  BLE, WiFi, ESPmDNS — у складі core.

  Транспорти (одночасно): BLE (сумісний з HM-10: FFE0/FFE1), Wi-Fi TCP :8080
  (mDNS smarthome.local, _smarthome._tcp; запасна точка доступу SmartHome-AP, 192.168.4.1), Serial.

  ВАЖЛИВО: це НЕ протокол офіційного додатку Keyestudio (там порт 80 і літери a..P).
  Офіційний додаток з цією прошивкою не працюватиме, і навпаки.

  ПРОТОКОЛ (команди регістронезалежні, відповіді завершуються '#')
    a / b          жовтий LED на повну яскравість / вимк.  -> LED_ON# PWM_255# / LED_OFF# PWM_0#
    v<N>#          яскравість LED 0..255                   -> PWM_<N># + LED_ON#/LED_OFF#
    c / d          RGB-підсвітка (SK6812) біла / вимк.     -> RGB_FFFFFF# / RGB_000000#
    r<RRGGBB>#     колір RGB-підсвітки (hex)               -> RGB_<RRGGBB>#
    m / n          охорона вкл / викл                      -> armed# / disarmed#
    i / k / o      газ / пара(вода) / температура+вологість -> i0#|i1#  k<N>#  temp<N># hum<N>#
    e / f / g      мелодія 1 / 2 / стоп                    -> MUSIC_1# / MUSIC_2# / MUSIC_OFF#
    s              вентилятор стоп                         -> FAN_0#
    w<N>#          вентилятор 0..255                       -> FAN_<N>#
    t<N>#          вікно (серво IO5), 0..WINDOW_MAX        -> WINDOW_<N>#
    u<N>#          двері (серво IO13), 0..DOOR_MAX         -> DOOR_<N>#
    x              знімок стану
    p<токен>#      автентифікація (лише Wi-Fi)             -> auth_ok# / auth_fail#
  Події: motion#, motion_ok#, danger# (газ), rain# (пара/вода), датчики кожні SENSOR_INTERVAL мс.
  Газ — ЦИФРОВИЙ датчик (MQ-2, вивід D на IO23, LOW = небезпека; чутливість — потенціометром на модулі).
  Датчиків світла, вологості ґрунту та реле в наборі немає.

  ЖИВЛЕННЯ: Wi-Fi + BLE дають піки струму. За документацією KS5009 потрібне зовнішнє
  живлення, інакше плата перезавантажується.
*/

#include <WiFi.h>
#include <ESPmDNS.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <BLE2902.h>
#include <Wire.h>
#include <LiquidCrystal_I2C.h>
#include <Adafruit_NeoPixel.h>
#include <DHT.h>
struct Note;


// ── Налаштування ─────────────────────────────────────────────
const char* WIFI_SSID  = "SSID";        // 2.4 ГГц! Порожній рядок = одразу режим AP
const char* WIFI_PASS  = "your pass";
const char* AP_SSID    = "SmartHome-AP";
const char* AP_PASS    = "smarthome_pass";     // мін. 8 символів
const char* HOSTNAME   = "smarthome";
const char* BLE_NAME   = "SmartHome-ESP32";
const uint16_t TCP_PORT = 8080;
const char* AUTH_TOKEN = "your token";        // "" = без автентифікації по Wi-Fi

// ── Піни KS5009 ──────────────────────────────────────────────
const int PIN_LED      = 12;   // жовтий LED
const int PIN_PIR      = 14;
const int PIN_GAS      = 23;   // цифровий, LOW = газ
const int PIN_GASA      = 32;   // аналоговий,  газ
const int PIN_WATER    = 34;   // датчик пари/води, ADC1
const int PIN_BTN1      = 16;   // btn1 
const int PIN_BTN2      = 27;   // btn2 
const int PIN_DHT      = 17;   // XHT11 (сумісний з DHT11)
#define DHTTYPE DHT11   // Вказуємо тип датчика
DHT dht(PIN_DHT, DHTTYPE);
const int PIN_FAN_A    = 19;   // ШІМ
const int PIN_FAN_B    = 18;   // тримаємо LOW
const int PIN_WINDOW   = 5;    // серво вікна
const int PIN_DOOR     = 13;   // серво дверей
const int PIN_BUZZER   = 25;   // пасивний зумер
const int PIN_RGB      = 26;   // SK6812
const int RGB_COUNT    = 4;
// I2C (LCD 0x27, RFID) — піни Wire за замовчуванням.
// Кнопки IO16 / IO27 та RFID у цій прошивці не використовуються.

// Межі кутів (з офіційних значень «відкрито»: вікно ≈130°, двері ≈165°) — відкалібруйте!
const int WINDOW_MAX = 130;
const int DOOR_MAX   = 165;
//Газ
int gasRaw = 0, gasAnalog = 0;                 // сире 0..4095 і зведене 0..1023
unsigned long prevDebug = 0;
const unsigned long DEBUG_INTERVAL = 2000;     // як часто писати в консоль

// ── Пороги й інтервали ───────────────────────────────────────
const int WATER_RAIN = 800;    // шкала 0..1023; відкалібруйте по Serial
const unsigned long PIR_DEBOUNCE    = 500;
const unsigned long SENSOR_INTERVAL = 10000;
const unsigned long LCD_INTERVAL    = 2000;
const unsigned long ADC_INTERVAL    = 100;
const unsigned long DHT_INTERVAL    = 2000;

// ── Об'єкти ──────────────────────────────────────────────────
LiquidCrystal_I2C lcd(0x27, 16, 2);
Adafruit_NeoPixel strip(RGB_COUNT, PIN_RGB, NEO_GRB + NEO_KHZ800);

WiFiServer server(TCP_PORT);

// ── Стан ─────────────────────────────────────────────────────
bool alarmArmed = false, alarmTriggered = false;
int ledVal = 0, fanVal = 0, windowAngle = 0, doorAngle = 0;
uint32_t rgbColor = 0;
int pirState = LOW;
bool gasDanger = false;
int water = 0, temperature = 0, humidity = 0;
unsigned long prevPir = 0, prevSensor = 0, prevLcd = 0, prevAdc = 0, prevDht = 0;

// ── Лінії зв'язку (BLE / кожен TCP-клієнт / Serial) ─────────
struct Link {
  WiFiClient* cl = nullptr;
  bool authed = true;
  bool collecting = false;
  char cmd = 0;
  char buf[32];
  uint8_t n = 0;
};

const int MAX_CLIENTS = 3;
WiFiClient cli[MAX_CLIENTS];
Link tcp[MAX_CLIENTS];
Link bleLink, serLink;

// ── BLE ──────────────────────────────────────────────────────
#define HM10_SERVICE_UUID "0000FFE0-0000-1000-8000-00805F9B34FB"
#define HM10_CHAR_UUID    "0000FFE1-0000-1000-8000-00805F9B34FB"

BLECharacteristic* bleChar = nullptr;
volatile bool bleConnected = false;
QueueHandle_t bleRxQueue;

const int OUT_SIZE = 32;
String outbox[OUT_SIZE];
int outHead = 0, outTail = 0;
unsigned long lastNotify = 0;

class ServerCb : public BLEServerCallbacks {
  void onConnect(BLEServer*) override { bleConnected = true; }
  void onDisconnect(BLEServer*) override {
    bleConnected = false;
    BLEDevice::startAdvertising();
  }
};

class RxCb : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic* c) override {
    auto v = c->getValue();                 // String (core 3.x) / std::string (2.x)
    for (size_t i = 0; i < v.length(); i++) {
      char ch = v[i];
      xQueueSend(bleRxQueue, &ch, 0);       // обробка — у loop(), не в BLE-задачі
    }
  }
};

void setupBle() {
  bleRxQueue = xQueueCreate(256, sizeof(char));
  BLEDevice::init(BLE_NAME);
  BLEServer* srv = BLEDevice::createServer();
  srv->setCallbacks(new ServerCb());
  BLEService* svc = srv->createService(HM10_SERVICE_UUID);
  bleChar = svc->createCharacteristic(
      HM10_CHAR_UUID,
      BLECharacteristic::PROPERTY_READ | BLECharacteristic::PROPERTY_WRITE |
      BLECharacteristic::PROPERTY_WRITE_NR | BLECharacteristic::PROPERTY_NOTIFY);
  bleChar->addDescriptor(new BLE2902());
  bleChar->setCallbacks(new RxCb());
  svc->start();
  BLEAdvertising* adv = BLEDevice::getAdvertising();
  adv->addServiceUUID(HM10_SERVICE_UUID);
  adv->setScanResponse(true);
  BLEDevice::startAdvertising();
}

void flushBle(unsigned long now) {
  if (!bleConnected) { outHead = outTail; return; }
  if (outHead == outTail || now - lastNotify < 15) return;
  const String& s = outbox[outTail];
  bleChar->setValue((uint8_t*)s.c_str(), s.length());   // повідомлення < 20 байт
  bleChar->notify();
  outTail = (outTail + 1) % OUT_SIZE;
  lastNotify = now;
}

// ── Відправка ────────────────────────────────────────────────
void sendAll(const String& m) {
  String s = m + "#";
  Serial.print("TX: "); Serial.println(s);
  for (int i = 0; i < MAX_CLIENTS; i++)
    if (cli[i].connected() && tcp[i].authed) cli[i].print(s);
  if (bleConnected) {
    int next = (outHead + 1) % OUT_SIZE;
    if (next != outTail) { outbox[outHead] = s; outHead = next; }
  }
}

void reply(Link& l, const String& m) {
  if (l.cl) l.cl->print(m + "#");
  else sendAll(m);
}

// ── Виконавчі пристрої ───────────────────────────────────────
void servoWrite(int pin, int angle) {          // 50 Гц, 10 біт: 0.5..2.5 мс = 25..128
  ledcWrite(pin, 25 + (angle * 103) / 180);
}

void applyLed(int v) {
  ledVal = constrain(v, 0, 255);
  ledcWrite(PIN_LED, ledVal);
  sendAll(ledVal > 0 ? "LED_ON" : "LED_OFF");
  sendAll("PWM_" + String(ledVal));
}

void setFan(int v) { fanVal = constrain(v, 0, 255); ledcWrite(PIN_FAN_A, fanVal); }

void setRgb(uint32_t c) {
  rgbColor = c & 0xFFFFFF;
  uint32_t px = strip.Color((rgbColor >> 16) & 0xFF, (rgbColor >> 8) & 0xFF, rgbColor & 0xFF);
  for (int i = 0; i < RGB_COUNT; i++) strip.setPixelColor(i, px);
  strip.show();
  char hex[7];
  snprintf(hex, sizeof(hex), "%06X", (unsigned)rgbColor);
  sendAll("RGB_" + String(hex));
}

void updateLcdStatus() {
  lcd.setCursor(0, 0);
  if      (alarmTriggered) lcd.print(F("!! ALARM !!     "));
  else if (alarmArmed)     lcd.print(F("Armed           "));
  else                     lcd.print(F("Disarmed        "));
}

// ── Мелодії (неблокуючі) ─────────────────────────────────────
struct Note { uint16_t f; uint16_t ms; };
#define G4 392
#define A4 440
#define B4 494
#define C4 262
#define D4 294
#define E4 330
#define F4 349
#define C5 523
#define D5 587
#define E5 659
#define F5 698
#define G5 784

const Note MELODY_BIRTHDAY[] = {
  {G4,300},{G4,100},{A4,400},{G4,400},{C5,400},{B4,800},
  {G4,300},{G4,100},{A4,400},{G4,400},{D5,400},{C5,800},
  {G4,300},{G4,100},{G5,400},{E5,400},{C5,400},{B4,400},{A4,800},
  {F5,300},{F5,100},{E5,400},{C5,400},{D5,400},{C5,800}
};
const Note MELODY_ODE[] = {
  {E4,400},{E4,400},{F4,400},{G4,400},{G4,400},{F4,400},{E4,400},{D4,400},
  {C4,400},{C4,400},{D4,400},{E4,400},{E4,600},{D4,200},{D4,800},
  {E4,400},{E4,400},{F4,400},{G4,400},{G4,400},{F4,400},{E4,400},{D4,400},
  {C4,400},{C4,400},{D4,400},{E4,400},{D4,600},{C4,200},{C4,800},
  {D4,400},{D4,400},{E4,400},{C4,400},{D4,400},{E4,200},{F4,200},{E4,400},{C4,400},
  {D4,400},{E4,200},{F4,200},{E4,400},{D4,400},{C4,400},{D4,400},{G4,800}
};

const Note* melody = nullptr;
size_t melodyLen = 0, melodyIdx = 0;
bool melodyPlaying = false, noteGapped = false;
unsigned long noteStart = 0;

void playNote(unsigned long now) {
  ledcWriteTone(PIN_BUZZER, melody[melodyIdx].f);
  noteStart = now;
  noteGapped = false;
}
void stopMelody() { melodyPlaying = false; ledcWriteTone(PIN_BUZZER, 0); }
void startMelody(const Note* m, size_t len) {
  melody = m; melodyLen = len; melodyIdx = 0; melodyPlaying = true;
  playNote(millis());
}
void updateMelody(unsigned long now) {
  if (!melodyPlaying) return;
  unsigned long dur = melody[melodyIdx].ms;
  if (!noteGapped && now - noteStart >= dur * 9 / 10) {
    ledcWriteTone(PIN_BUZZER, 0);
    noteGapped = true;
  }
  if (now - noteStart >= dur) {
    melodyIdx++;
    if (melodyIdx >= melodyLen) stopMelody();
    else playNote(now);
  }
}

// ── Обробка команд ───────────────────────────────────────────
void sendGas()   { sendAll(gasDanger ? "i1" : "i0"); }
void sendWater() { sendAll("k" + String(water)); }
void sendClimate() { sendAll("temp" + String(temperature)); sendAll("hum" + String(humidity)); }

void sendSnapshot() {
  sendAll(alarmArmed ? "armed" : "disarmed");
  sendAll(ledVal > 0 ? "LED_ON" : "LED_OFF");
  sendAll("PWM_" + String(ledVal));
  char hex[7];
  snprintf(hex, sizeof(hex), "%06X", (unsigned)rgbColor);
  sendAll("RGB_" + String(hex));
  sendAll("FAN_" + String(fanVal));
  sendAll("WINDOW_" + String(windowAngle));
  sendAll("DOOR_" + String(doorAngle));
  sendGas(); sendWater(); sendClimate();
}

void handleSimple(char k) {
  switch (k) {
    case 'a': applyLed(255); break;
    case 'b': applyLed(0);   break;
    case 'c': setRgb(0xFFFFFF); break;
    case 'd': setRgb(0x000000); break;
    case 'm': alarmArmed = true;  alarmTriggered = false; sendAll("armed");    updateLcdStatus(); break;
    case 'n': alarmArmed = false; alarmTriggered = false; sendAll("disarmed"); updateLcdStatus(); break;
    case 'i': sendGas();   if (gasDanger)        sendAll("danger"); break;
    case 'k': sendWater(); if (water > WATER_RAIN) sendAll("rain"); break;
    case 'o': sendClimate(); break;
    case 'e': startMelody(MELODY_BIRTHDAY, sizeof(MELODY_BIRTHDAY) / sizeof(Note)); sendAll("MUSIC_1"); break;
    case 'f': startMelody(MELODY_ODE,      sizeof(MELODY_ODE) / sizeof(Note));      sendAll("MUSIC_2"); break;
    case 'g': stopMelody(); sendAll("MUSIC_OFF"); break;
    case 's': setFan(0); sendAll("FAN_0"); break;
    case 'x': sendSnapshot(); break;
    default: break;
  }
}

void handleValue(Link& l, char k, const char* arg) {
  Serial.printf("AUTH arg=[%s] len=%d\n", arg, (int)strlen(arg));
  if (k == 'p') {
    if (strcmp(arg, AUTH_TOKEN) == 0) { l.authed = true; reply(l, "auth_ok"); }
    else { reply(l, "auth_fail"); if (l.cl) l.cl->stop(); }
    return;
  }
  if (k == 'r') { setRgb((uint32_t)strtoul(arg, nullptr, 16)); return; }
  int v = atoi(arg);
  switch (k) {
    case 't': windowAngle = constrain(v, 0, WINDOW_MAX); servoWrite(PIN_WINDOW, windowAngle); sendAll("WINDOW_" + String(windowAngle)); break;
    case 'u': doorAngle   = constrain(v, 0, DOOR_MAX);   servoWrite(PIN_DOOR, doorAngle);     sendAll("DOOR_" + String(doorAngle));     break;
    case 'v': applyLed(v); break;
    case 'w': setFan(v); sendAll("FAN_" + String(fanVal)); break;
  }
}

void feed(Link& l, char c) {
  if (l.collecting) {
    if (c == '#') {
      l.buf[l.n] = 0;
      l.collecting = false;
      handleValue(l, l.cmd, l.buf);
    } else if (c >= 32 && l.n < sizeof(l.buf) - 1) {
      l.buf[l.n++] = c;
    } else {
      l.collecting = false;
    }
    return;
  }
  if (c <= 32) return;
  char k = tolower(c);
  if (!l.authed && k != 'p') { reply(l, "auth_required"); return; }
  if (k == 'p' || k == 't' || k == 'u' || k == 'v' || k == 'w' || k == 'r') {
    l.cmd = k; l.n = 0; l.collecting = true;
    return;
  }
  handleSimple(k);
}

// ── Мережа ───────────────────────────────────────────────────
void startNetwork() {
  WiFi.persistent(false);
  bool connected = false;
  if (strlen(WIFI_SSID) > 0) {
    WiFi.mode(WIFI_STA);
    WiFi.setHostname(HOSTNAME);
    WiFi.begin(WIFI_SSID, WIFI_PASS);
    unsigned long t = millis();
    while (WiFi.status() != WL_CONNECTED && millis() - t < 12000) delay(250);
    connected = (WiFi.status() == WL_CONNECTED);
  }
  if (connected) {
    WiFi.setAutoReconnect(true);
    Serial.print("Wi-Fi OK, IP: "); Serial.println(WiFi.localIP());
    if (MDNS.begin(HOSTNAME)) MDNS.addService("smarthome", "tcp", TCP_PORT);
  } else {
    WiFi.mode(WIFI_AP);
    WiFi.softAP(AP_SSID, AP_PASS);
    Serial.print("AP mode, IP: "); Serial.println(WiFi.softAPIP());
  }
  server.begin();
}

void handleTcp() {
  WiFiClient nc = server.accept();
  if (nc) {
    int slot = -1;
    for (int i = 0; i < MAX_CLIENTS; i++)
      if (!cli[i].connected()) { slot = i; break; }
    if (slot < 0) {
      nc.stop();
    } else {
      cli[slot] = nc;
      cli[slot].setNoDelay(true);
      tcp[slot] = Link();
      tcp[slot].cl = &cli[slot];
      tcp[slot].authed = (strlen(AUTH_TOKEN) == 0);
      if (!tcp[slot].authed) cli[slot].print("auth_required#");
    }
  }
  for (int i = 0; i < MAX_CLIENTS; i++)
    while (cli[i].connected() && cli[i].available())
      feed(tcp[i], (char)cli[i].read());
}

// ── setup / loop ─────────────────────────────────────────────
void setup() {
  Serial.begin(115200);

  pinMode(PIN_PIR, INPUT);
  pinMode(PIN_GAS, INPUT);
  pinMode(PIN_GASA, INPUT);
  pinMode(PIN_WATER, INPUT);
  pinMode(PIN_FAN_B, OUTPUT);
  digitalWrite(PIN_FAN_B, LOW);

  analogReadResolution(12);
  analogSetAttenuation(ADC_11db);

  ledcAttach(PIN_LED, 5000, 8);
  ledcAttach(PIN_FAN_A, 5000, 8);
  ledcAttach(PIN_BUZZER, 2000, 8);
  ledcAttach(PIN_WINDOW, 50, 10);
  ledcAttach(PIN_DOOR, 50, 10);
  ledcWrite(PIN_LED, 0);
  setFan(0);
  servoWrite(PIN_WINDOW, 0);     // закрито
  servoWrite(PIN_DOOR, 0);

  strip.begin();
  strip.show();

  lcd.init();
  lcd.backlight();
  lcd.setCursor(0, 0);
  lcd.print(F("Smart Home Ready"));

  setupBle();
  startNetwork();
  dht.begin();
  lcd.setCursor(0, 1);
  lcd.print(WiFi.getMode() == WIFI_AP ? WiFi.softAPIP().toString() : WiFi.localIP().toString());
  Serial.println(F("Smart Home Ready (KS5009)"));
  delay(3000);
}

void loop() {
  unsigned long now = millis();

  if (now - prevAdc >= ADC_INTERVAL) {
    prevAdc = now;
    water = analogRead(PIN_WATER) >> 2;           // 12 біт -> 0..1023
    gasDanger = (digitalRead(PIN_GAS) == LOW);
    gasRaw = analogRead(PIN_GASA);                // сире значення 0..4095
    gasAnalog = gasRaw >> 2;                      // 0..1023 для протоколу
  }

   if (now - prevDht >= DHT_INTERVAL) {
    prevDht = now;
    float t = dht.readTemperature();
    float h = dht.readHumidity();
    if (!isnan(t) && !isnan(h)) {      // при помилці читання лишаємо останнє коректне значення
      temperature = (int)round(t);
      humidity    = (int)round(h);
    } else {
      Serial.println(F("DHT: помилка читання"));
    }
  }

  int pirNow = digitalRead(PIN_PIR);
  if (pirNow == HIGH && pirState == LOW && (now - prevPir >= PIR_DEBOUNCE)) {
    prevPir = now;
    pirState = HIGH;
    if (alarmArmed && !alarmTriggered) {
      alarmTriggered = true;
      sendAll("motion");
      updateLcdStatus();
    } else if (!alarmArmed) {
      sendAll("motion_ok");
    }
  } else if (pirNow == LOW && pirState == HIGH) {
    pirState = LOW;
  }


     if (now - prevDebug >= DEBUG_INTERVAL) {
    prevDebug = now;
    Serial.printf("GAS: digital=%d  analog=%d (raw %d)  | WATER=%d | T=%d H=%d\n",
                  gasDanger ? 1 : 0, gasAnalog, gasRaw, water, temperature, humidity);
  }



  if (now - prevSensor >= SENSOR_INTERVAL) {
    prevSensor = now;
    sendGas();
    sendWater();
    sendClimate();
    if (gasDanger)         sendAll("danger");
    if (water > WATER_RAIN) sendAll("rain");
  }

  if (now - prevLcd >= LCD_INTERVAL) {
    prevLcd = now;
    updateLcdStatus();
    lcd.setCursor(0, 1);
    char line[17];
    snprintf(line, sizeof(line), "T:%dC H:%d%%      ", temperature, humidity);
    lcd.print(line);
  }


  char c;
  while (xQueueReceive(bleRxQueue, &c, 0) == pdTRUE) feed(bleLink, c);
  handleTcp();
  while (Serial.available()) feed(serLink, (char)Serial.read());

  updateMelody(now);
  flushBle(now);
}

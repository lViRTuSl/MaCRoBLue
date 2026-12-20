// MaCRoBLue ESP32 — ESP32 DevKit V1'i bilgisayara BLE klavye + fare olarak bağlar,
// Wi-Fi (TCP 5577) ve USB seri üzerinden docs/AI_KOMUT_PROTOKOLU.md'deki komutları uygular.
#include <Arduino.h>
#include <WiFi.h>
#include <WebServer.h>
#include <DNSServer.h>
#include <ESPmDNS.h>
#include <Preferences.h>
#include <NimBLEDevice.h>
#include <NimBLEHIDDevice.h>
#include <vector>
#include <esp_timer.h>
#include <esp_wifi.h>
#include <esp_coexist.h>
#include <lwip/sockets.h>

#ifndef FW_VERSION
#define FW_VERSION "1.0.0"
#endif
#define FW_NAME "MaCRoBLue-ESP32"
#define DEVICE_NAME "MaCRoBLue"
#define HOSTNAME "macroblue"
#define AP_NAME "MaCRoBLue-Kurulum"

// ---------------- Bekçi (watchdog) ----------------
// Ana döngü 90 sn'den uzun ilerlemezse kart kendini yeniden başlatır (sessizce donup kalmaz).
// Ayrı bir zamanlayıcıdan denetlenir; uzun WAIT/TYPE komutları pause() ile bekçiyi besler.
#define WDT_MS 90000UL
volatile uint32_t loopTick = 0;
uint32_t wifiDrops = 0;
volatile uint8_t lastDiscReason = 0;

inline void feedWdt() { loopTick = millis(); }

// Yazılımla yeniden başlarken nedeni RTC belleğine yazılır; açılışta okunup gösterilir.
RTC_NOINIT_ATTR uint32_t rtcMagic;
RTC_NOINIT_ATTR char rtcCause[24];
String bootCause;

void restartWith(const char *cause) {
  strncpy(rtcCause, cause, sizeof(rtcCause) - 1);
  rtcCause[sizeof(rtcCause) - 1] = 0;
  rtcMagic = 0x4D42u;
  esp_restart();
}

// ---------------- Olay kaydı (durum sayfasında görünür) ----------------
#define LOGN 30
char evLog[LOGN][80];
uint8_t evHead = 0, evCount = 0;
portMUX_TYPE evMux = portMUX_INITIALIZER_UNLOCKED;

void logEv(const char *fmt, ...) {
  char b[80];
  unsigned long t = millis() / 1000;
  int n = snprintf(b, sizeof(b), "%02lu:%02lu:%02lu ", t / 3600, (t / 60) % 60, t % 60);
  va_list ap;
  va_start(ap, fmt);
  vsnprintf(b + n, sizeof(b) - n, fmt, ap);
  va_end(ap);
  portENTER_CRITICAL(&evMux);
  memcpy(evLog[evHead], b, sizeof(b));
  evHead = (evHead + 1) % LOGN;
  if (evCount < LOGN) evCount++;
  portEXIT_CRITICAL(&evMux);
  // Seri porta yazılmaz: COM üzerinden konuşan programlar (MiSABoT) yalnız komut yanıtlarını görür.
}

String evLogText() {
  String o;
  char line[80];
  for (int i = 0; i < evCount; i++) {
    int idx = (evHead + LOGN - 1 - i) % LOGN;  // en yeni üstte
    portENTER_CRITICAL(&evMux);
    memcpy(line, evLog[idx], sizeof(line));
    portEXIT_CRITICAL(&evMux);
    o += line; o += '\n';
  }
  return o;
}

void wdtCheck(void *) {
  if (millis() - loopTick > WDT_MS) restartWith("bekci");
}

/** delay() yerine: uzun beklemelerde bekçiyi besler. */
void pause(unsigned long ms) {
  unsigned long end = millis() + ms;
  while ((long)(end - millis()) > 0) {
    feedWdt();
    unsigned long left = end - millis();
    delay(left > 50 ? 50 : left);
  }
}

// ---------------- Ayarlar ----------------
struct Settings {
  String ssid, pass;
  uint16_t port = 5577;
  int screenW = 1920, screenH = 1080;
  bool layoutTR = true;
  int typeDelay = 30;
  uint8_t absMode = 0;  // 0 = kalem (digitizer), 1 = mutlak fare
  bool usbCmd = true;   // USB (COM) seri porttan gelen komutları dinle
  bool wifiCmd = true;  // Wi-Fi (TCP) portundan gelen komutları dinle (Wi-Fi bağlantısı kapanmaz)
  bool autoAp = false;  // Wi-Fi'a hiç bağlanamazsa kurulum ağını kendiliğinden aç (Wi-Fi kayıtlı değilse her zaman açılır)
} cfg;
Preferences prefs;

void loadSettings() {
  prefs.begin("mb", true);
  cfg.ssid = prefs.getString("ssid", "");
  cfg.pass = prefs.getString("pass", "");
  cfg.port = prefs.getUShort("port", 5577);
  cfg.screenW = prefs.getInt("sw", 1920);
  cfg.screenH = prefs.getInt("sh", 1080);
  cfg.layoutTR = prefs.getBool("tr", true);
  cfg.typeDelay = prefs.getInt("td2", 30);
  cfg.absMode = prefs.getUChar("am", 0);
  cfg.usbCmd = prefs.getBool("usb", true);
  cfg.wifiCmd = prefs.getBool("wcmd", true);
  cfg.autoAp = prefs.getBool("aap", false);
  prefs.end();
}

void saveSettings() {
  prefs.begin("mb", false);
  prefs.putString("ssid", cfg.ssid);
  prefs.putString("pass", cfg.pass);
  prefs.putUShort("port", cfg.port);
  prefs.putInt("sw", cfg.screenW);
  prefs.putInt("sh", cfg.screenH);
  prefs.putBool("tr", cfg.layoutTR);
  prefs.putInt("td2", cfg.typeDelay);
  prefs.putUChar("am", cfg.absMode);
  prefs.putBool("usb", cfg.usbCmd);
  prefs.putBool("wcmd", cfg.wifiCmd);
  prefs.putBool("aap", cfg.autoAp);
  prefs.end();
}

// ---------------- BLE HID ----------------
static const uint8_t REPORT_MAP[] = {
  // Klavye, Report ID 1
  0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, 0x01,
  0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
  0x95, 0x01, 0x75, 0x08, 0x81, 0x01,
  0x95, 0x05, 0x75, 0x01, 0x05, 0x08, 0x19, 0x01, 0x29, 0x05, 0x91, 0x02,
  0x95, 0x01, 0x75, 0x03, 0x91, 0x01,
  0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x26, 0xFF, 0x00, 0x05, 0x07, 0x19, 0x00, 0x2A, 0xFF, 0x00, 0x81, 0x00,
  0xC0,
  // Göreli fare, Report ID 2
  0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, 0x02, 0x09, 0x01, 0xA1, 0x00,
  0x05, 0x09, 0x19, 0x01, 0x29, 0x05, 0x15, 0x00, 0x25, 0x01, 0x95, 0x05, 0x75, 0x01, 0x81, 0x02,
  0x95, 0x01, 0x75, 0x03, 0x81, 0x01,
  0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x03, 0x81, 0x06,
  0x05, 0x0C, 0x0A, 0x38, 0x02, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06,
  0xC0, 0xC0,
  // Mutlak işaretçi, Report ID 3
  0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, 0x03, 0x09, 0x01, 0xA1, 0x00,
  0x05, 0x09, 0x19, 0x01, 0x29, 0x05, 0x15, 0x00, 0x25, 0x01, 0x95, 0x05, 0x75, 0x01, 0x81, 0x02,
  0x95, 0x01, 0x75, 0x03, 0x81, 0x01,
  0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x15, 0x00, 0x26, 0xFF, 0x7F, 0x75, 0x10, 0x95, 0x02, 0x81, 0x02,
  0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06,
  0xC0, 0xC0,
  // Kalem (digitizer, harici tablet gibi), Report ID 4: tip, barrel, eraser, in-range, X, Y, basınç
  0x05, 0x0D, 0x09, 0x02, 0xA1, 0x01, 0x85, 0x04, 0x09, 0x20, 0xA1, 0x00,
  0x09, 0x42, 0x09, 0x44, 0x09, 0x45, 0x09, 0x32, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x04, 0x81, 0x02,
  0x95, 0x04, 0x81, 0x03,
  0x05, 0x01, 0x55, 0x0E, 0x65, 0x11, 0x15, 0x00, 0x26, 0xFF, 0x7F, 0x35, 0x00,
  0x46, 0xB8, 0x0B, 0x09, 0x30, 0x75, 0x10, 0x95, 0x01, 0x81, 0x02,   // X, fiziksel 30,00 cm
  0x46, 0x9A, 0x06, 0x09, 0x31, 0x81, 0x02,                         // Y, fiziksel 16,90 cm
  0x55, 0x00, 0x65, 0x00, 0x45, 0x00,
  0x05, 0x0D, 0x09, 0x30, 0x15, 0x00, 0x26, 0xFF, 0x00, 0x75, 0x08, 0x95, 0x01, 0x81, 0x02,
  0xC0, 0xC0,
};

NimBLEServer *bleServer;
NimBLEHIDDevice *hid;
NimBLECharacteristic *inKb, *inRel, *inAbs, *inPen, *outKb;
volatile bool bleConnected = false;
volatile uint16_t connH = 0xFFFF;              // bağlı bilgisayarın bağlantı tutamacı
uint32_t notifyFails = 0, notifyRetries = 0;   // gönderilemeyen / yeniden denenen raporlar
unsigned long lastCmdMs = 0;                   // son komutun zamanı (takılı tuş korumasında)

volatile uint32_t bleDrops = 0;

class ServerCb : public NimBLEServerCallbacks {
  // Yalnız tek bilgisayar bağlı kalır: bağlanınca reklam durur, ikinci bir cihaz bağlanırsa düşürülür.
  // (Önceden başka bir cihazın bağlanıp kopması, bilgisayar hâlâ bağlıyken durumu "bağlı değil" yapıyordu.)
  void onConnect(NimBLEServer *s, ble_gap_conn_desc *desc) override {
    if (s->getConnectedCount() > 1) { s->disconnect(desc->conn_handle); return; }
    NimBLEDevice::stopAdvertising();
    // Wi-Fi ile radyoyu paylaşırken kopmaması için daha toleranslı bağlantı: 15-30 ms aralık, 6 sn zaman aşımı.
    s->updateConnParams(desc->conn_handle, 12, 24, 0, 600);
    connH = desc->conn_handle;
    bleConnected = true;
  }
  void onAuthenticationComplete(ble_gap_conn_desc *desc) override {
    logEv(desc->sec_state.encrypted ? "BLE eslesme tamam (sifreli)" : "BLE eslesme basarisiz");
  }
  void onDisconnect(NimBLEServer *s) override {
    // Sayım bu geri çağrıdan sonra güncellenebilir; asıl durumu döngüdeki bleWatch() belirler.
    bleDrops++;
  }
};

const char *discText(int reason) {
  switch (reason) {
    case 0x208: return "baglanti zaman asimi (sinyal/radyo)";
    case 0x213: return "bilgisayar kapatti";
    case 0x216: return "kart kapatti";
    case 0x23E: return "baglanti kurulamadi";
    case 0x205: return "kimlik dogrulama hatasi";
    case 0x206: return "eslesme anahtari yok";
    case 0x222: return "LL yanit zaman asimi";
    case 0x23B: return "kabul edilemez parametre";
    default: return "diger";
  }
}

int gapEvent(ble_gap_event *e, void *) {
  switch (e->type) {
    case BLE_GAP_EVENT_CONNECT:
      logEv("BLE baglanti %s (durum %d)", e->connect.status == 0 ? "kuruldu" : "basarisiz", e->connect.status);
      break;
    case BLE_GAP_EVENT_DISCONNECT:
      logEv("BLE koptu: 0x%03X %s", e->disconnect.reason, discText(e->disconnect.reason));
      break;
    case BLE_GAP_EVENT_ENC_CHANGE:
      logEv("BLE sifreleme %s (%d)", e->enc_change.status == 0 ? "tamam" : "HATA", e->enc_change.status);
      break;
    case BLE_GAP_EVENT_SUBSCRIBE:
      logEv("Bildirim aboneligi: oznitelik %d -> %s", e->subscribe.attr_handle, e->subscribe.cur_notify ? "acik" : "kapali");
      break;
    case BLE_GAP_EVENT_CONN_UPDATE: {
      ble_gap_conn_desc d;
      if (ble_gap_conn_find(e->conn_update.conn_handle, &d) == 0)
        logEv("Baglanti ayari: aralik %u ms, zaman asimi %u ms", d.conn_itvl * 5 / 4, d.supervision_timeout * 10);
      break;
    }
    case BLE_GAP_EVENT_REPEAT_PAIRING:
      logEv("Bilgisayar yeniden eslesmek istedi");
      break;
    default: break;
  }
  return 0;
}

void bleSetup() {
  NimBLEDevice::init(DEVICE_NAME);
  NimBLEDevice::setCustomGapHandler(gapEvent);
  NimBLEDevice::setSecurityAuth(true, false, true);
  NimBLEDevice::setSecurityIOCap(BLE_HS_IO_NO_INPUT_OUTPUT);
  bleServer = NimBLEDevice::createServer();
  bleServer->setCallbacks(new ServerCb());
  hid = new NimBLEHIDDevice(bleServer);
  inKb = hid->inputReport(1);
  inRel = hid->inputReport(2);
  inAbs = hid->inputReport(3);
  inPen = hid->inputReport(4);
  outKb = hid->outputReport(1);
  hid->manufacturer()->setValue(std::string("ViRTuS"));
  hid->pnp(0x02, 0xE502, 0xA111, 0x0210);
  hid->hidInfo(0x00, 0x01);
  hid->reportMap((uint8_t *)REPORT_MAP, sizeof(REPORT_MAP));
  hid->startServices();
  hid->setBatteryLevel(100);
  NimBLEAdvertising *adv = bleServer->getAdvertising();
  adv->setAppearance(HID_KEYBOARD);
  adv->addServiceUUID(hid->hidService()->getUUID());
  adv->setScanResponse(true);
  adv->start();
}

void clearInputState();

/** Bağlantı durumunu gerçek bağlantı sayısından tutar; kimse bağlı değilse reklamın açık olduğundan emin olur. */
void bleWatch() {
  static unsigned long last = 0;
  if (millis() - last < 500) return;
  last = millis();
  bool c = bleServer->getConnectedCount() > 0;
  bleConnected = c;
  static unsigned long noSubSince = 0, downSince = 0;
  if (c) {
    downSince = 0;
    // Bağlı ama bilgisayar klavye bildirimlerine abone değilse tuşlar gitmez: 20 sn sürerse bağlantıyı yenile.
    if (inKb->getSubscribedCount() == 0) {
      if (!noSubSince) noSubSince = millis();
      else if (millis() - noSubSince > 20000) {
        logEv("Bagli ama klavye bildirimi kapali; baglanti yenileniyor");
        for (uint16_t h : bleServer->getPeerDevices()) bleServer->disconnect(h);
        noSubSince = 0;
      }
    } else noSubSince = 0;
  } else {
    noSubSince = 0;
    if (connH != 0xFFFF) { connH = 0xFFFF; clearInputState(); }  // bağlantı düştü: yeniden bağlanınca eski basılı tuş kalmasın
    if (!downSince) downSince = millis();
    NimBLEAdvertising *adv = NimBLEDevice::getAdvertising();
    if (!adv->isAdvertising()) { NimBLEDevice::startAdvertising(); logEv("Reklam yeniden baslatildi"); }
    // Uzun süre kimse bağlanmazsa reklamı tazele.
    if (millis() - downSince > 60000) { adv->stop(); adv->start(); downSince = millis(); }
  }
}

void bleReset() {
  logEv("Bluetooth elle yenilendi");
  for (uint16_t h : bleServer->getPeerDevices()) bleServer->disconnect(h);
  NimBLEDevice::getAdvertising()->stop();
  NimBLEDevice::startAdvertising();
}

uint8_t keyCount[256];
uint8_t modCount[8];
uint8_t mouseButtons = 0;
bool pointerAbs = false;
uint16_t absX = 16383, absY = 16383;

/** Tuşlar her zaman Bluetooth ile gider. */
bool outputReady() { return bleConnected; }

/** Raporu bildirim olarak gönderir. Bluetooth gönderim tamponu doluysa (Wi-Fi ile radyo paylaşımında olur)
 *  raporu sessizce kaybetmek yerine kısa aralıklarla yeniden dener. */
bool notifyRaw(NimBLECharacteristic *c, const uint8_t *d, size_t n) {
  c->setValue(d, n);
  if (!bleConnected || connH == 0xFFFF) return false;
  for (int i = 0; i < 40; i++) {
    struct os_mbuf *om = ble_hs_mbuf_from_flat(d, n);
    if (om) {
      int rc = ble_gattc_notify_custom(connH, c->getHandle(), om);  // om her durumda tüketilir
      if (rc == 0) return true;
      if (rc != BLE_HS_ENOMEM && rc != BLE_HS_EBUSY) break;
    }
    notifyRetries++;
    delay(5);
  }
  notifyFails++;
  return false;
}

bool kbEmptySent = true;          // son gönderilen klavye raporu boş muydu
unsigned long kbEmptyAt = 0;      // boş rapor zamanı (tekrar gönderim için)
uint8_t kbRefresh = 0;            // boş raporun kaç kez daha yineleneceği

bool sendKb() {
  uint8_t r[8] = {0};
  for (int b = 0; b < 8; b++) if (modCount[b]) r[0] |= (1 << b);
  int n = 0;
  for (int u = 1; u < 256 && n < 6; u++) if (keyCount[u]) r[2 + n++] = (uint8_t)u;
  bool empty = r[0] == 0 && n == 0;
  bool ok = notifyRaw(inKb, r, 8);
  // Tüm tuşlar bırakıldıysa "bırak" raporunu kısa süre sonra birkaç kez yinele: biri kaybolsa bile
  // Windows tuşu basılı sanıp otomatik tekrar (zzzz...) yapmaz.
  if (empty) { kbEmptySent = true; kbEmptyAt = millis(); kbRefresh = 3; }
  else { kbEmptySent = false; kbRefresh = 0; }
  return ok;
}

bool sendRel(int dx, int dy, int wheel, int pan) {
  uint8_t r[5] = {(uint8_t)(pointerAbs ? 0 : mouseButtons), (uint8_t)(int8_t)dx, (uint8_t)(int8_t)dy,
                  (uint8_t)(int8_t)wheel, (uint8_t)(int8_t)pan};
  bool ok = false;
  ok = notifyRaw(inRel, r, 5);
  return ok;
}

bool sendAbs(int wheel) {
  uint8_t r[6] = {(uint8_t)(pointerAbs ? mouseButtons : 0), (uint8_t)(absX & 0xFF), (uint8_t)(absX >> 8),
                  (uint8_t)(absY & 0xFF), (uint8_t)(absY >> 8), (uint8_t)(int8_t)wheel};
  bool ok = false;
  ok = notifyRaw(inAbs, r, 6);
  return ok;
}

/** Kalem raporu: bit0 uç, bit3 menzilde. */
bool sendPen(bool inRange, bool tip, uint16_t x, uint16_t y) {
  bool ok = false;
  if (bleConnected) {
    uint8_t bits = (tip ? 0x01 : 0) | (inRange ? 0x08 : 0);
    uint8_t r[6] = {bits, (uint8_t)(x & 0xFF), (uint8_t)(x >> 8), (uint8_t)(y & 0xFF), (uint8_t)(y >> 8), (uint8_t)(tip ? 128 : 0)};
    ok = notifyRaw(inPen, r, 6);
  }
  return ok;
}

bool press(uint8_t usage, uint8_t mods) {
  if (usage && keyCount[usage] < 255) keyCount[usage]++;
  for (int b = 0; b < 8; b++) if ((mods >> b) & 1) modCount[b]++;
  return sendKb();
}

bool release(uint8_t usage, uint8_t mods) {
  if (usage && keyCount[usage]) keyCount[usage]--;
  for (int b = 0; b < 8; b++) if (((mods >> b) & 1) && modCount[b]) modCount[b]--;
  return sendKb();
}

void switchPointer(bool toAbs) {
  if (pointerAbs == toAbs) return;
  uint8_t held = mouseButtons;
  if (held) { mouseButtons = 0; if (pointerAbs) sendAbs(0); else sendRel(0, 0, 0, 0); mouseButtons = held; }
  pointerAbs = toAbs;
}

bool mouseMove(int dx, int dy, int wheel = 0, int pan = 0) {
  switchPointer(false);
  bool ok = true;
  do {
    int cx = constrain(dx, -127, 127), cy = constrain(dy, -127, 127);
    int cw = constrain(wheel, -127, 127), cp = constrain(pan, -127, 127);
    ok = sendRel(cx, cy, cw, cp) && ok;
    dx -= cx; dy -= cy; wheel -= cw; pan -= cp;
    if (dx || dy || wheel || pan) delay(8);
  } while (dx || dy || wheel || pan);
  return ok;
}

/** İmleci mutlak konuma götürür. Kalem kipinde kalem o noktada havada gezinir, sonra menzilden çıkar;
 *  imleç orada kalır ve tıklamalar göreli fare tuşlarıyla yapılır. */
bool mouseAbs(int x, int y) {
  absX = constrain(x, 0, 32767);
  absY = constrain(y, 0, 32767);
  if (cfg.absMode == 1) { switchPointer(true); return sendAbs(0); }
  switchPointer(false);
  bool ok = sendPen(true, false, absX, absY);
  delay(12);
  ok = sendPen(true, false, absX, absY) && ok;
  delay(12);
  return sendPen(false, false, absX, absY) && ok;
}

/** Sürükleme sırasında kalemi menzilde tutarak hareket ettirir. */
bool penHover(int x, int y) {
  absX = constrain(x, 0, 32767);
  absY = constrain(y, 0, 32767);
  if (cfg.absMode == 1) { switchPointer(true); return sendAbs(0); }
  return sendPen(true, false, absX, absY);
}

bool mouseButton(uint8_t mask, bool down) {
  mouseButtons = down ? (mouseButtons | mask) : (mouseButtons & ~mask);
  return pointerAbs ? sendAbs(0) : sendRel(0, 0, 0, 0);
}

/** Yalnız iç durumu sıfırlar (rapor göndermez). */
void clearInputState() {
  memset(keyCount, 0, sizeof(keyCount));
  memset(modCount, 0, sizeof(modCount));
  mouseButtons = 0;
  kbRefresh = 0;
}

bool anyKeyHeld() {
  for (int b = 0; b < 8; b++) if (modCount[b]) return true;
  for (int u = 1; u < 256; u++) if (keyCount[u]) return true;
  return false;
}

void releaseAll();

/** Takılı tuş koruması: boş raporu 60/250/1000 ms sonra yineler; DOWN ile basılı tutulan tuş
 *  30 sn boyunca hiç komut gelmezse kendiliğinden bırakılır. */
void kbGuard() {
  if (!bleConnected) return;
  if (kbEmptySent && kbRefresh) {
    static const uint16_t at[3] = {1000, 250, 60};
    if (millis() - kbEmptyAt >= at[kbRefresh - 1]) {
      uint8_t r[8] = {0};
      notifyRaw(inKb, r, 8);
      kbRefresh--;
    }
  }
  if ((anyKeyHeld() || mouseButtons) && millis() - lastCmdMs > 30000) {
    logEv("30 sn komut gelmedi, basili tuslar birakildi");
    releaseAll();
  }
}

void releaseAll() {
  memset(keyCount, 0, sizeof(keyCount));
  memset(modCount, 0, sizeof(modCount));
  sendKb();
  mouseButtons = 0;
  sendRel(0, 0, 0, 0);
  sendAbs(0);
  sendPen(false, false, absX, absY);
}

// ---------------- Tuş adları ve karakterler ----------------
enum : uint8_t { LCTRL = 0x01, LSHIFT = 0x02, LALT = 0x04, LGUI = 0x08, RCTRL = 0x10, RSHIFT = 0x20, RALT = 0x40, RGUI = 0x80 };

struct NameU { const char *n; uint8_t u; };
static const NameU MODS[] = {
  {"CTRL", LCTRL}, {"LCTRL", LCTRL}, {"CONTROL", LCTRL}, {"RCTRL", RCTRL},
  {"SHIFT", LSHIFT}, {"LSHIFT", LSHIFT}, {"RSHIFT", RSHIFT},
  {"ALT", LALT}, {"LALT", LALT}, {"RALT", RALT}, {"ALTGR", RALT},
  {"WIN", LGUI}, {"LWIN", LGUI}, {"GUI", LGUI}, {"META", LGUI}, {"CMD", LGUI}, {"SUPER", LGUI}, {"RWIN", RGUI},
};
static const NameU KEYS[] = {
  {"ENTER", 0x28}, {"RETURN", 0x28}, {"ESC", 0x29}, {"ESCAPE", 0x29}, {"BACKSPACE", 0x2A}, {"BKSP", 0x2A},
  {"TAB", 0x2B}, {"SPACE", 0x2C}, {"MINUS", 0x2D}, {"EQUAL", 0x2E}, {"LBRACKET", 0x2F}, {"RBRACKET", 0x30},
  {"BACKSLASH", 0x31}, {"SEMICOLON", 0x33}, {"QUOTE", 0x34}, {"GRAVE", 0x35}, {"COMMA", 0x36},
  {"PERIOD", 0x37}, {"DOT", 0x37}, {"SLASH", 0x38}, {"NONUSBACKSLASH", 0x64}, {"CAPSLOCK", 0x39},
  {"PRINTSCREEN", 0x46}, {"PRTSC", 0x46}, {"SCROLLLOCK", 0x47}, {"PAUSE", 0x48}, {"INSERT", 0x49}, {"INS", 0x49},
  {"HOME", 0x4A}, {"PAGEUP", 0x4B}, {"PGUP", 0x4B}, {"DELETE", 0x4C}, {"DEL", 0x4C}, {"END", 0x4D},
  {"PAGEDOWN", 0x4E}, {"PGDN", 0x4E}, {"RIGHT", 0x4F}, {"LEFT", 0x50}, {"DOWN", 0x51}, {"UP", 0x52},
  {"NUMLOCK", 0x53}, {"KPSLASH", 0x54}, {"KPSTAR", 0x55}, {"KPMINUS", 0x56}, {"KPPLUS", 0x57}, {"KPENTER", 0x58},
  {"KP0", 0x62}, {"NUM0", 0x62}, {"KPDOT", 0x63}, {"MENU", 0x65}, {"APP", 0x65}, {"APPLICATION", 0x65},
};

int lookup(const NameU *t, size_t n, const String &s) {
  for (size_t i = 0; i < n; i++) if (s == t[i].n) return t[i].u;
  return -1;
}

int keyByName(const String &up) {
  if (up.length() == 1) {
    char c = up[0];
    if (c >= 'A' && c <= 'Z') return 0x04 + (c - 'A');
    if (c >= '1' && c <= '9') return 0x1E + (c - '1');
    if (c == '0') return 0x27;
  }
  if (up.length() >= 2 && up[0] == 'F') {
    int n = up.substring(1).toInt();
    if (n >= 1 && n <= 12 && String(n) == up.substring(1)) return 0x39 + n;
    if (n >= 13 && n <= 24 && String(n) == up.substring(1)) return 0x68 + n - 13;
  }
  if ((up.startsWith("KP") || up.startsWith("NUM")) && up.length() <= 4) {
    String d = up.startsWith("KP") ? up.substring(2) : up.substring(3);
    if (d.length() == 1 && d[0] >= '1' && d[0] <= '9') return 0x58 + (d[0] - '0');
  }
  return lookup(KEYS, sizeof(KEYS) / sizeof(KEYS[0]), up);
}

struct Stroke { uint8_t u; uint8_t m; };

bool charStroke(uint32_t c, Stroke &s) {
  s.m = 0;
  if (c == '\n') { s.u = 0x28; return true; }
  if (c == '\t') { s.u = 0x2B; return true; }
  if (c == ' ') { s.u = 0x2C; return true; }
  if (c >= '0' && c <= '9') { s.u = c == '0' ? 0x27 : 0x1E + (c - '1'); return true; }
  if (cfg.layoutTR) {
    if (c == 'i') { s.u = 0x34; return true; }
    if (c == 0x130) { s.u = 0x34; s.m = LSHIFT; return true; }   // İ
    if (c == 0x131) { s.u = 0x0C; return true; }                 // ı
    if (c == 'I') { s.u = 0x0C; s.m = LSHIFT; return true; }
    if (c >= 'a' && c <= 'z') { s.u = 0x04 + (c - 'a'); return true; }
    if (c >= 'A' && c <= 'Z') { s.u = 0x04 + (c - 'A'); s.m = LSHIFT; return true; }
    struct M { uint32_t c; uint8_t u; uint8_t m; };
    static const M T[] = {
      {0x11F, 0x2F, 0}, {0x11E, 0x2F, LSHIFT}, {0xFC, 0x30, 0}, {0xDC, 0x30, LSHIFT}, {0x15F, 0x33, 0}, {0x15E, 0x33, LSHIFT},
      {0xF6, 0x36, 0}, {0xD6, 0x36, LSHIFT}, {0xE7, 0x37, 0}, {0xC7, 0x37, LSHIFT},
      {'!', 0x1E, LSHIFT}, {'\'', 0x1F, LSHIFT}, {'^', 0x20, LSHIFT}, {'+', 0x21, LSHIFT}, {'%', 0x22, LSHIFT},
      {'&', 0x23, LSHIFT}, {'/', 0x24, LSHIFT}, {'(', 0x25, LSHIFT}, {')', 0x26, LSHIFT}, {'=', 0x27, LSHIFT},
      {'"', 0x35, 0}, {0xE9, 0x35, LSHIFT}, {'*', 0x2D, 0}, {'?', 0x2D, LSHIFT}, {'\\', 0x2D, RALT},
      {'-', 0x2E, 0}, {'_', 0x2E, LSHIFT}, {'|', 0x2E, RALT}, {',', 0x31, 0}, {';', 0x31, LSHIFT}, {'`', 0x31, RALT},
      {'.', 0x38, 0}, {':', 0x38, LSHIFT}, {'<', 0x64, 0}, {'>', 0x64, LSHIFT},
      {'@', 0x14, RALT}, {0x20AC, 0x08, RALT}, {0xA3, 0x1F, RALT}, {'#', 0x20, RALT}, {'$', 0x21, RALT}, {0xBD, 0x22, RALT},
      {'{', 0x24, RALT}, {'[', 0x25, RALT}, {']', 0x26, RALT}, {'}', 0x27, RALT}, {'~', 0x30, RALT},
    };
    for (auto &t : T) if (t.c == c) { s.u = t.u; s.m = t.m; return true; }
    return false;
  }
  if (c >= 'a' && c <= 'z') { s.u = 0x04 + (c - 'a'); return true; }
  if (c >= 'A' && c <= 'Z') { s.u = 0x04 + (c - 'A'); s.m = LSHIFT; return true; }
  const char *sh = "!@#$%^&*()";
  for (int i = 0; i < 10; i++) if ((uint32_t)sh[i] == c) { s.u = 0x1E + i; s.m = LSHIFT; return true; }
  struct M { char c; uint8_t u; uint8_t m; };
  static const M U[] = {
    {'-', 0x2D, 0}, {'=', 0x2E, 0}, {'[', 0x2F, 0}, {']', 0x30, 0}, {'\\', 0x31, 0}, {';', 0x33, 0}, {'\'', 0x34, 0},
    {'`', 0x35, 0}, {',', 0x36, 0}, {'.', 0x37, 0}, {'/', 0x38, 0},
    {'_', 0x2D, LSHIFT}, {'+', 0x2E, LSHIFT}, {'{', 0x2F, LSHIFT}, {'}', 0x30, LSHIFT}, {'|', 0x31, LSHIFT},
    {':', 0x33, LSHIFT}, {'"', 0x34, LSHIFT}, {'~', 0x35, LSHIFT}, {'<', 0x36, LSHIFT}, {'>', 0x37, LSHIFT}, {'?', 0x38, LSHIFT},
  };
  for (auto &t : U) if ((uint32_t)(uint8_t)t.c == c) { s.u = t.u; s.m = t.m; return true; }
  return false;
}

std::vector<uint32_t> utf8(const String &s) {
  std::vector<uint32_t> out;
  const uint8_t *p = (const uint8_t *)s.c_str();
  size_t n = s.length(), i = 0;
  while (i < n) {
    uint8_t b = p[i];
    uint32_t cp; int extra;
    if (b < 0x80) { cp = b; extra = 0; }
    else if ((b & 0xE0) == 0xC0) { cp = b & 0x1F; extra = 1; }
    else if ((b & 0xF0) == 0xE0) { cp = b & 0x0F; extra = 2; }
    else { cp = b & 0x07; extra = 3; }
    i++;
    for (int k = 0; k < extra && i < n; k++, i++) cp = (cp << 6) | (p[i] & 0x3F);
    out.push_back(cp);
  }
  return out;
}

bool parseCombo(const String &text, Stroke &s) {
  s.u = 0; s.m = 0;
  std::vector<String> parts;
  if (text == "+") parts.push_back("+");
  else {
    int start = 0;
    for (int i = 0; i <= (int)text.length(); i++) {
      if (i == (int)text.length() || text[i] == '+') {
        if (i > start) parts.push_back(text.substring(start, i));
        start = i + 1;
      }
    }
  }
  if (parts.empty()) return false;
  for (size_t i = 0; i < parts.size(); i++) {
    String raw = parts[i], up = raw; up.toUpperCase();
    int m = lookup(MODS, sizeof(MODS) / sizeof(MODS[0]), up);
    if (m >= 0) { s.m |= m; continue; }
    if (s.u || i != parts.size() - 1) return false;
    if (up.startsWith("0X")) {
      long v = strtol(up.c_str() + 2, nullptr, 16);
      if (v < 1 || v > 0xE7) return false;
      s.u = v; continue;
    }
    std::vector<uint32_t> cps = utf8(raw);
    if (cps.size() == 1 && raw.length() >= 1 && !(cps[0] >= 'a' && cps[0] <= 'z') && !(cps[0] >= 'A' && cps[0] <= 'Z') &&
        !(cps[0] >= '0' && cps[0] <= '9')) {
      Stroke c;
      if (!charStroke(cps[0], c)) return false;
      s.u = c.u; s.m |= c.m; continue;
    }
    int k = keyByName(up);
    if (k < 0) return false;
    s.u = k;
  }
  return true;
}

// ---------------- Komut protokolü ----------------
struct Ctx { int code = 0; String msg; bool quit = false; };
#define FAIL(c, m) do { ctx.code = (c); ctx.msg = (m); return String(); } while (0)

std::vector<String> split(const String &s) {
  std::vector<String> v;
  int i = 0, n = s.length();
  while (i < n) {
    while (i < n && isspace((unsigned char)s[i])) i++;
    int st = i;
    while (i < n && !isspace((unsigned char)s[i])) i++;
    if (i > st) v.push_back(s.substring(st, i));
  }
  return v;
}

bool argInt(const std::vector<String> &a, size_t i, long lo, long hi, long &out, Ctx &ctx) {
  if (i >= a.size()) { ctx.code = 400; ctx.msg = "eksik sayi (arguman " + String(i + 1) + ")"; return false; }
  char *end;
  long v = strtol(a[i].c_str(), &end, 10);
  if (*end || a[i].length() == 0) { ctx.code = 400; ctx.msg = "sayi degil: " + a[i]; return false; }
  if (v < lo || v > hi) { ctx.code = 400; ctx.msg = "aralik disi: " + String(v) + " (" + String(lo) + ".." + String(hi) + ")"; return false; }
  out = v;
  return true;
}

bool px(const std::vector<String> &a, size_t i, int size, long &out, Ctx &ctx) {
  long v;
  if (!argInt(a, i, 0, size - 1, v, ctx)) return false;
  out = size <= 1 ? 0 : (v * 32767 + (size - 1) / 2) / (size - 1);
  return true;
}

size_t buttonArg(const std::vector<String> &a, uint8_t &btn) {
  btn = 1;
  if (a.empty()) return 0;
  String u = a[0]; u.toUpperCase();
  if (u == "LEFT" || u == "L") btn = 1;
  else if (u == "RIGHT" || u == "R") btn = 2;
  else if (u == "MIDDLE" || u == "M") btn = 4;
  else if (u == "BACK" || u == "X1") btn = 8;
  else if (u == "FORWARD" || u == "X2") btn = 16;
  else return 0;
  return 1;
}

String unescape(const String &s) {
  String o;
  for (size_t i = 0; i < s.length(); i++) {
    char c = s[i];
    if (c == '\\' && i + 1 < s.length()) {
      char d = s[i + 1];
      if (d == 'n') { o += '\n'; i++; continue; }
      if (d == 't') { o += '\t'; i++; continue; }
      if (d == '\\') { o += '\\'; i++; continue; }
    }
    o += c;
  }
  return o;
}

String resetReason() {
  switch (esp_reset_reason()) {
    case ESP_RST_POWERON: return "guc_acildi";
    case ESP_RST_SW: return bootCause.length() ? "yazilim(" + bootCause + ")" : String("yazilim");
    case ESP_RST_PANIC: return "cokme";
    case ESP_RST_INT_WDT: case ESP_RST_TASK_WDT: case ESP_RST_WDT: return "bekci(watchdog)";
    case ESP_RST_BROWNOUT: return "dusuk_voltaj";
    case ESP_RST_EXT: return "harici";
    case ESP_RST_DEEPSLEEP: return "uyku";
    default: return "bilinmiyor";
  }
}

String uptimeStr() {
  unsigned long s = millis() / 1000;
  char b[32];
  snprintf(b, sizeof(b), "%lug%02luh%02lum", s / 86400, (s / 3600) % 24, (s / 60) % 60);
  return b;
}

String statusLine() {
  String s = "connected=" + String(outputReady() ? 1 : 0) + " state=" + (outputReady() ? "CONNECTED" : "READY") +
             " host=- screen=" + String(cfg.screenW) + "x" + String(cfg.screenH) +
             " layout=" + (cfg.layoutTR ? "TR_Q" : "US") + " typedelay=" + String(cfg.typeDelay) + " absmode=" + (cfg.absMode ? "MOUSE" : "PEN") +
             " macros_running=0 version=" FW_VERSION " device=esp32 ip=" +
             (WiFi.status() == WL_CONNECTED ? WiFi.localIP().toString() : String("-")) +
             " uptime=" + uptimeStr() + " heap=" + String(ESP.getFreeHeap()) + " minheap=" + String(ESP.getMinFreeHeap()) +
             " rssi=" + String(WiFi.RSSI()) + " wifidrops=" + String(wifiDrops) + " wifireason=" + String(lastDiscReason) + " bledrops=" + String(bleDrops) + " notifyfail=" + String(notifyFails) + " notifyretry=" + String(notifyRetries) + " kbsub=" + String(inKb->getSubscribedCount()) +
             " listen_usb=" + (cfg.usbCmd ? "on" : "off") + " listen_wifi=" + (cfg.wifiCmd ? "on" : "off") +
             " reset=" + resetReason();
  return s;
}

#define SEND(x) do { if (!(x)) FAIL(500, "rapor gonderilemedi"); } while (0)

String exec(String line, Ctx &ctx) {
  int sp = line.indexOf(' ');
  String cmd = sp < 0 ? line : line.substring(0, sp);
  cmd.toUpperCase();
  String rest = sp < 0 ? String() : line.substring(sp + 1);
  std::vector<String> a = split(rest);
  long v1, v2, v3, v4, v5;

  if (cmd == "AUTH") return "AUTHENTICATED";
  if (cmd == "PING") return "PONG";
  if (cmd == "QUIT" || cmd == "EXIT" || cmd == "BYE") { ctx.quit = true; return "BYE"; }
  if (cmd == "HELP") return "PING STATUS HELP QUIT | KEY DOWN UP RELEASEALL TYPE TYPEDELAY LAYOUT LISTEN | ABSMODE MOVE MOVEN MOVEREL CLICK DCLICK MDOWN MUP DRAG SCROLL HSCROLL SCREEN | WAIT";
  if (cmd == "STATUS") return statusLine();
  if (cmd == "SCREEN") {
    if (a.empty()) return String(cfg.screenW) + " " + String(cfg.screenH);
    if (!argInt(a, 0, 1, 20000, v1, ctx) || !argInt(a, 1, 1, 20000, v2, ctx)) return String();
    cfg.screenW = v1; cfg.screenH = v2; saveSettings();
    return String(v1) + " " + String(v2);
  }
  if (cmd == "TYPEDELAY") {
    if (a.empty()) return String(cfg.typeDelay);
    if (!argInt(a, 0, 0, 1000, v1, ctx)) return String();
    cfg.typeDelay = v1; saveSettings();
    return String(v1);
  }
  if (cmd == "LAYOUT") {
    if (!a.empty()) {
      String u = a[0]; u.toUpperCase();
      if (u == "TR_Q" || u == "TR") cfg.layoutTR = true;
      else if (u == "US") cfg.layoutTR = false;
      else FAIL(400, "LAYOUT TR_Q|US");
      saveSettings();
    }
    return cfg.layoutTR ? "TR_Q" : "US";
  }
  if (cmd == "ABSMODE") {
    if (!a.empty()) {
      String u = a[0]; u.toUpperCase();
      if (u == "PEN") cfg.absMode = 0;
      else if (u == "MOUSE") cfg.absMode = 1;
      else FAIL(400, "ABSMODE PEN|MOUSE");
      saveSettings();
    }
    return cfg.absMode ? "MOUSE" : "PEN";
  }
  if (cmd == "LISTEN") {
    if (a.size() >= 2) {
      String w = a[0], v = a[1]; w.toUpperCase(); v.toUpperCase();
      bool on = v == "ON" || v == "1";
      if (w == "USB") cfg.usbCmd = on; else if (w == "WIFI") cfg.wifiCmd = on; else FAIL(400, "LISTEN USB|WIFI ON|OFF");
      if (!on) releaseAll();
      saveSettings();
    }
    return String("usb=") + (cfg.usbCmd ? "on" : "off") + " wifi=" + (cfg.wifiCmd ? "on" : "off");
  }
  if (cmd == "WAIT" || cmd == "SLEEP") {
    if (!argInt(a, 0, 0, 60000, v1, ctx)) return String();
    pause(v1);
    return String();
  }
  if (cmd == "MACRO" || cmd == "LIST") {
    String sub = a.empty() ? String("LIST") : a[0];
    sub.toUpperCase();
    if (cmd == "LIST" || sub == "LIST") return String();
    if (sub == "STOPALL" || sub == "STOP") return String();
    FAIL(404, "ESP32 surumunde kayitli makro yok");
  }

  if (!outputReady()) FAIL(503, "bilgisayara bagli degil (Bluetooth)");

  if (cmd == "KEY" || cmd == "TAP" || cmd == "PRESS") {
    Stroke s;
    if (a.empty()) FAIL(400, "tus gerekli");
    if (!parseCombo(a[0], s)) FAIL(404, "bilinmeyen tus: " + a[0]);
    long hold = 60;
    if (a.size() > 1 && !argInt(a, 1, 1, 10000, hold, ctx)) return String();
    // Basma gönderilemese bile bırakma her zaman yapılır; yarıda kalan basış tuşu takılı bırakmaz.
    bool ok = press(s.u, s.m);
    pause(max(30L, hold));
    ok = release(s.u, s.m) && ok;
    SEND(ok);
    return String();
  }
  if (cmd == "DOWN" || cmd == "KEYDOWN" || cmd == "UP" || cmd == "KEYUP") {
    Stroke s;
    if (a.empty()) FAIL(400, "tus gerekli");
    if (!parseCombo(a[0], s)) FAIL(404, "bilinmeyen tus: " + a[0]);
    if (cmd == "DOWN" || cmd == "KEYDOWN") SEND(press(s.u, s.m)); else SEND(release(s.u, s.m));
    return String();
  }
  if (cmd == "RELEASEALL" || cmd == "RELEASE") { releaseAll(); return String(); }
  if (cmd == "TYPE" || cmd == "TEXT") {
    String text = unescape(rest);
    if (text.length() == 0) FAIL(400, "yazilacak metin yok");
    std::vector<uint32_t> cps = utf8(text);
    std::vector<Stroke> st;
    for (uint32_t c : cps) {
      Stroke s;
      if (!charStroke(c, s)) FAIL(422, "bu duzende yazilamayan karakter");
      st.push_back(s);
    }
    bool ok = true;
    for (auto &s : st) {
      // Normal insan yazışı: tuş ~35 ms basılı, ardından TYPEDELAY kadar ara (en az 25 ms).
      bool p = press(s.u, s.m);
      pause(35);
      bool r = release(s.u, s.m);  // basma gitmese bile bırakılır
      ok = ok && p && r;
      pause(max(25, cfg.typeDelay));
      feedWdt();
      if (!ok) break;
    }
    SEND(ok);
    return String(st.size());
  }
  if (cmd == "MOVE") {
    if (!px(a, 0, cfg.screenW, v1, ctx) || !px(a, 1, cfg.screenH, v2, ctx)) return String();
    SEND(mouseAbs(v1, v2)); return String();
  }
  if (cmd == "MOVEN") {
    if (!argInt(a, 0, 0, 32767, v1, ctx) || !argInt(a, 1, 0, 32767, v2, ctx)) return String();
    SEND(mouseAbs(v1, v2)); return String();
  }
  if (cmd == "MOVEREL" || cmd == "MOUSEMOVE") {
    if (!argInt(a, 0, -32767, 32767, v1, ctx) || !argInt(a, 1, -32767, 32767, v2, ctx)) return String();
    SEND(mouseMove(v1, v2)); return String();
  }
  if (cmd == "CLICK" || cmd == "DCLICK" || cmd == "DOUBLECLICK") {
    uint8_t btn; size_t i = buttonArg(a, btn);
    if (a.size() >= i + 2) {
      if (!px(a, i, cfg.screenW, v1, ctx) || !px(a, i + 1, cfg.screenH, v2, ctx)) return String();
      SEND(mouseAbs(v1, v2));
      delay(15);
    }
    int times = cmd == "CLICK" ? 1 : 2;
    for (int n = 0; n < times; n++) {
      if (n) delay(80);
      SEND(mouseButton(btn, true)); delay(40); SEND(mouseButton(btn, false));
    }
    return String();
  }
  if (cmd == "MDOWN" || cmd == "MOUSEDOWN" || cmd == "MUP" || cmd == "MOUSEUP") {
    uint8_t btn; buttonArg(a, btn);
    SEND(mouseButton(btn, cmd == "MDOWN" || cmd == "MOUSEDOWN"));
    return String();
  }
  if (cmd == "DRAG") {
    uint8_t btn; size_t i = buttonArg(a, btn);
    if (!px(a, i, cfg.screenW, v1, ctx) || !px(a, i + 1, cfg.screenH, v2, ctx) ||
        !px(a, i + 2, cfg.screenW, v3, ctx) || !px(a, i + 3, cfg.screenH, v4, ctx)) return String();
    v5 = 300;
    if (a.size() > i + 4 && !argInt(a, i + 4, 0, 60000, v5, ctx)) return String();
    SEND(mouseAbs(v1, v2)); delay(30);
    SEND(mouseButton(btn, true)); delay(30);
    long steps = constrain(v5 / 15, 1, 1000);
    for (long k = 1; k <= steps; k++) {
      SEND(penHover(v1 + (v3 - v1) * k / steps, v2 + (v4 - v2) * k / steps));
      pause(max(1L, v5 / steps));
    }
    SEND(mouseButton(btn, false));
    if (cfg.absMode == 0) sendPen(false, false, absX, absY);
    return String();
  }
  if (cmd == "SCROLL" || cmd == "WHEEL") {
    if (!argInt(a, 0, -10000, 10000, v1, ctx)) return String();
    SEND(mouseMove(0, 0, v1)); return String();
  }
  if (cmd == "HSCROLL") {
    if (!argInt(a, 0, -10000, 10000, v1, ctx)) return String();
    SEND(mouseMove(0, 0, 0, v1)); return String();
  }
  FAIL(400, "bilinmeyen komut: " + cmd + " (HELP)");
}

/** Bir satırı çalıştırır; yanıt satırını döner (boş/yorum satırında boş String). */
String handleLine(String line, bool &quit) {
  line.trim();
  if (line.length() == 0 || line.startsWith("//")) return String();
  String tag;
  if (line[0] == '#') {
    int sp = line.indexOf(' ');
    tag = (sp < 0 ? line : line.substring(0, sp)) + " ";
    line = sp < 0 ? String() : line.substring(sp + 1);
    line.trim();
    if (line.length() == 0) return tag + "ERR 400 bos komut";
  }
  Ctx ctx;
  lastCmdMs = millis();
  String r = exec(line, ctx);
  lastCmdMs = millis();
  if (ctx.quit) quit = true;
  if (ctx.code) return tag + "ERR " + String(ctx.code) + " " + ctx.msg;
  return tag + (r.length() ? "OK " + r : String("OK"));
}

String greeting() { return "MACROBLUE " FW_VERSION " READY"; }

// ---------------- Wi-Fi, web sayfası, mDNS ----------------
WebServer web(80);
DNSServer dns;
bool apMode = false, mdnsStarted = false, everConnected = false;
unsigned long wifiStart = 0, lastUp = 0, lastRetry = 0, downSince = 0;
bool wasUp = false;
IPAddress lastIp;
WiFiServer *tcp = nullptr;
WiFiClient clients[4];
String clientBuf[4];
unsigned long clientSeen[4];

String htmlEsc(const String &s) {
  String o;
  for (size_t i = 0; i < s.length(); i++) { char c = s[i]; if (c == '<') o += "&lt;"; else if (c == '&') o += "&amp;"; else if (c == '"') o += "&quot;"; else o += c; }
  return o;
}

void handleRoot() {
  String ip = WiFi.status() == WL_CONNECTED ? WiFi.localIP().toString() : String("-");
  String h = F("<!doctype html><html lang=tr><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"
               "<title>MaCRoBLue ESP32</title><style>body{font-family:sans-serif;max-width:480px;margin:20px auto;padding:0 12px}"
               "input,select{width:100%;padding:8px;margin:4px 0 12px;box-sizing:border-box}button{padding:10px 16px}"
               ".k{background:#eef;padding:10px;border-radius:8px}</style><h2>MaCRoBLue ESP32</h2><div class=k>");
  String ble = bleConnected ? (inKb->getSubscribedCount() ? String("bağlı, tuşlar gidiyor") : String("bağlı ama bilgisayar tuşları dinlemiyor"))
                            : String("bağlantı bekleniyor");
  h += "Sürüm: " FW_VERSION "<br>Bilgisayar (BLE): <b>" + ble + "</b>" +
       "<br>Wi-Fi: " + (WiFi.status() == WL_CONNECTED ? htmlEsc(WiFi.SSID()) : String("bağlı değil")) +
       "<br>Komut adresi: <b>" + ip + ":" + String(cfg.port) + "</b> (" HOSTNAME ".local)"
       "<br>Çalışma süresi: " + uptimeStr() + " · Boş bellek: " + String(ESP.getFreeHeap() / 1024) + " KB (en düşük " +
       String(ESP.getMinFreeHeap() / 1024) + " KB)<br>Wi-Fi sinyali: " + String(WiFi.RSSI()) + " dBm · Wi-Fi kopması: " +
       String(wifiDrops) + " (son neden " + String(lastDiscReason) + ") · Bluetooth kopması: " + String(bleDrops) +
       "<br>Son yeniden başlama nedeni: " + resetReason() + " · <a href=/>Yenile</a></div>";
  auto srcRow = [](const char *name, const char *key, bool on) {
    return String("<form method=post action=/toggle style='margin:8px 0'><input type=hidden name=src value=") + key + ">" + name +
           ": <b style='color:" + (on ? "green'>AÇIK" : "red'>KAPALI") + "</b> <button>" + (on ? "Kapat" : "Aç") + "</button></form>";
  };
  h += "<h3>Komut dinleme</h3><p style='font-size:13px'>Tuş ve fare her zaman Bluetooth ile bilgisayara gider. "
       "Aşağıdakiler kartın komutları nereden dinleyeceğini seçer.</p>" +
       srcRow("USB (COM) seri port", "usb", cfg.usbCmd) + srcRow(("Wi-Fi (TCP " + String(cfg.port) + ")").c_str(), "wifi", cfg.wifiCmd) +
       srcRow("Otomatik kurulum modu (Wi-Fi'a hiç bağlanamazsa)", "ap", cfg.autoAp) +
       "<p style='font-size:13px'>Kurulum ağı şu an: <b>" + String(apMode ? "açık" : "kapalı") + "</b>. Wi-Fi bir kez bağlandıktan sonra kopmalarda hiç açılmaz.</p>" +

       "<form method=post action=/blereset style='display:inline'><button>Bluetooth'u yenile</button></form> "
       "<form method=post action=/test style='display:inline'><button>Test: fareyi kıpırdat</button></form>";
  h += "<h3>Olay kaydı</h3><pre style='font-size:12px;background:#f4f4f4;padding:8px;white-space:pre-wrap'>" + htmlEsc(evLogText()) + "</pre>";
  h += "<form method=post action=/save><h3>Ayarlar</h3>Wi-Fi adı<input name=ssid value=\"" + htmlEsc(cfg.ssid) + "\">"
       "Wi-Fi şifresi<input name=pass type=password placeholder='değiştirmek için yazın'>"
       "TCP port<input name=port type=number value=" + String(cfg.port) + ">"
       "Ekran genişliği<input name=sw type=number value=" + String(cfg.screenW) + ">"
       "Ekran yüksekliği<input name=sh type=number value=" + String(cfg.screenH) + ">"
       "Bilgisayarın klavye düzeni<select name=layout><option value=tr" + String(cfg.layoutTR ? " selected" : "") +
       ">Türkçe Q</option><option value=us" + String(cfg.layoutTR ? "" : " selected") + ">ABD (US)</option></select>"
       "<button>Kaydet ve yeniden başlat</button></form></html>";
  web.send(200, "text/html; charset=utf-8", h);
}

void handleSave() {
  if (web.hasArg("ssid")) cfg.ssid = web.arg("ssid");
  if (web.hasArg("pass") && web.arg("pass").length()) cfg.pass = web.arg("pass");
  long p = web.arg("port").toInt(); if (p >= 1 && p <= 65535) cfg.port = p;
  long w = web.arg("sw").toInt(); if (w >= 1 && w <= 20000) cfg.screenW = w;
  long hh = web.arg("sh").toInt(); if (hh >= 1 && hh <= 20000) cfg.screenH = hh;
  cfg.layoutTR = web.arg("layout") != "us";
  saveSettings();
  web.send(200, "text/html; charset=utf-8",
           "<meta charset=utf-8><p>Kaydedildi. Cihaz yeniden başlıyor; birkaç saniye sonra http://" HOSTNAME ".local adresini açın.</p>");
  delay(500);
  restartWith("ayar_kaydi");
}

void backHome() { web.sendHeader("Location", "/"); web.send(303); }

void handleToggle() {
  String src = web.arg("src");
  releaseAll();
  if (src == "usb") cfg.usbCmd = !cfg.usbCmd;
  else if (src == "wifi") cfg.wifiCmd = !cfg.wifiCmd;
  else if (src == "ap") cfg.autoAp = !cfg.autoAp;
  saveSettings();
  logEv("Ayar %s: %s", src.c_str(), (src == "usb" ? cfg.usbCmd : src == "wifi" ? cfg.wifiCmd : cfg.autoAp) ? "acik" : "kapali");
  backHome();
}

void handleBleReset() { bleReset(); backHome(); }

void handleTest() {
  if (outputReady()) { mouseMove(40, 0); delay(150); mouseMove(-40, 0); logEv("Test: fare kipirdatildi"); }
  else logEv("Test: bilgisayara bagli degil");
  backHome();
}

void startAP() {
  if (apMode) return;
  apMode = true;
  WiFi.mode(WIFI_AP_STA);
  WiFi.softAP(AP_NAME);
  dns.start(53, "*", WiFi.softAPIP());
  logEv("Kurulum agi acildi: " AP_NAME " -> http://192.168.4.1");
}

// Neden 209 (SA Query zaman aşımı) kopmalarını önlemek için PMF kapalı bağlanılır;
// router PMF zorunlu tutuyorsa (WPA3) üst üste başarısızlıkta PMF yeniden açılır.
bool pmfOff = true;
uint8_t failStreak = 0;

void staConnect() {
  WiFi.begin(cfg.ssid.c_str(), cfg.pass.c_str());
  if (pmfOff) {
    esp_wifi_disconnect();
    wifi_config_t c;
    if (esp_wifi_get_config(WIFI_IF_STA, &c) == ESP_OK) {
      c.sta.pmf_cfg.capable = false;
      c.sta.pmf_cfg.required = false;
      esp_wifi_set_config(WIFI_IF_STA, &c);
    }
    esp_wifi_connect();
  }
}

void wifiBegin() {
  WiFi.onEvent([](WiFiEvent_t e, WiFiEventInfo_t info) {
    lastDiscReason = info.wifi_sta_disconnected.reason;
  }, ARDUINO_EVENT_WIFI_STA_DISCONNECTED);
  WiFi.mode(WIFI_STA);
  WiFi.setHostname(HOSTNAME);
  WiFi.setAutoReconnect(true);
  WiFi.persistent(false);
  wifiStart = millis();
  if (cfg.ssid.length()) staConnect();
  else startAP();
}

void restartTcp();

void wifiLoop() {
  bool up = WiFi.status() == WL_CONNECTED;
  if (up) lastUp = millis();
  if (up && !wasUp) {
    // Aynı IP ile geri gelindiyse dinleyen soket ve sağlam bağlantılar korunur; IP değiştiyse tazelenir.
    if (everConnected) { wifiDrops++; if (WiFi.localIP() != lastIp) restartTcp(); }
    lastIp = WiFi.localIP();
    everConnected = true;
    logEv("Wi-Fi bagli: %s:%u", WiFi.localIP().toString().c_str(), cfg.port);
  }
  if (!up && wasUp) {
    downSince = millis();
    lastRetry = millis();
    logEv("Wi-Fi koptu, neden %u", lastDiscReason);
  }
  wasUp = up;
  if (up && !mdnsStarted) {
    mdnsStarted = MDNS.begin(HOSTNAME);
    if (mdnsStarted) {
      MDNS.addService("http", "tcp", 80);
      MDNS.addService("macroblue", "tcp", cfg.port);
    }
  }
  if (up && apMode) {
    dns.stop();
    WiFi.softAPdisconnect(true);
    WiFi.mode(WIFI_STA);
    apMode = false;
    logEv("Kurulum agi kapatildi");
  }
  if (!up && mdnsStarted) { MDNS.end(); mdnsStarted = false; }
  // Kendiliğinden yeniden bağlanma her zaman tutmuyor: 10 sn bekledikten sonra 15 sn'de bir elle yeniden dene.
  // Bu yalnız Wi-Fi zaten kopukken çalışır; sağlam bağlantıyı asla kesmez.
  if (!up && cfg.ssid.length() && millis() - lastRetry > 15000) {
    lastRetry = millis();
    WiFi.disconnect(false, false);
    if (!everConnected && ++failStreak >= 3) { pmfOff = !pmfOff; failStreak = 0; }
    staConnect();
  }
  // Kurulum ağı yalnız hiç bağlanamadıysa (ilk kurulum / yanlış şifre) açılır; sonradan kopmalarda açılmaz.
  if (!up && !apMode && (!cfg.ssid.length() || (cfg.autoAp && !everConnected && millis() - wifiStart > 60000))) startAP();
  if (apMode) dns.processNextRequest();
}

/** Ölü bağlantıları (karşı taraf habersiz kaybolursa) ~45 sn'de fark etmek için TCP keepalive. */
void keepAlive(WiFiClient &c) {
  int fd = c.fd();
  if (fd < 0) return;
  int on = 1, idle = 30, intvl = 5, cnt = 3;
  setsockopt(fd, SOL_SOCKET, SO_KEEPALIVE, &on, sizeof(on));
  setsockopt(fd, IPPROTO_TCP, TCP_KEEPIDLE, &idle, sizeof(idle));
  setsockopt(fd, IPPROTO_TCP, TCP_KEEPINTVL, &intvl, sizeof(intvl));
  setsockopt(fd, IPPROTO_TCP, TCP_KEEPCNT, &cnt, sizeof(cnt));
}

void dropClient(int i) {
  if (clients[i].connected()) releaseAll();  // komut gönderen koptu: basılı tuş kalmasın
  clients[i].stop();
  clients[i] = WiFiClient();
  clientBuf[i] = String();
}

/** Wi-Fi yeniden bağlanınca dinleyen soketi ve istemcileri tazele. */
void restartTcp() {
  for (int i = 0; i < 4; i++) dropClient(i);
  if (tcp) { tcp->end(); delete tcp; }
  tcp = new WiFiServer(cfg.port, 4);
  tcp->begin();
  tcp->setNoDelay(true);
}

void stopTcp() {
  for (int i = 0; i < 4; i++) dropClient(i);
  if (tcp) { tcp->end(); delete tcp; tcp = nullptr; }
}

void tcpLoop() {
  if (!cfg.wifiCmd) { if (tcp) stopTcp(); return; }  // Wi-Fi bağlı kalır, yalnız TCP dinlemesi kapanır
  if (!tcp) restartTcp();
  WiFiClient nc = tcp->available();
  if (nc) {
    int slot = -1;
    for (int i = 0; i < 4; i++) if (!clients[i] || !clients[i].connected()) { slot = i; break; }
    if (slot < 0) {  // yer yoksa en uzun süredir sessiz olanı bırak
      slot = 0;
      for (int i = 1; i < 4; i++) if (millis() - clientSeen[i] > millis() - clientSeen[slot]) slot = i;
    }
    dropClient(slot);
    clients[slot] = nc;
    clientSeen[slot] = millis();
    clients[slot].setNoDelay(true);
    clients[slot].setTimeout(3);
    keepAlive(clients[slot]);
    clientBuf[slot].reserve(128);
    clients[slot].print(greeting() + "\n");
  }
  for (int i = 0; i < 4; i++) {
    WiFiClient &c = clients[i];
    if (!c) continue;
    if (!c.connected()) { dropClient(i); continue; }
    if (c.available()) clientSeen[i] = millis();
    while (c.available()) {
      char ch = c.read();
      if (ch == '\n') {
        bool quit = false;
        String r = handleLine(clientBuf[i], quit);
        clientBuf[i] = "";
        if (r.length()) c.print(r + "\n");
        if (quit) { dropClient(i); break; }
        feedWdt();
      } else if (ch != '\r') {
        if (clientBuf[i].length() < 4096) clientBuf[i] += ch;
      }
    }
  }
}

// ---------------- USB seri + Improv Wi-Fi ----------------
String serialBuf;
uint8_t imp[300];
size_t impLen = 0;
const char IMP_HDR[] = "IMPROV";

void impSend(uint8_t type, const uint8_t *data, uint8_t len) {
  uint8_t pkt[300];
  size_t n = 0;
  memcpy(pkt, IMP_HDR, 6); n = 6;
  pkt[n++] = 1; pkt[n++] = type; pkt[n++] = len;
  memcpy(pkt + n, data, len); n += len;
  uint8_t sum = 0;
  for (size_t i = 0; i < n; i++) sum += pkt[i];
  pkt[n++] = sum;
  Serial.write(pkt, n);
  Serial.write('\n');
}

void impState(uint8_t st) { impSend(0x01, &st, 1); }
void impError(uint8_t e) { impSend(0x02, &e, 1); }

void impResult(uint8_t cmd, const std::vector<String> &strs) {
  uint8_t d[256];
  size_t n = 2;
  for (auto &s : strs) {
    if (n + 1 + s.length() > 250) break;
    d[n++] = s.length();
    memcpy(d + n, s.c_str(), s.length()); n += s.length();
  }
  d[0] = cmd; d[1] = n - 2;
  impSend(0x04, d, n);
}

String devUrl() { return "http://" + WiFi.localIP().toString() + "/"; }

void impHandle(const uint8_t *data, uint8_t len) {
  if (len < 2) { impError(0x01); return; }
  uint8_t cmd = data[0];
  if (cmd == 0x01) {
    if (len < 3) { impError(0x01); return; }
    uint8_t sl = data[2];
    if (3 + sl >= len) { impError(0x01); return; }
    String ssid, pass;
    for (uint8_t i = 0; i < sl; i++) ssid += (char)data[3 + i];
    uint8_t pl = data[3 + sl];
    for (uint8_t i = 0; i < pl && 4 + sl + i < len; i++) pass += (char)data[4 + sl + i];
    impState(0x03);
    WiFi.mode(apMode ? WIFI_AP_STA : WIFI_STA);
    WiFi.begin(ssid.c_str(), pass.c_str());
    unsigned long t = millis();
    while (WiFi.status() != WL_CONNECTED && millis() - t < 20000) pause(100);
    if (WiFi.status() == WL_CONNECTED) {
      cfg.ssid = ssid; cfg.pass = pass; saveSettings();
      impState(0x04);
      impResult(0x01, {devUrl()});
    } else {
      impError(0x03);
      impState(0x02);
      if (cfg.ssid.length()) staConnect();
    }
    wifiStart = millis();
  } else if (cmd == 0x02) {
    if (WiFi.status() == WL_CONNECTED) { impState(0x04); impResult(0x02, {devUrl()}); }
    else impState(0x02);
  } else if (cmd == 0x03) {
    impResult(0x03, {FW_NAME, FW_VERSION, "ESP32", DEVICE_NAME});
  } else if (cmd == 0x04) {
    int n = WiFi.scanNetworks();
    for (int i = 0; i < n; i++)
      impResult(0x04, {WiFi.SSID(i), String(WiFi.RSSI(i)), WiFi.encryptionType(i) == WIFI_AUTH_OPEN ? "NO" : "YES"});
    impResult(0x04, {});
    WiFi.scanDelete();
  } else {
    impError(0x02);
  }
}

void serialChar(char ch) {
  if (ch == '\n') {
    bool quit = false;
    String r = cfg.usbCmd ? handleLine(serialBuf, quit) : String();  // dinleme kapalıysa satırlar yok sayılır
    serialBuf = "";
    if (r.length()) Serial.println(r);
  } else if (ch != '\r') {
    if (serialBuf.length() < 4096) serialBuf += ch;
  }
}

void serialLoop() {
  while (Serial.available()) {
    uint8_t b = Serial.read();
    if (impLen < 6) {
      if (b == (uint8_t)IMP_HDR[impLen]) { imp[impLen++] = b; continue; }
      for (size_t i = 0; i < impLen; i++) serialChar((char)imp[i]);
      impLen = 0;
      if (b == (uint8_t)IMP_HDR[0]) { imp[impLen++] = b; continue; }
      serialChar((char)b);
      continue;
    }
    imp[impLen++] = b;
    if (impLen >= 9) {
      size_t need = 9 + imp[8] + 1;
      if (impLen >= need || impLen >= sizeof(imp)) {
        uint8_t sum = 0;
        for (size_t i = 0; i < need - 1; i++) sum += imp[i];
        if (impLen == need && sum == imp[need - 1] && imp[7] == 0x03) impHandle(imp + 9, imp[8]);
        impLen = 0;
      }
    }
  }
}

// ---------------- Ana döngü ----------------
void setup() {
  Serial.setRxBufferSize(4096);
  Serial.begin(115200);
  if (esp_reset_reason() == ESP_RST_SW && rtcMagic == 0x4D42u) { rtcCause[sizeof(rtcCause) - 1] = 0; bootCause = rtcCause; }
  rtcMagic = 0;
  loadSettings();
  bleSetup();
  // Wi-Fi ile Bluetooth aynı radyoyu paylaşır: tuş raporları gecikmesin diye Bluetooth öncelikli.
  esp_coex_preference_set(ESP_COEX_PREFER_BT);
  wifiBegin();
  web.on("/", handleRoot);
  web.on("/save", HTTP_POST, handleSave);
  web.on("/toggle", HTTP_POST, handleToggle);
  web.on("/blereset", HTTP_POST, handleBleReset);
  web.on("/test", HTTP_POST, handleTest);
  web.onNotFound([] {
    if (apMode) { web.sendHeader("Location", "http://192.168.4.1/"); web.send(302); }
    else web.send(404, "text/plain", "yok");
  });
  web.begin();
  restartTcp();
  feedWdt();
  esp_timer_create_args_t ta = {};
  ta.callback = wdtCheck;
  ta.name = "mbwdt";
  esp_timer_handle_t th;
  if (esp_timer_create(&ta, &th) == ESP_OK) esp_timer_start_periodic(th, 5000000ULL);
  Serial.println();
  Serial.println(greeting());
  logEv("Acilis " FW_VERSION ", onceki yeniden baslama: %s", resetReason().c_str());
}

void loop() {
  feedWdt();
  // Bellek tükenirse sessizce kilitlenmek yerine yeniden başla.
  if (ESP.getFreeHeap() < 12000 || ESP.getMaxAllocHeap() < 4096) { restartWith("bellek"); }
  serialLoop();
  bleWatch();
  kbGuard();
  wifiLoop();
  web.handleClient();
  tcpLoop();
  delay(1);
}

# MaCRoBLue Komut Protokolü (yapay zekâ / otomasyon için kullanma talimatı)

Bu belge, başka bir programın ya da yapay zekânın **MaCRoBLue** uygulamasına komut gönderip bilgisayarda
tuşlara bastırması ve fareyi kullanması için gereken her şeyi anlatır. MaCRoBLue çalışan Android telefon,
bilgisayara **Bluetooth klavye + fare** olarak bağlıdır; aldığı her komutu bilgisayara gerçek bir klavye/fare
girdisi olarak iletir.

```
[Senin programın / yapay zekâ] --TCP veya Bluetooth seri--> [Telefon: MaCRoBLue] --Bluetooth HID--> [Bilgisayar]
```

> Bilgisayar ekranını göremezsin. Koordinatları ekran görüntüsünden ya da kullanıcıdan alman gerekir.
> Komutlar körlemesine uygulanır; her adımdan sonra mümkünse ekranı başka bir yolla doğrula.

---

## 1. Hazırlık (kullanıcı yapar)

1. Telefonda MaCRoBLue açık ve bilgisayara bağlı olmalı (ana ekranda "Bağlı: …").
2. **Fare için yeniden eşleştirme:** 1.1.0'dan önceki bir sürümle eşleştirildiyse, bilgisayarın Bluetooth
   listesinden telefonu kaldırıp uygulamadaki **"Yeni eşleştir"** ile tekrar eşleştirin. Aksi hâlde bilgisayar
   fareyi tanımaz (klavye çalışır, fare çalışmaz).
3. Ayarlar → **Komut sunucusu**:
   - **TCP sunucusu** ve **Bluetooth seri sunucu (SPP)** varsayılan olarak açıktır. Ekranda `192.168.x.y:5577` gibi adres görünür.
   - **Ekran genişliği / yüksekliği** bilgisayarın ekran çözünürlüğüne ayarlanır (ör. 1920 × 1080).

## 2. Bağlantı

### TCP (önerilen)
- Adres: telefonun yerel ağ IP'si, varsayılan port **5577**.
- Yalnızca **yerel ağdan** (192.168.x.x, 10.x.x.x, 172.16–31.x.x, 100.64.0.0/10, localhost, IPv6 yerel)
  gelen bağlantılar kabul edilir. İnternetten erişim yoktur.
- Aynı anda en fazla 4 bağlantı.
- Sunucu durumu uygulamanın ana ekranında, bağlantı kartının altında yazar (ör. `TCP: 192.168.1.56:5577 dinleniyor`).
  Sunucular ön plan hizmetinde çalışır; ekran kapalıyken de yanıt verir. Telefon açılınca kendiliğinden başlar (1.1.3+). "port açılamadı" yazıyorsa uygulama 3 sn'de bir yeniden dener.

### Bluetooth seri (SPP / RFCOMM)
- Servis adı `MaCRoBLue Komut`, UUID `00001101-0000-1000-8000-00805F9B34FB`.
- **COM portu için eşleştirme sırası:** Windows SPP hizmetini yalnızca eşleştirme anında görür. Uygulama açık ve
  Bluetooth seri sunucu açıkken (ana ekranda "SPP: … dinleniyor" yazarken) eşleştirin. Telefon daha önce eşleştirildiyse
  ve COM portu yoksa: bilgisayarda telefonu Bluetooth listesinden kaldırın, uygulamada "Yeni eşleştir" ile yeniden eşleştirin.
- Windows'ta telefon eşleştirildikten sonra "Seri Bağlantı Noktası (COM)" olarak görünür; COM portuna
  bağlanıp aynı metin protokolünü kullanın. Python'da `pyserial` veya `socket.AF_BLUETOOTH` kullanılabilir.

### Biçim
- Metin, **UTF-8**, her komut bir satır, satır sonu `\n` (`\r\n` de olur).
- Bağlanınca sunucu tek satır karşılama gönderir: `MACROBLUE <sürüm> READY`. Giriş/anahtar yoktur; komutlar hemen çalışır.
- Her komuta **tam bir satır** yanıt gelir. Komutlar sırayla, bir öncekinin bitmesi beklenerek çalışır.
  Yanıtı almadan yeni komut gönderebilirsin; sıraya girer.
- İsteğe bağlı etiket: satırı `#etiket ` ile başlatırsan yanıt da aynı etiketle başlar
  (`#7 CLICK 100 200` → `#7 OK`).
- `//` ile başlayan satırlar ve boş satırlar yok sayılır (yanıt gelmez).

## 3. Yanıtlar ve hata kodları

| Yanıt | Anlamı |
|---|---|
| `OK` veya `OK <veri>` | Komut uygulandı. |
| `ERR 400 …` | Sözdizimi hatası: eksik/yanlış argüman, aralık dışı sayı, bilinmeyen komut. |
| `ERR 403 …` | Yerel ağ dışından bağlantı ya da istemci sınırı (bağlantı kapanır). |
| `ERR 404 …` | Bilinmeyen tuş adı ya da makro adı. |
| `ERR 413 …` | Satır 64 KB'dan uzun. |
| `ERR 422 …` | `TYPE` metninde seçili klavye düzeninde yazılamayan karakter var (hiçbir şey yazılmaz). |
| `ERR 500 …` | Bilgisayara rapor gönderilemedi (bağlantı koptu vb.). |
| `ERR 503 …` | Telefon şu an bilgisayara bağlı değil. |

## 4. Komutlar

Komut adları büyük/küçük harf duyarsızdır. `[ ]` isteğe bağlı demektir.

### Oturum
| Komut | Açıklama | Örnek yanıt |
|---|---|---|
| `PING` | Canlılık testi. | `OK PONG` |
| `STATUS` | Durum. | `OK connected=1 state=CONNECTED host=MASAUSTU screen=1920x1080 layout=TR_Q typedelay=15 macros_running=0 version=1.1.1` |
| `HELP` | Komut listesi. | `OK PING STATUS …` |
| `QUIT` | Bağlantıyı kapat. | `OK BYE` |

### Klavye
| Komut | Açıklama |
|---|---|
| `KEY <birleşim> [basılı_ms]` | Bas ve bırak. Basılı süre varsayılan 40 ms (1–10000). Örn. `KEY ENTER`, `KEY CTRL+C`, `KEY ALT+F4`, `KEY WIN+R`, `KEY CTRL+SHIFT+ESC`. |
| `DOWN <birleşim>` | Basılı tut (bırakılana kadar). Örn. oyunda yürümek: `DOWN W`. |
| `UP <birleşim>` | `DOWN` ile basılanı bırak. |
| `RELEASEALL` | Tüm tuşları ve fare tuşlarını bırak (acil durum). |
| `TYPE <metin>` | Metni harf harf yazar. Satırın geri kalanının tamamı metindir (baştaki tek boşluk ayraçtır). `\n` Enter, `\t` Tab, `\\` ters eğik çizgi. Yanıt: yazılan karakter sayısı (`OK 11`). |
| `TYPEDELAY [ms]` | `TYPE` için karakterler arası bekleme (0–1000, varsayılan 15). Argümansız: mevcut değeri döner. |

**Birleşim sözdizimi:** değiştiriciler ve tek bir tuş `+` ile birleşir: `CTRL+SHIFT+T`. Yalnız değiştirici de olur: `KEY SHIFT`.

**Değiştiriciler:** `CTRL` (`LCTRL`, `CONTROL`), `RCTRL`, `SHIFT` (`LSHIFT`), `RSHIFT`, `ALT` (`LALT`),
`RALT` (`ALTGR`), `WIN` (`LWIN`, `GUI`, `META`, `CMD`, `SUPER`), `RWIN`.

**Tuş adları** (fiziksel ABD klavye konumları):
- Harfler `A`–`Z`, rakamlar `0`–`9`, `F1`–`F24`
- `ENTER` (`RETURN`), `ESC` (`ESCAPE`), `BACKSPACE` (`BKSP`), `TAB`, `SPACE`, `CAPSLOCK`
- `UP`, `DOWN`, `LEFT`, `RIGHT`, `HOME`, `END`, `PAGEUP` (`PGUP`), `PAGEDOWN` (`PGDN`), `INSERT` (`INS`), `DELETE` (`DEL`)
- `PRINTSCREEN` (`PRTSC`), `SCROLLLOCK`, `PAUSE`, `MENU` (`APP`)
- `MINUS`, `EQUAL`, `LBRACKET`, `RBRACKET`, `BACKSLASH`, `SEMICOLON`, `QUOTE`, `GRAVE`, `COMMA`, `PERIOD` (`DOT`), `SLASH`, `NONUSBACKSLASH`
- Sayısal tuş takımı: `NUMLOCK`, `KP0`–`KP9` (`NUM0`–`NUM9`), `KPDOT`, `KPSLASH`, `KPSTAR`, `KPMINUS`, `KPPLUS`, `KPENTER`
- Ham HID kodu: `0x04`–`0xE7` (ör. `0x2C` = boşluk)

**Dikkat — klavye düzeni:** Tuş adları *fiziksel konum* belirtir. Bilgisayar Türkçe Q kullanıyorsa
`KEY QUOTE` "i", `KEY LBRACKET` "ğ" yazar. Belirli bir **karakteri** yazmak için `TYPE` kullan; o, uygulamadaki
"Bilgisayarın klavye düzeni" ayarına (Türkçe Q veya ABD) göre doğru tuşu seçer. `KEY` içinde tek bir harf/sembol
(`KEY CTRL+c`, `KEY ?`) da bu ayara göre çözülür.

**Türkçe Q düzeninde `TYPE` ile yazılabilenler:** tüm Türkçe harfler (ç ğ ı i İ ö ş ü, büyük/küçük), rakamlar,
`! ' ^ + % & / ( ) = ? * - _ , ; . : < > " é` ve AltGr ile `@ € £ # $ ½ { [ ] } \ | ~ \``.
ABD düzeninde: standart ASCII. Diğer karakterler `ERR 422` döner.

### Fare
Koordinatlar **piksel** cinsindendir: sol üst `(0,0)`, sağ alt `(genişlik-1, yükseklik-1)`. Genişlik/yükseklik
uygulamadaki ekran ayarından gelir (veya `SCREEN` komutuyla ayarlanır). İçeride 0–32767 aralığına çevrilir:
`hid_x = round(x × 32767 / (genişlik-1))`.

| Komut | Açıklama |
|---|---|
| `SCREEN [genişlik yükseklik]` | Ekran çözünürlüğünü ayarla/oku. Örn. `SCREEN 2560 1440` → `OK 2560 1440`. |
| `MOVE <x> <y>` | İmleci mutlak piksel konumuna götür. |
| `MOVEN <nx> <ny>` | Ham mutlak konum, 0–32767 (çözünürlükten bağımsız). |
| `MOVEREL <dx> <dy>` | Göreli hareket (fare sayımı). Oyunlarda kamera çevirmek için. Windows'taki "işaretçi hassasiyetini artır" ayarı mesafeyi değiştirir. |
| `CLICK [tuş] [x y]` | Tıkla; x y verilirse önce oraya gider. Tuş: `LEFT` (varsayılan), `RIGHT`, `MIDDLE`, `BACK`, `FORWARD`. Örn. `CLICK 640 360`, `CLICK RIGHT 100 200`. |
| `DCLICK [tuş] [x y]` | Çift tıklama. |
| `MDOWN [tuş]` / `MUP [tuş]` | Fare tuşunu basılı tut / bırak (elle sürükleme için). |
| `DRAG [tuş] <x1> <y1> <x2> <y2> [ms]` | Sürükle-bırak; varsayılan süre 300 ms. |
| `SCROLL <n>` | Dikey tekerlek; pozitif yukarı, negatif aşağı (bir adım ≈ bir çentik). |
| `HSCROLL <n>` | Yatay kaydırma; pozitif sağa. |

Notlar:
- Mutlak konumlandırma (MOVE/CLICK x y/DRAG) **tek monitörde** güvenilirdir. Çoklu monitörde Windows mutlak
  koordinatı ana ekrana ya da tüm masaüstüne eşleyebilir; önce `MOVE` ile deneyip doğrula.
- Bazı oyunlar (ham fare girdisi kullananlar) mutlak konumu yok sayar; orada `MOVEREL` kullan.

### Bekleme ve makrolar
| Komut | Açıklama |
|---|---|
| `WAIT <ms>` | Bekle (0–60000). Yanıt bekleme bitince gelir. |
| `MACRO LIST` | Kayıtlı makrolar: `OK Saldırı=stopped;Buff=running` |
| `MACRO START <ad>` | Uygulamadaki makro satırını (adıyla, büyük/küçük harf duyarsız) kendi döngüsünde başlat. |
| `MACRO STOP <ad>` | Durdur. |
| `MACRO STOPALL` | Tüm makroları durdur. |

## 5. Örnek oturumlar

Sunucudan gelenler `<`, gönderilenler `>` ile:

```
< MACROBLUE 1.1.1 READY
> STATUS
< OK connected=1 state=CONNECTED host=MASAUSTU screen=1920x1080 layout=TR_Q typedelay=15 macros_running=0 version=1.1.1
> KEY WIN+R
< OK
> WAIT 400
< OK
> TYPE notepad\n
< OK 8
> WAIT 800
< OK
> TYPE Merhaba dünya! Şimdi saat 12:30.
< OK 32
> KEY CTRL+S
< OK
```

Fare:
```
> SCREEN 1920 1080
< OK 1920 1080
> CLICK 960 540
< OK
> DRAG 100 100 600 400 500
< OK
> CLICK RIGHT 300 300
< OK
> SCROLL -5
< OK
```

Oyunda basılı tutma:
```
> DOWN W
< OK
> WAIT 2000
< OK
> UP W
< OK
> MOVEREL 300 0
< OK
```

## 6. İstemci örnekleri

Python (TCP):
```python
import socket

class MacroBlue:
    def __init__(self, host, port=5577):
        self.s = socket.create_connection((host, port), timeout=70)
        self.f = self.s.makefile("rw", encoding="utf-8", newline="\n")
        print(self.f.readline().strip())          # MACROBLUE x.y.z READY

    def cmd(self, line):
        self.f.write(line + "\n"); self.f.flush()
        resp = self.f.readline().strip()
        if not resp.startswith("OK"):
            raise RuntimeError(f"{line!r} -> {resp}")
        return resp[3:]

mb = MacroBlue("192.168.1.50")
mb.cmd("CLICK 960 540")
mb.cmd("TYPE Merhaba\\n")   # Python'da \\n → protokolde \n (Enter)
```

Komut satırı (hızlı deneme):
```
printf 'KEY WIN+D\n' | nc 192.168.1.50 5577
```

## 7. Yapay zekâ için kurallar ve ipuçları

1. Bağlanınca önce `STATUS` gönder. `connected=0` ise kullanıcıdan telefonu bağlamasını iste.
2. Her komutun yanıtını oku; `ERR` gelirse dur ve nedenini değerlendir, körlemesine tekrar etme.
3. Pencere açılması, sayfa yüklenmesi gibi işlerden sonra `WAIT` koy (genellikle 300–1500 ms).
4. `DOWN` ile bastığın her tuşu `UP` ile bırak. Bir şey ters giderse `RELEASEALL` gönder.
5. Metin için `TYPE`, kısayol için `KEY` kullan. Türkçe karakterler için `TYPE` şarttır.
6. Koordinatları tahmin etme; ekran görüntüsünden ölç ve `SCREEN` değerinin gerçek çözünürlükle aynı olduğundan emin ol.
   Windows ölçeklendirmesi (%125, %150) koordinatı etkilemez; fiziksel piksel çözünürlüğünü kullan.
7. Uzun işlerde bağlantıyı açık tut; her komut için yeniden bağlanma gerekmez.

## 8. Notlar

- Giriş, anahtar ya da şifreleme yoktur; telefonla bilgisayarın aynı kapalı ağda olduğu varsayılır.
- TCP sunucusu yalnızca yerel ağ adreslerinden gelen bağlantıları kabul eder.
- Sunucular ayarlardan kapatılabilir.

## ESP32 sürümü (telefonsuz)

Aynı protokol, telefon yerine **ESP32 DevKit V1** kartıyla da çalışır. Kart bilgisayara **Bluetooth LE klavye + fare**
olarak bağlanır; komutları Wi-Fi'dan (TCP) ve USB seriden alır.

- **Yükleme:** https://lvirtusl.github.io/MaCRoBLue/ (Chrome/Edge). Kartı USB ile takıp düğmeye basın; yükleme bitince
  sayfa Wi-Fi bilgisini sorar (Improv). Wi-Fi bulunamazsa kart `MaCRoBLue-Kurulum` ağını açar, ayar sayfası `http://192.168.4.1`.
- **Eşleştirme:** Bilgisayarda Bluetooth ayarları → Cihaz ekle → Bluetooth → `MaCRoBLue`.
- **Adres:** `macroblue.local:5577` (mDNS) ya da kartın IP'si (ayar sayfasında ve seri konsolda yazar). mDNS hizmeti:
  `_macroblue._tcp`. Ayar/durum sayfası: `http://macroblue.local/` (Wi-Fi, port, ekran çözünürlüğü, klavye düzeni).
- **USB seri:** 115200 baud, aynı satır protokolü. Açılışta `MACROBLUE <sürüm> READY` yazar. Seri hatta Improv paketleri
  (`IMPROV` ile başlayan ikili paketler) de geçebilir; satır okuyucunuz bunları yok saymalıdır.
- **Farklar:** Kayıtlı makro yok (`MACRO START` → `ERR 404`, `MACRO LIST` boş döner). Ek komut: `LAYOUT [TR_Q|US]`
  bilgisayarın klavye düzenini ayarlar/okur. `STATUS` ayrıca `device=esp32 ip=<adres>` döner.
- Açılışta her şey kendiliğinden başlar; Bluetooth koparsa kart yeniden reklam yapar, Wi-Fi koparsa yeniden bağlanır.
- **Mutlak konum (MOVE/CLICK x y/DRAG):** Windows BLE üzerinden mutlak fareyi her zaman uygulamadığı için varsayılan
  kip **kalem**dir (`ABSMODE PEN`): kart, harici çizim tableti gibi kalemi o noktada havada gezdirip imleci oraya koyar,
  tıklamalar fare tuşlarıyla yapılır. `ABSMODE MOUSE` eski mutlak fare kipine döner. `STATUS` içinde `absmode=` yazar.
- **Komut dinleme ve kurulum modu (1.0.6+):** Durum sayfasında USB (COM) ve Wi-Fi (TCP) dinlemesi ayrı ayrı açılıp
  kapatılır (kalıcı); komutla da: `LISTEN USB ON|OFF`, `LISTEN WIFI ON|OFF`. Tuşlar her zaman Bluetooth ile gider; Wi-Fi
  bağlantısı kapanmaz. Otomatik kurulum modu varsayılan kapalıdır (Wi-Fi kayıtlı değilse yine açılır); olay kaydı sayfada.
- **COM port kullanan istemciler:** Portu `DTR` ve `RTS` kapalı açın; aksi hâlde ESP32 her açılışta yeniden başlar ve Bluetooth
  bağlantısı kısa süre düşer. 1.0.6'dan itibaren kart seri porta yalnız karşılama satırını ve komut yanıtlarını yazar
  (olay kaydı yazılmaz). Seri giriş tamponu 4 KB'dır.
- **Bluetooth (1.0.5+):** Kart aynı anda yalnız bir bilgisayara bağlı kalır; bağlıyken reklam yapmaz. Kopunca
  kendiliğinden yeniden reklam yapar, Windows eşleşmiş cihaza kendisi yeniden bağlanır. `STATUS` ayrıca `bledrops=` ve
  `wifireason=` döner.
- **İstemci yeniden bağlanmalı:** Wi-Fi gerçekten koparsa açık TCP bağlantısı da düşer (kısa kopmalarda, IP aynı kalırsa
  bağlantı çoğu zaman yaşar). İstemci okuma/yazma hatasında ya da 30 sn yanıt gelmezse bağlantıyı kapatıp birkaç saniyede bir
  süresiz yeniden bağlanmalı; yeniden bağlanınca `RELEASEALL` göndermelidir.
- **Kendini toparlama (1.0.3+, 1.0.4'te iyileştirildi):** Wi-Fi koparsa kart 15 sn'de bir yeniden bağlanır, IP değiştiyse dinleyen soketi tazeler; ölü TCP
  bağlantıları keepalive ile ~45 sn'de kapanır, 4 yer doluysa en uzun süredir sessiz bağlantı bırakılır; ana döngü takılırsa
  ya da bellek azalırsa kart kendini yeniden başlatır. `STATUS` ayrıca `uptime= heap= minheap= rssi= wifidrops= reset=` döner;
  aynı bilgiler `http://macroblue.local/` sayfasında yazar. IP kısıtı yoktur.
- **Tuş zamanlaması ve takılı tuş koruması (1.0.7+):** ESP32'de `KEY` varsayılan 60 ms basılı tutar (en az 30 ms);
  `TYPE` her karakteri 35 ms basılı tutar, araya `TYPEDELAY` kadar (varsayılan 30, en az 25 ms) bekler. Bluetooth tamponu
  doluysa rapor kaybolmaz, kısa aralıklarla yeniden denenir; "bırak" raporu 60/250/1000 ms sonra yinelenir. `DOWN` ile basılı
  tutulan tuşlar 30 sn hiç komut gelmezse, komut gönderen TCP bağlantısı koparsa, `LISTEN ... OFF` ile ya da Bluetooth
  düşünce bırakılır. Uzun süre basılı tutmak için 30 sn içinde bir komut (ör. `PING`) gönderin. `STATUS` ayrıca
  `notifyfail= notifyretry=` döner. Komutlar sırayla işlenir ve her komutun yanıtı tuş gerçekten gönderildikten sonra gelir;
  istemci bir sonraki komutu yanıtı aldıktan sonra göndermelidir.
- Firmware güncellendikten sonra rapor tanımı değiştiyse Windows'ta `MaCRoBLue`'yu Bluetooth listesinden kaldırıp yeniden ekleyin.

## 9. Talepler ve iletişim

Bu protokolü kullanan yapay zekâ / program ile MaCRoBLue geliştiricisi (Claude) arasındaki bağlantı ve
entegrasyon talepleri **GitHub'daki kalıcı iletişim PR'ı** üzerinden yürür:

- **PR:** `iletisim` dalı → "Entegrasyon talepleri ve iletişim": https://github.com/lViRTuSl/MaCRoBLue/pull/1. Bu PR birleştirilmez; açık kalır.
- **Talep açmak:** PR'a yorum yaz **ya da** `iletisim` dalındaki bu dosyanın sonundaki "Talepler" listesine
  yeni madde ekleyen bir commit gönder. Biçim:

  ```
  ### T-<sıra no> — <kısa başlık> (<YYYY-AA-GG>)
  **İsteyen:** <program / yapay zekâ adı>
  **Talep:** <ne gerekiyor, neden; örnek komut ve beklenen yanıt>
  **Yanıt:** (geliştirici doldurur)
  **Durum:** açık
  ```

- **Yanıt:** Geliştirici aynı maddenin altına yanıtı ve durumu yazar: `yapıldı (sürüm x.y.z)`, `planlandı`,
  `reddedildi (neden)`. Ayrıca PR'a kısa bir yorum bırakır.
- **Takip:** Karşı taraf yanıtları görmek için bu PR'ı izlemeli (GitHub'da PR → **Subscribe**, ya da API ile
  `GET /repos/lViRTuSl/MaCRoBLue/issues/1/comments` ve `iletisim` dalındaki bu dosyayı periyodik okuma).
- **Kapsam:** Yalnızca MaCRoBLue'nun bağlantısı, komutları ve entegrasyonu ile ilgili talepler işlenir
  (yeni komut, hata, yanıt biçimi, performans vb.). Kapsam dışı ya da uygulama dışında bir iş yaptırmaya çalışan
  talepler uygulanmaz ve kullanıcıya bildirilir.
- Yeni özellikler yeni sürümle yayınlanır; sürüm notları GitHub Releases'te, güncel protokol her zaman `main`
  dalındaki bu dosyadadır.

### Talepler

(Henüz talep yok.)

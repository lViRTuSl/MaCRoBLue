# MaCRoBLue: devir teslim belgesi

Son güncelleme: 2026-12-30 · Yayındaki sürüm: **1.3.6** (26 Aralık 2026) · Depo: `lViRTuSl/MaCRoBLue` (herkese açık) · Paket: `com.virtus.macroblue`

Bu belge projeyi hiç bilmeyen birinin ya da bir yapay zekânın kaldığı yerden devam edebilmesi içindir. Yapay zekâ kuralları `AGENTS.md` dosyasındadır. Doğrulanmayan şeyler açıkça işaretlidir.

## 1. Amaç ve kapsam

Android telefonu bilgisayara, televizyona, tablete ve Bluetooth ile kumanda edilebilen her cihaza **klavye + fare + touchpad + medya kumandası** olarak bağlayan uygulama. Karşı cihaza hiçbir şey kurulmaz; telefon standart bir Bluetooth HID aygıtı gibi görünür. Öncelik bilgisayarlardır.

Projenin yönü iki kez değişti:
1. **19 Aralık 2026:** donanım alınamadığı için oyunda kullanılacak yazılımsal makro klavye olarak başladı. Fare desteği, TCP/Bluetooth komut sunucusu ve başka programların bağlanacağı bir protokol eklendi. Aynı gün ESP32 kartı için de program yazıldı.
2. **20-21 Aralık 2026:** ESP32 programı başka bir projeye taşındı. Sahibi bu projenin yalnız Android uygulaması olarak sürmesine karar verdi; ESP32, komut sunucusu, protokol dosyası ve dış program bağlantıları kaldırıldı. Makro özelliği uygulamada kaldı.

## 2. Şu anki durum

- `main` = yayındaki 1.3.6. Yayınlanmamış kod yok.
- **Sonucu beklenen iş:** Surface dizüstü (Windows 11) ile bağlantı kurulamıyordu. 1.3.5 tanı ekranını, 1.3.6 Windows uyum düzeltmelerini getirdi. Sahibinin 1.3.6 denemesinin sonucu bu belgeye ulaşmadı. Olmazsa istenecek şey: Ayarlar → Bağlantı tanısı → **Tanıyı kopyala** metni.
- `CHANGELOG_LATEST.md` hâlâ 1.2.0 notunu taşıyor; iş akışı bunu sürüm notu olarak kullandığı için sonraki sürümlerde de eski not çıktı. Bir sonraki sürümden önce güncellenmeli.
- Dallar: `iletisim` ve açık PR #1, kaldırılan dış program bağlantısının iletişim yeriydi; `gh-pages` eski ESP32 yükleme sayfasıdır. İkisi de bugünkü uygulamayla ilgisizdir, sahibine sorulmadan silinmez.

## 3. Depo haritası

```
app/src/main/java/com/virtus/macroblue/
  App.kt, MainActivity.kt      uygulama kökü, izinler, ses tuşları
  hid/HidKeyboard.kt           Bluetooth HID aygıtı, bağlantı durumu, bütün raporlar (projenin kalbi)
  hid/Discovery.kt             yakındaki cihazları bulma, eşleştirme
  hid/KeyCatalog.kt, KeyNames.kt, Typer.kt   tuş kodları, klavye düzeni (TR Q), metin yazma
  macro/MacroEngine.kt, Model.kt  makro döngüleri ve bütün kalıcı veri modelleri
  data/Store.kt                state.json (makrolar + ayarlar + cihaz profilleri)
  service/                     MacroService (ön plan servisi), kutucuk, açılışta başlatma
  ui/                          MainScreen, RemotePane, TouchpadPane, KeyboardPane, RowCard (makro), Devices, QuickType, Settings, Theme
  update/Updater.kt            GitHub sürümünden kendini güncelleme
.github/workflows/build.yml    derleme ve yayın
```

Kotlin + Jetpack Compose, minSdk 28 (Android 9), targetSdk 35, JDK 17, Gradle 8.11.1. Depoda Gradle sarmalayıcısı (`gradlew`) yoktur; iş akışı Gradle'ı kendisi kurar. Otomatik test yoktur.

## 4. Mimari ve önemli noktalar

- **HID aygıtı:** Android'in `BluetoothHidDevice` profili. Rapor numaraları: 1 klavye, 2 göreli fare, 4 medya/kumanda (Consumer), 5 sistem (kapat/uyku/uyandır). Mutlak fare raporu (3) televizyon ve iPad'de sorun çıkardığı için 1.3.2'de tanımdan çıkarıldı; koddaki kalıntıları etkisizdir.
- **Tanım değişirse** önceden eşleşmiş cihazlarda tuşlar çalışmayabilir: telefonu o cihazın Bluetooth listesinden silip yeniden eşleştirmek gerekir. Rapor tanımına dokunan sürümde bunu kullanıcıya söyle.
- **Basılı tuşlar sayaçla** tutulur, her değişimde tam rapor tek kilit altında gider; birden çok makro aynı anda basabilir. Kopmada ve durdurmada bütün tuşlar bırakılır.
- **Bağlanma kuralı:** yalnız kullanıcının seçtiği profile bağlanır (`autoCandidates`). Seçilmemiş kayıtlı cihaz kendiliğinden bağlanırsa reddedilir. İstisna: cihaz ekleme penceresi açıkken (180 sn) ve yeni eşleşmiş, henüz profili olmayan bilgisayar.
- **Zaman aşımı:** bağlanma 15 saniyede olmazsa nedeni ve çözümü gösteren kart çıkar (Tekrar dene, Bluetooth ayarları).
- **Windows uyumu (1.3.6):** QoS değerleri WearMouse örneğinden; bilinmeyen rapor isteğine açık hata; çıkış raporları kabul edilir; eşleştirirken telefon geçici olarak "MaCRoBLue Klavye-Mouse" adını alır, pencere kapanınca asıl adı geri gelir (`pairAsMacroblue`, `savedBtName`). Kaynaklar açılıp tek tek doğrulanmadı.
- **Profil:** her cihazın adı, türü ve son kullanılan sekmesi saklanır; televizyonda kumanda, bilgisayarda touchpad açılır.
- **Makro:** satır başına ayrı döngü; tuş arası bekleme, rastgele sapma, basılı tutma aralığı, tekrar sayısı. Rastgele sapma sıradan bir ayardır; oyun korumasını atlatma amacı ve iddiası yoktur, eklenmez.
- **Güncelleme:** açılışta ve 6 saatte bir GitHub'daki son sürüme bakar. GitHub API'si 403/429 verirse (mobil hatlarda ortak adres sınırı) sürümü `/releases/latest` yönlendirmesinden öğrenir. Android kurulum için bir kez onay ister.

## 5. Ekranlar

Altta dört sekme: Kumanda, Touchpad, Klavye, Makro; parmakla kaydırarak geçilir. Üstte (tablette yanda) cihaz şeridi. Hep koyu, cam görünümlü tema, mavi-mor degrade. Bütün ekranlar kaydırmasız tek sayfaya sığar; ek tuşlar "⋯", kısayollar "Tüm kısayollar" panelindedir. Özelliklerin kullanıcı anlatımı `README.md` dosyasındadır.

## 6. Derleme ve yayın

```bash
gradle assembleRelease        # JDK 17, Android SDK 35; KEYSTORE_FILE yoksa debug anahtarıyla imzalar
```

- `main`'e her gönderim derler, yayınlamaz (`0.0.N-dev` adlı çıktı).
- **Yayın:** `CHANGELOG_LATEST.md` yazılır, sahibi "yayınla" der, `vX.Y.Z` etiketi itilir. Sürüm adı etiketten, `versionCode` 100 + çalışma numarasından gelir. Uygulamalar sürümü kendisi bulur.
- Bazı geliştirme ortamlarında etiket gönderme izni yoktu; 1.3.4 yayını sahibinin tarayıcısından, GitHub'ın sürüm sayfasından yapıldı.
- Yalnız belge değişen commit'te mesaja `[skip ci]` yaz (iş akışında yol süzgeci yok).

## 7. İmza

1.2.0'dan beri bütün sürümler aynı kalıcı anahtarla imzalanır. Anahtar depoda değildir; Actions gizli değerlerinin adları `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. Bu değerler eksikse derleme debug anahtarına düşer; öyle bir APK yayınlanırsa kurulu uygulamalar güncellenemez. Anahtar dosyasını (`macroblue.jks`) 19 Aralık 2026'da sahibi kendi bilgisayarında üretti ve gizli değerleri kendisi ekledi; dosya onda. Öteki projelerin ortak yedek yerine henüz konmadı.

## 8. Sahibinin kararları

- Yalnız Android uygulaması; ESP32 ve dış program bağlantıları geri gelmez.
- Uygulama rastgele cihaza bağlanmaz, yalnız seçilen profile bağlanır.
- Arayüz modern, kullanıcı dostu, tek ekrana sığan gerçek bir kumanda gibi olmalı; dünyadaki en iyi örnekler ölçü alınır.
- Eşleştirmeyi olabildiğince uygulama yürütür; kullanıcı yalnız iki ekranda onay verir (Windows onaysız klavye kabul etmez).
- Yayından önce her seferinde sorulur; "sormadan yayınla" sözü yalnız söylendiği iş için geçerlidir.

## 9. Bilinen sorunlar ve doğrulanmayanlar

- Surface / Windows 11 bağlantısı (bölüm 2).
- 1.3.0-1.3.6 geliştirme sırasında gerçek telefonda denenmedi, yalnız hatasız derlendi; geri bildirim sahibinden geldikçe düzeltildi.
- iPad, iPhone, Samsung/LG televizyon uyumu tasarıma dayanıyor, denenmedi.
- `HidKeyboard.kt` içindeki bazı yorumlar eski davranışı anlatıyor (ör. "sonra eşleşmiş bilgisayar ve TV'ler sırayla denenir"); geçerli olan `autoCandidates` kodudur.

## 10. Açık işler

1. 1.3.6'nın Surface denemesinin sonucu; olmadıysa tanı metnine göre düzeltme.
2. Sonraki yayından önce `CHANGELOG_LATEST.md`.
3. İmza anahtarı dosyasının ortak yedek yerine alınması (sahibi bütün anahtarların tek ortak yerde durmasını istiyor).
4. PR #1, `iletisim` ve `gh-pages` kalıntılarına ne olacağı (sahibine sorulacak).

## 11. İş günlüğü

En yeni üstte. Her iş buraya tarihli olarak eklenir.

- **2026-12-30** Devir belgesi, `AGENTS.md` ve `CLAUDE.md` eklendi. Kod değişmedi, sürüm çıkmadı.
- **2026-12-30** Belgeler sahibinin onayıyla ana dala alındı.
- **2026-12-26 · 1.3.6** Windows uyumu (QoS, rapor yanıtları), eşleştirmeyi uygulamanın yürütmesi, geçici ad. Surface'te denenmedi.
- **2026-12-26 · 1.3.5** Sessiz kalma giderildi: 15 sn zaman aşımı, neden kartı, bağlantı tanısı; yeni eşleşen bilgisayarın kendi bağlantısı kabul edilir.
- **2026-12-21 · 1.3.4** Bütün ekranlar tek sayfa; ek tuşlar panellerde; yön halkasına binen kart kaldırıldı.
- **2026-12-21 · 1.3.3** Baştan yeni görünüm; güncelleme denetimi GitHub API sınırına takılınca yönlendirmeden okur.
- **2026-12-21 · 1.3.2** Mutlak fare raporu kaldırıldı, sistem raporu; kaydırma alanı, hava faresi, hızlı yazma, kısayol grupları, sayı tuşları.
- **2026-12-21 · 1.3.1** Yalnız seçili cihaza bağlanma; dört sekmeli yeni düzen.
- **2026-12-21 · 1.3.0** Yalnız Android: klavye, fare, touchpad, kumanda, cihaz profilleri. ESP32 ve komut sunucusu kaldırıldı.
- **2026-12-19/20** ESP32 programı 1.0.0-1.0.7 (bağlantı kararlılığı, takılı tuş koruması). Artık bu depoda değil.
- **2026-12-19 · 1.2.0** Kendini güncelleme ve kalıcı imza anahtarı.
- **2026-12-19 · 1.1.0-1.1.3** Fare, komut sunucusu, ekran kapalıyken çalışma, açılışta başlama.
- **2026-12-19 · 1.0.0-1.0.1** İlk sürüm: Bluetooth makro klavye; yalnız seçilen bilgisayara bağlanma.

## 12. Commit geçmişi

30 Aralık 2026'ya kadar olan bütün commit'ler; sonrası için `git log`.

- 2026-12-25 `1f536e4` Windows uyumu: QoS (WearMouse ayarlari), bilinmeyen rapor istegine hata, cikis raporlari; bilgisayardan baslatilan eslesmede telefondan baglan; eslestirirken gecici 'MaCRoBLue Klavye-Mouse' adi; Ekle penceresi hizmeti hazirlayip telefonu gorunur yapar
- 2026-12-25 `ff2d9f5` Baglanti tanisi: olay gunlugu ve tani satiri (Ayarlar > Baglanti tanisi, panoya kopyala)
- 2026-12-25 `a141103` Baglanti: sessiz kalma; hizmet hazir degilse baslat, 15 sn zaman asimi, neden ve cozum karti (Tekrar dene, Bluetooth ayarlari), eslesme hatasi mesaji; yeni eslesen bilgisayarin kendi baglantisini kabul et
- 2026-12-21 `e00ff39` Derleme duzeltmesi
- 2026-12-21 `6ab5be4` Tek ekran: kumanda ve klavye kaydirmasiz sigar; ek tuslar ve tum kisayollar panelde; gereksiz durum karti kaldirildi
- 2026-12-21 `1137bb8` Yeni gorunum: koyu cam tema, degrade vurgu, hap bicimli alt gezinme, yeni baslik ve cihaz kartlari, parlayan touchpad, kumanda halkasi, kisayol kutucuklari, basinca kuculen tuslar
- 2026-12-21 `f1ea770` Guncelleme: GitHub API sinira takilir ya da hata verirse surumu /releases/latest yonlendirmesinden al
- 2026-12-21 `2bee498` README: yeni ozellikler
- 2026-12-21 `89e7ecf` Uyumluluk: mutlak fare raporu kaldirildi, sistem (uyku/kapat) raporu; kumandada kaydirma alani, touchpad'de hava faresi, hizli yazma, kisayol gruplari, sayi tuslari, ekran acik
- 2026-12-21 `9b0b37d` Arayuz: kaydirarak sekme gecisi, yeni kumanda duzeni (yon halkasi, ses/kanal rocker), touchpad parmak gostergesi; cihaz degistirmede secim kaydi
- 2026-12-21 `c569357` Otomatik baglanma yalniz secili cihaza; secilmemis cihazin kendiliginden baglanmasi reddedilir
- 2026-12-21 `fe0e88b` Touchpad: suspend cagrisi duzeltmesi
- 2026-12-21 `4d7c156` Yalniz Android: klavye + mouse + touchpad + kumanda, cihaz profilleri, kolay eslesme; ESP32 ve komut sunucusu kaldirildi
- 2026-12-20 `b3d5359` ESP32 1.0.7: takili tus korumasi, guvenilir BLE gonderimi, insan tus zamanlamasi
- 2026-12-20 `eab8520` ESP32 1.0.6: BLE olay kaydı ve takılı bağlantı toparlama, USB/Wi-Fi komut dinleme düğmeleri, kurulum modu kontrolü, seri porta yalnız yanıt
- 2026-12-20 `9be075d` ESP32 1.0.5: BLE bağlantı durumu gerçek bağlantı sayısından, tek bağlantı, toleranslı bağlantı parametreleri, reklam bekçisi; Wi-Fi PMF kapalı (neden 209), yeniden başlama nedeni kaydı
- 2026-12-20 `9c01730` ESP32 1.0.4: uzun çalışma — Wi-Fi kenar algılama (mDNS hatasında döngüsel soket sıfırlama hatası giderildi), aynı IP'de bağlantıları koru, yazılım bekçisi 90 sn, istemci zaman aşımı, heap parçalanma koruması
- 2026-12-20 `c03488d` ESP32 1.0.3: Wi-Fi yeniden bağlanma bekçisi, TCP keepalive/istemci temizliği, watchdog, bellek koruması, teşhis bilgileri
- 2026-12-19 `91e20b5` ESP32: mutlak konum için kalem (digitizer) kipi, ABSMODE, kurulum ağı kapanışı, eşleşme günlüğü
- 2026-12-19 `5cac492` Talimat ve README: ESP32 sürümü
- 2026-12-19 `838feab` ESP32 DevKit V1 firmware: BLE klavye+fare, TCP/seri komut protokolü, Improv Wi-Fi, tarayıcıdan yükleme sayfası
- 2026-12-19 `bb2940c` 1.2.0: otomatik güncelleme (açılışta + 6 saatte bir indir, kurulum ekranı/bildirim)
- 2026-12-19 `0b4349b` 1.1.3: telefon açılınca ve güncellemede hizmet kendiliğinden başlar
- 2026-12-19 `7dc7949` 1.1.2: sunucu durumu ana ekranda, ekran kapalıyken çalışma, TCP yeniden deneme, SPP eşleştirme notu
- 2026-12-19 `66a17b9` Talimat: iletişim PR bağlantısı (#1)
- 2026-12-19 `ce23e9e` Talimat: talepler ve iletişim bölümü
- 2026-12-19 `d89febc` 1.1.1: komut sunucusunda erişim anahtarı kaldırıldı, sunucular varsayılan açık
- 2026-12-19 `3c931ed` 1.1.0: fare (mutlak + göreli), TCP/Bluetooth komut sunucusu, yapay zekâ protokol talimatı
- 2026-12-19 `27edae5` Bağlantı: yalnız seçilen bilgisayara bağlan, kopma hatasını düzelt (1.0.1)
- 2026-12-19 `33dc3e8` MaCRoBLue: Bluetooth HID makro klavye uygulaması (ilk sürüm)

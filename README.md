# MaCRoBLue

Android telefonu bilgisayara, TV'ye ve diğer akıllı cihazlara **Bluetooth klavye + mouse + touchpad + uzaktan kumanda** olarak bağlayan uygulama. Android TV / Google TV'yi Wi‑Fi üzerinden, TV'de hazır gelen kumanda hizmetiyle yönetir. Karşı cihaza hiçbir yazılım kurulmaz; telefon standart bir Bluetooth klavye/mouse olarak görünür.

## Kurulum
1. [Releases](../../releases) sayfasından son `MaCRoBLue-x.y.z.apk` dosyasını indirip kurun.
2. Uygulamayı açın, Bluetooth ve bildirim izinlerini verin. Bluetooth kapalıysa uygulama açmayı ister.
3. **Cihaz ekle**:
   - **Android TV / Google TV (Wi‑Fi):** TV ve telefon aynı ağda olsun, TV'yi listeden seçin, ekranında çıkan 6 haneli kodu yazın.
   - **Bilgisayar, tablet, diğer (Bluetooth):** uygulama telefonu "MaCRoBLue Klavye-Mouse" adıyla görünür yapar. Karşı cihazın Bluetooth ayarlarından bu adı seçip iki ekranda onaylayın; bağlantı kendiliğinden kurulur.

## Kullanım
- **Cihaz şeridi (üstte, tablette yanda):** bağlanılan her cihaz profil olarak kaydedilir. Dokununca o cihaza geçer ve tuşlar yalnız ona gider; TV ile bilgisayar arasında geçiş beklemeden olur, iki Bluetooth cihazı arasında kısa bir yeniden bağlanma vardır; basılı tutunca ad değiştir / bağlantıyı kes / kaldır. Her cihaz en son kullandığınız ekranla açılır.
- **Kumanda:** yön tuşları, Tamam, geri, ana sayfa, menü, güç, ses, sessiz, kanal, oynat/duraklat, ileri/geri sar, önceki/sonraki, parlaklık, arama.
- **Touchpad:** tek parmak imleç, dokun = tık, iki parmakla dokun = sağ tık, üç parmak = orta tık, iki parmak kaydırma, basılı tutup kaydır = sürükle; sağda kaydırma şeridi, altta sol/orta/sağ tuşlar.
- **TV'de touchpad:** kaydırma yön tuşu, dokunma Tamam, iki parmak geri, üç parmak ana ekran.
- **Klavye:** yazdığınız anında gönderilir; Ctrl/Shift/Alt/Win, özel tuşlar, F tuşları, hazır kısayollar ve telefon panosundaki metni yazma.
- **Kumanda kaydırma alanı:** TV kumanda uygulamalarındaki gibi; kaydırınca yön tuşu, dokununca Tamam.
- **Hava faresi:** telefonu çevirerek imleci yürütme (jiroskop).
- **Hızlı yazma:** kumanda ve touchpad ekranından sekme değiştirmeden yazma.
- **Kısayol grupları:** düzenleme, tarayıcı, sunum, pencere; bilgisayarı kilitle / uyku / kapat; sayı tuşları.
- **Makro:** tuş dizilerini zamanlamayla tekrar tekrar çalıştırma.
- **Bildirim kumandası:** uygulamayı açmadan, bildirimden ve kilit ekranından ses, sessiz, önceki, oynat/duraklat, sonraki; genişletince cihaz seçimi, TV'de geri, ana ekran ve kanal.
- Uygulama açıkken telefonun ses tuşları bağlı cihazın sesini değiştirir (Ayarlar'dan kapatılabilir).
- Otomatik bağlanma: açılışta ve bağlantı koptuğunda yalnız seçtiğiniz cihaza bağlanır; başka cihaza kendiliğinden geçmez.

## Uyumluluk
Telefon standart klavye + fare + medya + sistem tuşu olarak görünür: Windows, macOS, Linux, Android, Samsung/LG akıllı TV'ler, iPad/iPhone. Android TV ve Google TV için Wi‑Fi yolu önerilir. Bağlıyken ekran açık kalır (Ayarlar'dan kapatılabilir).

## Not
1.3.2 ile tuş tanımı değişti (uyumluluk için). Önceden eşleşmiş bir cihazda medya tuşları çalışmazsa telefonu o cihazın Bluetooth listesinden kaldırıp yeniden eşleştirin.

## Gereksinimler
Android 9 veya üzeri, Bluetooth HID Device profilini destekleyen bir telefon (Pixel cihazlar destekler).

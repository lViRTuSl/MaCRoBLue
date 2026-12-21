# MaCRoBLue

Android telefonu bilgisayara, TV'ye ve diğer akıllı cihazlara **Bluetooth klavye + mouse + touchpad + uzaktan kumanda** olarak bağlayan uygulama. Karşı cihaza hiçbir yazılım kurulmaz; telefon standart bir Bluetooth klavye/mouse olarak görünür.

## Kurulum
1. [Releases](../../releases) sayfasından son `MaCRoBLue-x.y.z.apk` dosyasını indirip kurun.
2. Uygulamayı açın, Bluetooth ve bildirim izinlerini verin. Bluetooth kapalıysa uygulama açmayı ister.
3. **Cihaz ekle**: yakındaki görünür cihazlar listelenir; birine dokunun, eşleşme isteğini iki tarafta onaylayın, bağlantı kendiliğinden kurulur.

## Kullanım
- **Cihaz şeridi (üstte, tablette yanda):** bağlanılan her cihaz profil olarak kaydedilir. Dokununca o cihaza geçer; basılı tutunca ad değiştir / bağlantıyı kes / kaldır. Her cihaz en son kullandığınız ekranla açılır.
- **Kumanda:** yön tuşları, Tamam, geri, ana sayfa, menü, güç, ses, sessiz, kanal, oynat/duraklat, ileri/geri sar, önceki/sonraki, parlaklık, arama.
- **Touchpad:** tek parmak imleç, dokun = tık, iki parmakla dokun = sağ tık, üç parmak = orta tık, iki parmak kaydırma, basılı tutup kaydır = sürükle; sağda kaydırma şeridi, altta sol/orta/sağ tuşlar.
- **Klavye:** yazdığınız anında gönderilir; Ctrl/Shift/Alt/Win, özel tuşlar, F tuşları, hazır kısayollar ve telefon panosundaki metni yazma.
- **Makro:** tuş dizilerini zamanlamayla tekrar tekrar çalıştırma.
- Uygulama açıkken telefonun ses tuşları bağlı cihazın sesini değiştirir (Ayarlar'dan kapatılabilir).
- Otomatik bağlanma: açılışta ve bağlantı koptuğunda yalnız seçtiğiniz cihaza bağlanır; başka cihaza kendiliğinden geçmez.

## Not
Bu sürümle tuş tanımı değişti (medya tuşları eklendi). Önceden eşleşmiş bir cihazda medya tuşları çalışmazsa telefonu o cihazın Bluetooth listesinden kaldırıp yeniden eşleştirin.

## Gereksinimler
Android 9 veya üzeri, Bluetooth HID Device profilini destekleyen bir telefon (Pixel cihazlar destekler).

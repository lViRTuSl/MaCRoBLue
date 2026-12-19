# MaCRoBLue

Android telefonu bilgisayara **gerçek bir Bluetooth klavye** olarak bağlayan makro uygulaması. Bilgisayara hiçbir yazılım kurulmaz; Windows telefonu standart klavye olarak görür.

## Kurulum
1. [Releases](../../releases) sayfasından son `MaCRoBLue-x.y.z.apk` dosyasını indirip kurun.
2. Uygulamayı açın, Bluetooth ve bildirim izinlerini verin.
3. **Yeni eşleştir**'e basın; bilgisayarda *Ayarlar → Bluetooth ve cihazlar → Cihaz ekle* ile telefonunuzu seçin.
4. Sonraki açılışlarda uygulama son bilgisayara kendiliğinden bağlanır.

## Kullanım
- **Makro satırı ekle** ile yeni satır açın, **+ Tuş** ile tuşları sırayla ekleyin.
- Tuşa dokunarak birleşik tuş (Ctrl/Shift/Alt…), özel bekleme, sıra değişikliği veya silme yapın.
- **Zamanlama ve döngü** bölümünden bekleme, rastgele sapma, basılı tutma süresi ve tekrar sayısını ayarlayın.
- Satırdaki ▶ yalnız o satırı, alttaki **Tümünü başlat** ise açık (anahtarı etkin) tüm satırları başlatır. Her satır kendi döngüsünde çalışır.
- Uygulama kapalıyken bildirimden veya hızlı ayarlar kutucuğundan başlatıp durdurabilirsiniz.

## Gereksinimler
Android 9 veya üzeri, Bluetooth klavye (HID Device) profilini destekleyen bir telefon (Pixel cihazlar destekler).

## Komut protokolü

Başka bir programdan veya yapay zekâdan TCP / Bluetooth seri bağlantıyla tuş ve fare komutu göndermek için: [docs/AI_KOMUT_PROTOKOLU.md](docs/AI_KOMUT_PROTOKOLU.md)

## ESP32 sürümü

Telefon yerine ESP32 DevKit V1 kullanmak için tarayıcıdan tek tıkla yükleme: https://lvirtusl.github.io/MaCRoBLue/ (kaynak: `esp32/`).

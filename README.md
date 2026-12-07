# Game Caption

Game Caption, ekrandaki İngilizce oyun altyazılarını telefonda okuyup Türkçeye çevirir. Telefonda metin ve isteğe bağlı Türkçe sesli okuma sunar; çeviri metnini aynı yerel ağdaki Android TV / Google TV uygulamasına da gönderir. Oyun dosyalarına, konsola veya HDMI sinyaline müdahale etmez.

## Kurulum ve kullanım

1. **TV:** Android TV / Google TV’ye TV APK’sını yükleyin ve **Game Caption TV**’yi açın. Eşleştirme kodu ve IP adresi ana ekranda görünür.
2. **Telefon:** Telefon APK’sını yükleyin ve telefonu TV ile aynı yerel ağa bağlayın. Bulunan TV’yi seçin veya TV’nin IP adresini yazın. TV’deki dört haneli kodu girip **TV’ye bağlan** düğmesine basın.
3. **Kontrol:** **Test altyazısı gönder** ile telefon ve TV’nin aynı Türkçe metni gösterdiğini doğrulayın. TV’de **Tam ekran altyazı** ayrı bir altyazı ekranı açar.
4. **Xbox Remote Play / başka bir ekran akışı:** Oyunda İngilizce altyazıları açın. Telefonda **Ekranı oku** düğmesine basın, üst katman ve tüm ekran paylaşımı izinlerini verin, ardından oyunun akışına geçin. Yeşil kutuyu kenarından hareket ettirip sağ alt köşesinden boyutlandırın. Durdurmak için uygulamadaki **Durdur** düğmesini veya ekran yakalama bildirimini kullanın.
5. **Kamera:** **Kamerayı kullan** düğmesine basın ve arka kamerayı altyazıya doğrultun. Yeşil bölgeyi önizleme üzerinde yukarı/aşağı kaydırabilirsiniz. Bu mod telefon uygulaması görünürken çalışır.
6. **Ses ve görünüm:** Telefon ayarlarından Türkçe sesli okumayı açabilir, okuma hızını ve TV yazı boyutunu değiştirebilirsiniz. TV’de görünüm ayarlarından yazı boyutu, konum ve arka plan opaklığını ayarlayabilirsiniz.

İlk kullanımda İngilizce–Türkçe ML Kit modelini indirmek için internet gerekir. İndirme tamamlandıktan sonra OCR ve çeviri cihazda çalışır. Ses için Android’de Türkçe TTS sesi kurulu olmalıdır.

## TV üst katmanı ve sınırlamalar

- **Üst katmanı aç**, izin veren TV’lerde altyazıyı diğer Android uygulamalarının üzerinde gösterir. Bazı TV’ler bu izni sunmaz veya HDMI girişinde Android pencerelerini göstermez. Bu APK **HDMI girişinin üzerine altyazı yazmayı garanti etmez**. Tam ekran modu kendi penceresidir; aynı panelde HDMI oyunu ile yan yana veya üst üste görünmeyebilir.
- Xbox Remote Play görüntüsünü bu uygulama açmaz. Remote Play veya diğer konsol akışını ayrı uygulamada başlatın. Android’in korumalı ekranları MediaProjection’a siyah gelebilir; bu durumda kamera modunu kullanın. Telefon ekranının açık kalması gerekir.
- Okuma alanını yalnızca altyazıya daraltın. Çok kısa görünen, stilize veya arka planla düşük kontrastlı metinler atlanabilir. Oyun menülerini okumak için alanı o metnin üzerine taşıyabilirsiniz; menülere özel tanıma veya arayüz bindirmesi yoktur.
- Bu sürüm Android telefon ve Android TV / Google TV içindir; iOS, Samsung Tizen, LG webOS/tarayıcı, hazır oyun paketleri, abonelik ve sunucu tabanlı AI çevirisi içermez.
- TV bağlantısı yerel ağda şifrelenmemiş WebSocket kullanır (TCP 8756). Yalnızca güvendiğiniz ağlarda kullanın ve bağlantı noktasını internete açmayın. Görüntüler kaydedilmez veya TV’ye gönderilmez; ağdan eşleştirme, altyazı metni ve görünüm ayarı geçer. Ağ istemcileri yalıtıyorsa otomatik keşif veya bağlantı çalışmaz.

## Mimari ve derleme

- `phone`: MediaProjection / CameraX → seçili bölge → ML Kit Latin OCR → kararlılık ve yinelenen metin filtresi → ML Kit EN→TR → Compose, Türkçe TTS ve OkHttp.
- `tv`: NSD ilanı, dört haneli eşleştirme kodu ve WebSocket alıcısı → Compose tam ekran ve isteğe bağlı Android üst katmanı.
- `shared`: Kotlin serialization mesaj protokolü, NSD/port sabitleri ve birim testleri olan altyazı filtresi.

JDK 17 ve Android SDK Platform 35 ile depo kökünden (Gradle eksik Build-Tools paketini kurabilir):

```sh
./gradlew assembleDebug :shared:test :tv:testDebugUnitTest
```

APK’lar: `phone/build/outputs/apk/debug/phone-debug.apk` ve `tv/build/outputs/apk/debug/tv-debug.apk`. Minimum Android API 24’tür.

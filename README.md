# Game Caption

Game Caption, ekrandaki İngilizce oyun altyazılarını telefonda okuyup Türkçeye çevirir. Telefonda metin ve isteğe bağlı Türkçe sesli okuma sunar; çeviri metnini aynı yerel ağdaki Android TV / Google TV uygulamasına da gönderir. Oyun dosyalarına, konsola veya HDMI sinyaline müdahale etmez.

## Kurulum ve kullanım

1. **TV:** Android TV / Google TV’ye TV APK’sını yükleyin ve **Game Caption TV**’yi açın. Eşleştirme kodu ve IP adresi ana ekranda görünür.
2. **Telefon:** Telefon APK’sını yükleyin ve telefonu TV ile aynı yerel ağa bağlayın. Bulunan TV’yi seçin veya TV’nin IP adresini yazın. TV’deki dört haneli kodu girip **TV’ye bağlan** düğmesine basın.
3. **Kontrol:** **Test altyazısı gönder** ile telefon ve TV’nin aynı Türkçe metni gösterdiğini doğrulayın. TV’de **Tam ekran altyazı** ayrı bir altyazı ekranı açar.
4. **Xbox Remote Play / başka bir ekran akışı:** Oyunda İngilizce altyazıları açın. Telefonda **Ekranı oku** düğmesine basın, üst katman ve tüm ekran paylaşımı izinlerini verin, ardından oyunun akışına geçin. Yeşil kutuyu kenarından hareket ettirip sağ alt köşesinden boyutlandırın. Durdurmak için uygulamadaki **Durdur** düğmesini veya ekran yakalama bildirimini kullanın.
5. **Kamera:** **Kamerayı kullan** düğmesine basın ve arka kamerayı altyazıya doğrultun. Yeşil bölgeyi önizleme üzerinde yukarı/aşağı kaydırabilirsiniz. Bu mod telefon uygulaması görünürken çalışır.
6. **Ses ve görünüm:** Telefon ayarlarından Türkçe sesli okumayı ve okuma hızını seçin. Telefonda **Ayarlar → TV altyazı görünümü** veya TV’de kumandayla **Görünüm ayarları** üzerinden yazı boyutu/rengi, yatay ve dikey konum, arka plan rengi/opaklığı, en fazla genişlik ve köşe yuvarlaklığı değişir. Üst/alt ve üç hazır stil seçilebilir. TV önizlemeyi gösterir ve son ayarları saklar.

İlk kullanımda İngilizce–Türkçe ML Kit modelini indirmek için internet gerekir. Sonrasında OCR ve çeviri cihazda çevrimdışı çalışır; ücretli API, hesap veya abonelik yoktur. TV’ye iletim için iki cihazın aynı yerel ağda olması gerekir; internet gerekmez. Ses için Android’de yerel Türkçe TTS sesi kurulu olmalıdır.

## Oyun telefonu, menüler ve akıllı bölgeler

1. **Akıllı bölgeler** altında “Oyun telefonu” adlı bir **Yerinde çeviri** bölgesi ekleyin. Ekran yakalamayı açın ve oyundaki telefonu açın.
2. Yeşil kutuyu oyun telefonu üzerine taşıyıp sağ alt köşesinden boyutlandırın. Bölge kaydedilir. Oyun telefonunu temsil eden ancak sık değişmeyen bir ekran açıkken, kayan **Referans al** düğmesine dokunun. Görüntünün kendisi değil, yerel bir 12×8 parlaklık/kenar özeti saklanır.
3. **Otomatik** seçildiğinde uygulama bölgeyi görsel olarak karşılaştırır; birkaç kare üst üste eşleşmeden geçiş yapmaz. Yanlış etkinleşirse eşiği yükseltin; hiç etkinleşmezse düşürün veya yeni referans alın. Kayan bölge düğmesi ve bildirimdeki **Bölge değiştir** düğmesiyle elle seçim de yapılabilir. Aynı anda bir bölge etkindir; otomatik eşleşme yoksa referanssız altyazı alanına dönülür.
4. Yerinde çeviri, tespit edilen metin bloklarını yaklaşık arka plan/yazı renkleriyle kaplar ve Türkçe metni sığacak boyuta ayarlar. Oyun fontunu, arka plan dokusunu veya metin düzenini birebir kopyalamaz. Telefon kendi çevirisini tekrar okumamak için yakalama anlarında kutuları kısa süre gizler. TV’de konumlar telefon görüntüsünün oranıyla eşlenir; siyah kenarlık, farklı en-boy oranı veya yayın ölçeklemesi hizayı değiştirebilir.

Bu özellik GTA 6’yı veya oyunun telefon açma olayını doğrudan tanımaz. Oyun güncellemeleri, HUD düzeni, animasyonlar, parlaklık ve farklı ekran oranları referansın yeniden alınmasını gerektirebilir. Oyuna özgü ince ayar için farklı ekranları ayrı adlarla kaydedebilirsiniz.

## HDMI modu ve TV sınırlamaları

- TV ana ekranındaki **HDMI modu**, Android TV’nin uygulamaya açık HDMI girişlerini ve bağlantı durumunu listeler. Önce bağlı, sonra beklemedeki girişler denenir; her grupta son elle seçilen giriş önceliklidir. Kumandayla başka giriş seçilebilir. Görüntü açılırsa altyazı ve yerinde kutular Game Caption’ın kendi penceresinde çizilir; üst katman izni gerekmez.
- Uygulama standart `TvInputManager` ve `TvView` / passthrough URI kullanır. AOSP’de bu API’lere istemci olarak erişmek özel donanım izni gerektirmez; `TV_INPUT_HARDWARE` sistem donanımı yönetimi içindir ve normal APK’ya verilmez. Bu, üreticinin HDMI girişini üçüncü taraf uygulamalara açacağını garanti etmez. Boş liste, kısıtlı içerik veya bağlantı hatasında **Tam ekran altyazıya geç** seçeneği vardır. Bu modda HDMI görüntüsü gösterilmez.

### Telefon olmadan HDMI çevirisi

**Game Caption HDMI** başlatıcı kısayolunu veya TV uygulamasındaki **HDMI modu** düğmesini açın. HDMI görüntüsü geldikten sonra **TV’de çevir: ekran paylaşımı** ile başlayın. TV Android’in ekran paylaşımı onayını ister; ardından **Oyuna dön** ile menüyü kapatın. Başarılı yakalamada yalnızca seçili bölge ML Kit ile okunur. TV’nin ilk İngilizce–Türkçe model indirmesi için internet gerekir. **Geri** tuşu menüyü, **TV çevirisini durdur** yakalamayı kapatır.

Ekran paylaşımı görüntüyü vermezse **PixelCopy**’yi elle seçebilirsiniz; uygulama önce HDMI video yüzeyini, sonra pencereyi okumayı dener. Otomatik geçiş yapılmaz. TV üreticisi veya korumalı kaynaklar her iki yöntemi de engelleyebilir; ADB ekran görüntüsünde HDMI görünmesi tek başına uygulamaların bu yüzeyi okuyabileceğini göstermez. Yetkili geliştirme cihazında `adb -s TV_SERI shell appops set com.gamecaption.tv PROJECT_MEDIA allow` bazı Android sürümlerinde ekran paylaşımı tercihine etki edebilir; OEM ekran paylaşımı bileşeni yoksa onu kurmaz ve Android 14+ ekran paylaşımı akışının yerine geçmez. Yalnızca test sonrası eski durumu geri getirmek için `adb -s TV_SERI shell appops set com.gamecaption.tv PROJECT_MEDIA default` kullanın. Uygulama ve kurulum betikleri bu işlemi otomatik yapmaz.

Üstte veya menüdeki yazıyı denemek için **Tüm ekranı tara** seçeneğini açın ve oyuna dönün. Varsayılan **Altyazı** alanı ekranın altındadır. Oyun görüntüsü açıkken birkaç saniye bekleyin, ardından **Geri → Teşhis: kareyi kaydet** ile son kareyi ve seçili alanı uygulamanın harici dosya dizinine kaydedin: `/sdcard/Android/data/com.gamecaption.tv/files/hdmi-frame.png` ve `/sdcard/Android/data/com.gamecaption.tv/files/hdmi-crop.png`. Bu PNG’ler ekranda görünen içeriği içerir. `adb -s TV_SERI logcat -v time -s GameCaption` ile yakalama yöntemi, kare numarası, ortalama parlaklık, OCR metin uzunluğu ve kapanma kayıtlarını görebilirsiniz.

**TV bölge ve altyazı ayarları** kumandayla birden çok alan seçer, konum ve boyutu değiştirir, altyazı/yerinde çeviri türünü seçer ve referans alır. Referans için oyun ekranını istenen durumda bırakın. **Otomatik** seçeneği eşik ve tekrarlanan karelerle eşleşmeye çalışır. Bağlanan telefon **Ayarlar → TV HDMI bölgeleri** ile aynı TV ayarlarını düzenleyebilir. Referans isteği, TV’de HDMI çevirisi çalışırken bir sonraki uygun karede uygulanır.

- **Üst katmanı aç**, izin veren TV’lerde altyazıyı diğer Android uygulamalarının üzerinde gösterir. Bazı TV’ler bu izni sunmaz veya HDMI girişinde Android pencerelerini göstermez. Bu APK **HDMI girişinin üzerine altyazı yazmayı garanti etmez**. Tam ekran modu kendi penceresidir; aynı panelde HDMI oyunu ile yan yana veya üst üste görünmeyebilir.
- Xbox Remote Play görüntüsünü bu uygulama açmaz. Remote Play veya diğer konsol akışını ayrı uygulamada başlatın. Android’in korumalı ekranları MediaProjection’a siyah gelebilir; bu durumda kamera modunu kullanın. Telefon ekranının açık kalması gerekir.
- Okuma alanını yalnızca ilgili metne daraltın. Çok kısa görünen, stilize veya arka planla düşük kontrastlı metinler atlanabilir.
- Bu sürüm Android telefon ve Android TV / Google TV içindir; iOS, Samsung Tizen, LG webOS/tarayıcı, hazır oyun paketleri, abonelik ve sunucu tabanlı AI çevirisi içermez.
- TV bağlantısı yerel ağda şifrelenmemiş WebSocket kullanır (TCP 8756). Yalnızca güvendiğiniz ağlarda kullanın ve bağlantı noktasını internete açmayın. Görüntüler kaydedilmez veya TV’ye gönderilmez; ağdan eşleştirme, altyazı metni ve görünüm ayarı geçer. Ağ istemcileri yalıtıyorsa otomatik keşif veya bağlantı çalışmaz.

## Mimari ve derleme

- `phone`: MediaProjection / CameraX → seçili bölge → ML Kit Latin OCR → kararlılık ve yinelenen metin filtresi → ML Kit EN→TR → Compose, Türkçe TTS ve OkHttp.
- `tv`: NSD ilanı, dört haneli eşleştirme kodu ve WebSocket alıcısı → Compose tam ekran, desteklenen TV’lerde HDMI modu ve isteğe bağlı Android üst katmanı.
- `shared`: Kotlin serialization mesaj protokolü, altyazı filtresi, bölge eşleştirme ve yazı boyutu hesaplama. Protokol v2 görünüm ayarlarını ve yerinde çeviri kutularını, v3 TV güncelleme dosyasını taşır; v1 ile eşleşmede metin ve yazı boyutu çalışmaya devam eder.

JDK 17 ve Android SDK Platform 35 ile depo kökünden (Gradle eksik Build-Tools paketini kurabilir):

```sh
./gradlew assembleDebug :shared:test :tv:testDebugUnitTest
```

APK’lar: `phone/build/outputs/apk/debug/phone-debug.apk` ve `tv/build/outputs/apk/debug/tv-debug.apk`. Minimum Android API 24’tür.

## Bilgisayardan yetkili kurulum

1. Bilgisayarınıza [Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools) kurun ve `adb` komutunun PATH üzerinde olduğunu doğrulayın. APK’ları yukarıdaki yollarda bulundurun.
2. TV’de geliştirici seçeneklerinden USB/ağ veya kablosuz hata ayıklamayı açın; bilgisayarın bağlantısını **cihazda onaylayın**. TV’nin gösterdiği IP ve bağlantı portunu kullanın. Kablosuz hata ayıklamada cihaz eşleştirme istiyorsa önce `adb pair IP:EŞLEŞTİRME_PORTU` çalıştırın; kurulumda ayrı **bağlantı portu** kullanılır. Telefonda USB ile bağlanıp `adb devices` çıktısındaki seri numarasıyla ya da yetkilendirilmiş kablosuz bağlantıyla kurabilirsiniz.
3. macOS/Linux: `bash scripts/install.sh --tv 192.168.1.40:5555 --phone TELEFON_SERİ_NO`
   Windows PowerShell: `.\scripts\install.ps1 -Tv 192.168.1.40:5555 -Phone TELEFON_SERİ_NO`
   Yalnız bir cihaza kurmak için diğer parametreyi vermeyin. Açıkça isterseniz `--overlay` / `-Overlay`, `--camera` / `-Camera`, `--notifications` / `-Notifications` seçenekleriyle ilgili izinleri denetimli olarak verebilirsiniz. Android ekran paylaşımı onayı atlanmaz; her yeni ekran yakalamada Android’in onayını verin. Kurulumdan sonra kablosuz hata ayıklamayı kapatın. Kurulum betikleri cihazın iznini veya üretici kısıtlarını aşmaz.

ADB açılamıyorsa ve TV bilinmeyen uygulama kurulumuna izin veriyorsa [Downloader by AFTVnews](https://play.google.com/store/apps/details?id=com.esaba.downloader) ile yayımlanmış **doğrudan TV APK HTTPS bağlantısı** açılabilir. TV bu yükleme yöntemini de engelliyorsa, uygulama bu kısıtlamayı aşamaz.

## Uygulama içinden güncelleme

- İlk kurulumda aynı dağıtım imzasıyla oluşturulmuş **release** APK kullanın. Debug ve release imzaları farklıdır; debug kurulumundan release'e geçerken eski uygulamayı kaldırmak gerekir ve yerel ayarlar silinebilir.
- Telefon ve TV ana ekranı açıldığında ve açık kaldığı sürece 6 saatte bir HTTPS manifestini kontrol eder. Yeni sürüm varsa **Güncelleme var** görünür. Android isterse Game Caption için **Bilinmeyen uygulama yükleme** iznini verin ve sistem kurulumunu onaylayın. Bazı üreticiler bunu kısıtlayabilir. Çeviri, güncelleme sunucusu kapalıyken de çevrimdışı çalışır.
- TV internete çıkamıyorsa ama telefonla aynı yerel ağdaysa: eşleştirin, telefonda **Ayarlar → TV güncellemesini gönder** seçin. Telefon APK’yı indirir ve yerel ağdan TV’ye gönderir. TV ana ekranda dosyanın kurulumu için onay ister; bu yöntem de TV’nin Android izinlerini atlamaz.
- Uygulamalar en son [GitHub Releases](https://github.com/mansurogluefe/game-caption/releases/latest) sürümündeki `game-caption-updates.json` dosyasını kontrol eder. Manifest ve APK’lar yayımlanmadan internetten güncelleme yapılamaz.
- Linux/macOS üzerinde JDK, Android SDK ve Python 3 ile: `bash scripts/release.sh 6 0.2.4 v0.2.4`. Her sürümde temel kodu artırın. İsteğe bağlı `GAME_CAPTION_RELEASE_NOTES` değişkenini verin. `build/release/6` içindeki dört bağımsız APK’yı ve JSON’u aynı GitHub etiketiyle yayımlayın; manifest, APK’ların bu etikete ait indirme adreslerini içerir. Betik ilk çalışmada `~/.android-keys/game-caption.p12` anahtarı oluşturur, sonraki çalışmalarda aynısını kullanır. Anahtarı ve parolasını güvenli şekilde yedekleyin; depoya eklemeyin.
- Doğru APK’yı seçmek için `adb -s CIHAZ_SERI shell getprop ro.product.cpu.abilist` çalıştırın. İlk desteklenen ARM ABI’sine göre `armeabi-v7a` veya `arm64-v8a` dosyasını seçin. Kurulum için tek APK yeterlidir. v5’in Android sürüm kodları sırasıyla 51 ve 52’dir (temel kod × 10 + ABI numarası). v4 ve daha eski kurulumlarda, ABI’ye ayrılmış HTTPS manifestine geçmek için v5’i bir kez elle kurun. Sonraki çevrimiçi güncellemeler cihazın, yerel ağ güncellemeleri eşleşen TV’nin ABI listesinden doğru APK’yı seçer. APK’lar SHA-256, paket adı, daha yüksek sürüm kodu ve kurulu uygulamanın imzasına göre doğrulanır.

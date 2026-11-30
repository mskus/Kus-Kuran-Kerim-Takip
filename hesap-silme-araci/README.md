# Yerel Hesap Silme Yardımcısı

Google Şifre Yöneticisi’nden dışa aktarılan CSV dosyasındaki hesapları Mac bilgisayarınızda **tamamen yerel** olarak envantere almanızı, silme sayfalarını bulmanızı ve her hesapta kontrol sizde kalacak şekilde silme sürecini hızlandırmanızı sağlayan ilk sürüm araç.

## Güvenlik ve Gizlilik İlkeleri

- **Tamamen yerel:** Sunucu yalnızca `127.0.0.1` üzerinde çalışır; dış sunucu, analitik veya üçüncü taraf API çağrısı yapmaz.
- **CSV kopyalanmaz ve değiştirilmez:** Seçtiğiniz CSV dosyası yalnızca bellekte okunur; proje klasörüne kopyalanmaz.
- **Parolalar saklanmaz ve gösterilmez:** Parolalar kalıcı SQLite veritabanına (`data/state.db`), işlem geçmişine, loglara veya dışa aktarılan raporlara **asla** yazılmaz ve hiçbir ekranda gösterilmez.
- **Alan adı doğrulaması:** Siteye özel akışlarda parola yalnızca HTTPS üzerinden ve mevcut sayfanın resmi alan adıyla eşleştiği doğrulandıktan sonra yazılır.
- **CAPTCHA ve doğrulama:** CAPTCHA, SMS/e-posta kodu, 2FA veya güvenlik sorusu tespit edildiğinde otomasyon durur ve kontrolü size bırakır.
- **Tekil son onay:** Toplu silme onayı yoktur; her hesap için platform ve kullanıcı adı gösterilerek ayrı onay alınır.
- **Temizlik hatırlatması:** İşiniz bittiğinde arayüzdeki **Geçici Verileri Temizle** düğmesine basın ve dışa aktardığınız Google Şifre Yöneticisi CSV dosyasını bilgisayarınızdan güvenli biçimde silin. *(Python/işletim sistemi bellek yönetimi nedeniyle RAM'in fiziksel olarak sıfırlandığı garanti edilmez.)*

## Kurulum ve Çalıştırma (macOS)

1. Proje klasörüne geçin:
   ```bash
   cd "hesap-silme-araci"
   ```
2. (Önerilen) Sanal ortam oluşturun ve Playwright’ı kurun:
   ```bash
   python3 -m venv .venv
   source .venv/bin/activate
   pip install -r requirements.txt
   playwright install chromium
   ```
   > Not: Playwright kurmadan da aracı başlatıp CSV envanterini, arama/filtrelemeyi ve parolasız rapor dışa aktarımını kullanabilirsiniz; yalnızca tarayıcı otomasyonu için Playwright gerekir.
3. Uygulamayı başlatın:
   ```bash
   python3 run.py
   ```
   Tarayıcınız otomatik olarak `http://127.0.0.1:8765` adresinde açılır. Durdurmak için terminalde `Ctrl+C` tuşlarına basın.

## Adım Adım Kullanım

1. **CSV Seçme:** Üst çubuktaki **CSV Dosyası Seç** düğmesine tıklayıp Google Şifre Yöneticisi dışa aktarımınızı seçin (`url`, `username`, `password` sütunları otomatik tanınır).
2. **Sırayı Gözden Geçirme:**
   - Kayıtlar alan adına göre gruplanır; aynı alan adındaki farklı kullanıcı adları ayrı hesap satırları olarak görünür.
   - Arama kutusu ve durum filtresiyle 500–600 hesap arasında anlık arama yapabilirsiniz.
   - **Öneri** olarak işaretlenen silme bağlantılarını inceleyip doğruysa **Bağlantıyı Doğrula** düğmesiyle onaylayın.
3. **Bir Hesabı Başlatma:** Bir hesabın yanındaki **Başlat** düğmesine tıklayın. Hesaplar sırayla ve tek tek işlenir; geçici (çerez saklamayan) bir Chromium penceresi açılır.
   - Siteye özel akış varsa ve parola bellekteyse yalnızca resmi alan adı doğrulandıktan sonra giriş denenir.
   - Siteye özel akış yoksa genel form doldurma denenmez; açılan tarayıcıda elle giriş yapmanız beklenir.
4. **Elle Kontrolü Devralma ve Son Onay:**
   - CAPTCHA, SMS/e-posta doğrulaması veya beklenmedik bir sayfa çıktığında işlem durur; açılan tarayıcı penceresinde adımı elle tamamlayın.
   - Silme sayfasına ulaştığınızda arayüzden **Son Silme Onayı Ver** penceresini açıp o tek hesap için onayınızı kaydedin, tarayıcıda silme işlemini tamamlayın ve **Tamamlandı İşaretle** düğmesine basın.
5. **Rapor ve Temizlik:** İşiniz bittiğinde **Parolasız Rapor (CSV)** ile parolasız özet indirebilir, **Geçici Verileri Temizle** ile aktif tarayıcıyı kapatıp bellek referanslarını temizleyebilirsiniz.

## Bilinen Sınırlar (İlk Sürüm)

- **Siteye özel akış kapsamı sınırlıdır:** İlk sürümde yalnızca örnek olarak `github.com` ve `reddit.com` için konservatif giriş akışı tanımlıdır. Diğer sitelerde güvenlik gereği genel form doldurma yapılmaz; araç doğrulanan sayfayı açıp kontrolü size bırakır.
- **Yerel silme dizini çevrimdışıdır:** `data/deletion_directory.json` yaklaşık 27 yaygın platformun silme/yardım bağlantısını içerir; dizinde olmayan siteler için silme sayfasını tarayıcıdan kendiniz bulmanız gerekir.
- **Çökme/yeniden başlatma sonrası parolalar:** Parolalar diske yazılmadığı için uygulama kapatılıp yeniden açıldığında hesap kuyruğu, durumlar ve işlem geçmişi korunur; ancak özel akışlarda otomatik parola doldurma kullanmak isterseniz CSV dosyasını belleğe yeniden seçmeniz gerekir.
- **Bellek sıfırlama garantisi yoktur:** Python bellek modeli nedeniyle `Geçici Verileri Temizle` işlemi uygulama referanslarını kaldırır ancak RAM'in fiziksel olarak sıfırlandığını garanti etmez.

# Kuş Kur’an-ı Kerim 📖🕊️

Modern, hızlı ve kelime kelime ses senkronizasyonlu Kur’an-ı Kerim takip ve dinleme Android uygulaması.

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Platform Android" />
  <img src="https://img.shields.io/badge/Kotlin-2.0-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/Min%20SDK-21%20(Android%205.0)-brightgreen?style=for-the-badge" alt="Min SDK" />
  <img src="https://img.shields.io/badge/Target%20SDK-36-blue?style=for-the-badge" alt="Target SDK" />
  <img src="https://img.shields.io/badge/Media3%20ExoPlayer-1.5.1-red?style=for-the-badge" alt="Media3 ExoPlayer" />
  <img src="https://img.shields.io/badge/Lisans-MIT-yellow?style=for-the-badge" alt="License" />
</p>

---

## 🌟 Öne Çıkan Özellikler

### 1. 🎙️ Kelime Kelime Sesli Takip (Word-by-Word Synchronized Audio)
* Ayetler okunurken her bir kelime tam vaktinde vurgulanır (sarı/altın renk geçişi).
* Ses akışına göre sayfa veya liste otomatik ve pürüzsüzce kaydırılır (Smooth Autoscroll).
* **AndroidX Media3 ExoPlayer** ve MP3 index-seeking desteğiyle anlık geçiş ve milisaniyelik doğruluk.

### 2. 📑 İki Farklı Görünüm Modu
* **Klasik Mushaf Sayfası Görünümü**: Geleneksel 604 sayfalık Kur'an Mushafı nizamında, satır satır ve sayfa sayfa okuma deneyimi.
* **Ayet Ayet Liste Görünümü**: Her ayetin Arapça orijinali ile Türkçe mealini alt alta sunan, anlam odaklı modern liste görünümü.

### 3. 👥 6 Doğrulanmış ve Güvenilir Kıraat İmamı
Zaman damgaları (timestamps) Quran.com ve MP3Quran v4 API veritabanları ile birebir doğrulanmış 6 meşhur imam:
1. **Mahir el-Muaykili** (*Maher Al-Muaiqly*) - *Ana / Varsayılan İmam*
2. **Mişari Raşid el-Afasi** (*Mishary Rashid Alafasy*)
3. **Mahmud Halil el-Husari** (*Mahmoud Khalil Al-Husary*)
4. **Abdülbasit Abdüssamed** (*AbdulBaset AbdulSamad - Murattal*)
5. **Abdurrahman es-Sudeys** (*Abdur-Rahman As-Sudais*)
6. **Suud eş-Şureym** (*Saud Ash-Shuraym*)

> 💡 **Anında Canlı Ses Önizleme:** Ayarlar menüsünden imam değiştirildiğinde anında örnek Fatiha tilaveti çalarak sesi canlı dinleme imkanı sunar.

### 4. 📚 3 Farklı Türkçe Meal Kaynağı
* **Diyanet İşleri Başkanlığı Meali**
* **Elmalılı Hamdi Yazır Meali**
* **Şaban Piriş Meali**

### 5. ✒️ 6 Zengin Arapça Yazı Tipi (Typography)
* **KFGQPC Uthman Taha Naskh** (Medine Mushafı standardı)
* **Amiri Quran** (Klasik hat sanatı esintisi)
* **Scheherazade New** (Açık ve okunaklı nesih)
* **Uthmanic Hafs**
* **Katibeh**
* **Me Quran**

### 6. ⚡ Hızlı Ayarlar ve Canlı Önizleme (Live Preview)
* Yazı boyutu (küçük, orta, büyük, çok büyük) ayarı.
* Okuma hızı ayarı (0.75x, 1.0x, 1.25x, 1.5x, 2.0x).
* Ayarlar ekranında anlık canlı meal ve ayet görünüm testi.

### 7. 📥 Çevrimdışı Dinleme & Gelişmiş İndirme Yöneticisi
* İster cüz bazında ister tüm Kur'an'ı tek tıkla arka planda indirme.
* İndirilen sesleri internetsiz ortamda yüksek ses kalitesiyle kesintisiz dinleyebilme.
* İndirme ilerleme durumunu gösteren modern durum çubuğu ve disk yönetimi.

### 8. 🚀 Üstün Performans & Düşük Donanım Uyumluluğu
* Eski ve düşük donanımlı Android cihazlarda bile kasmayan, donmayan mimari.
* Asenkron Kotlin Coroutines + SQLite veritabanı yapısı.
* 6,236 ayetin tamamı ve kelime sınırları yerel veritabanında paketlenmiş olarak gelir (`quran.db`), açılışta internet beklemesi yapmaz.

---

## 🛠️ Teknik Mimari ve Kullanılan Teknolojiler

* **Programlama Dili:** Kotlin 2.0
* **Kullanıcı Arayüzü:** Classic Android XML Views + Material Design 3 Components (Düşük RAM tüketimi ve maksimum cihaz uyumluluğu için optimize edildi)
* **Medya Motoru:** `androidx.media3:media3-exoplayer:1.5.1` (`Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING`)
* **Veritabanı:** SQLite / Android Asset Helper (Önceden indekslenmiş kelime ve ayet koordinatları)
* **Eşzamanlılık (Concurrency):** Kotlin Coroutines & Flow
* **Görünüm ve Yaşam Döngüsü:** Android Jetpack ViewModel & ViewBinding
* **Ağ:** OkHttp3 (Arka plan ses ve veri indirme)

---

## 📱 Ekran Görüntüleri ve Arayüz

| Klasik Mushaf Takip | Ayet Ayet Meal Modu | Minimalist Ayarlar |
| :---: | :---: | :---: |
| Kelime kelime sarı vurgulama ve sayfa düzeni | Arapça metin ve Türkçe meal bir arada | Hızlı boyut, hız, yazı tipi ve imam seçimi |

---

## 📦 Projeyi Derleme ve Çalıştırma

### Gereksinimler
* Android Studio Ladybug (2024.2+) veya üzeri
* JDK 17 veya JDK 21
* Android SDK (API 36 / Android 15+)

### Kurulum Adımları
```bash
# 1. Depoyu klonlayın
git clone https://github.com/msafakkus/kus-kuran-takip.git
cd kus-kuran-takip

# 2. Gradle paketlerini derleyin ve Debug APK oluşturun
./gradlew assembleDebug

# 3. Cihaza veya Emülatöre yükleyin
./gradlew installDebug
```

---

## 📜 Kaynaklar ve Teşekkür (Attributions)

Bu projenin hayata geçirilmesinde kamuya açık ve güvenilir dini/teknik veri kaynaklarından istifade edilmiştir:
* **Ayet Metinleri ve Kelime Ayrıştırmaları:** [Quran.com (QDC API)](https://quran.com)
* **Kıraat Sesleri ve Zaman Damgaları:** [MP3Quran.net (Timing API)](https://www.mp3quran.net) & Quran.com Audio CDN
* **Türkçe Mealler:** Diyanet İşleri Başkanlığı, Merhum Elmalılı Muhammed Hamdi Yazır, Şaban Piriş
* **Yazı Tipleri:** King Fahd Glorious Quran Printing Complex (KFGQPC), Google Fonts, SIL Open Font License (OFL)

---

## ⚠️ Gizlilik ve Yapay Zeka Sorumluluk Reddi (Disclaimer)

1. **Yapay Zeka Destekli Geliştirme:** Bu uygulama yapay zeka araçları desteği ile geliştirilmiş, kodlanmış ve optimize edilmiştir.
2. **Kutsal Metin Hassasiyeti:** Kur’an-ı Kerim metinleri ve ses senkronizasyon verileri QDC ve MP3Quran doğrulanmış veri tabanlarından doğrudan temin edilmiştir. Buna rağmen herhangi bir imla, ses uyumsuzluğu veya teknik hata ile karşılaşılması durumunda lütfen geliştiriciye bildiriniz; düzeltmeler ivedilikle yapılacaktır.
3. **Kişisel Veri ve Gizlilik:** Uygulama kullanıcılarından hiçbir kişisel veri toplamaz, üçüncü taraflarla paylaşmaz ve tamamen çevrimdışı çalışmaya uygun olarak tasarlanmıştır.

---

## 👤 Geliştirici & İletişim

* **Geliştirici:** Muhammed Şafak KUŞ
* **E-posta:** [msafakkus@gmail.com](mailto:msafakkus@gmail.com)
* **GitHub:** [@msafakkus](https://github.com/msafakkus)

---

<p align="center">
  <i>"Sizin en hayırlınız, Kur’an’ı öğrenen ve öğretendir." (Buhârî, Fezâilü’l-Kur’ân 21)</i>
</p>

# Profile Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/ProfileTools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/ProfileTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/ProfileTools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/ProfileTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/ProfileTools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/ProfileTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · Türkçe · [Español](README.es.md)

Profile Tools, birincil kullanıcının Device Owner’ı Dhizuku olan cihazlarda iş profili (Island veya Shelter), özel alan ve ek kullanıcı oluşturma kısıtlamalarını kaldırmanıza olanak tanır.

Android 15 (API 35) veya üzerini çalıştıran `arm64-v8a` bir cihaz ve root erişimi gerektirir. Profile Tools’u [GitHub Releases](https://github.com/Android-Mods-Tools/ProfileTools/releases) üzerindeki imzalı APK dosyasından veya [Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager) üzerinden yükleyip güncelleyebilirsiniz.

## Samsung Güvenli Klasör

Samsung cihazlarda özel alan yerine Güvenli Klasör gösterilir. Vector içinde Profile Tools’u etkinleştirin ve **Güvenli Klasör** uygulamasını kapsama ekleyin. Profile Tools’ta **İzin ver** düğmesine basın; Güvenli Klasör işlemi yeniden başlatılır. Ardından klasörü açıp kurulumu tamamlayın. **Güvenli Klasör oluşturuldu** durumu klasörün cihazda bulunduğunu gösterir. Önemli verileri yedekleyin.

## Kullanım

**Özel alana önemli veriler kaydetmeyin.** Android, önyüklemenin erken aşamasında kısıtlamayı yeniden uygularsa root erişimi kullanılabilir hâle gelmeden önce özel alanı ve içindeki verileri silebilir. Bu verileri korumak için, özel alan mevcut olduğu sürece bu öğe için **Geri yükle** seçeneği kullanılamaz.

1. Uygulamayı birincil kullanıcıda açın ve root erişimine izin verin.
2. Etkinleştirmek istediğiniz öğeler için **İzin ver** düğmesine dokunun.
3. İş profilini Island veya Shelter üzerinden, özel alanı ve ek kullanıcıları ise Android Ayarları’ndan oluşturun.

Bazı üreticiler özel alanı yazılım düzeyinde de devre dışı bırakır. Uygulama bu kısıtlamayı algılarsa, libxposed API 102 destekli bir Vector sürümünde Profile Tools’u etkinleştirin ve **Android Sistemi**’ni kapsama ekleyin. İlk kurulumda değişiklik, Vector modülü yükledikten sonra geçerli olur.

Uygulama başlatıldığında ve ekrana her döndüğünüzde durumu denetler. Yeniden başlatma sonrasında root erişimi henüz hazır değilse, uygulama yalnızca daha önce izin verilen öğeleri belirli aralıklarla yeniden dener.

## Sistem tarama önbelleği ve çökme koruması

Yazılım geçersiz kılma gerektiren cihazlar, `services.jar` için önbelleğe alınmış bir tarama kullanır. Vector bağlandığında geçerli önbellek yoksa veya güncel değilse uygulama kendi sürecinde DexKit’i çalıştırır. Özel alan kanca hedefini işletim sistemi derlemesi ve modül sürümüne göre kalıcı önbellekte saklar ve `system_server` ile paylaşır. İşletim sistemi güncellemesinden sonra önbelleği yenilemek için uygulamayı bir kez açın.

`system_server` başlatma hataları tekrarlandığında kanca otomatik olarak duraklatılır. **Çökme koruması** bölümü mevcut başlatma kararlılığı doğrulama deneme sayısını veya kancanın duraklatılıp duraklatılmadığını gösterir; ayrıca eksik, okunamayan ve geçersiz kayıtları da ayrı ayrı belirtir. Sıcak yeniden yükleme, 15 ila 50 saniye süren başlatma kararlılığı kontrolü boyunca ertelenir.

Vector’a bağlıyken **Çökme korumasını sıfırla** düğmesine dokunarak root erişimi olmadan engeli kaldırabilirsiniz. Kanca bir sonraki `system_server` başlatmasında veya sıcak yeniden yüklemede yeniden çalışır. Modül veya işletim sistemi derlemesi güncellendiğinde de engel otomatik olarak kaldırılır.

## Desteklenen diller

Uygulama 10 dili destekler:

- English / 日本語 / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Android 13+ uygulama başına dil ayarlarını (`locales_config.xml`) destekler; böylece Android sistem ayarlarından yalnızca bu uygulama için görüntüleme dilini değiştirebilirsiniz.

## Derleme ve lisans

Derleme yapılandırması: `minSdk` 35, `targetSdk` 36, `compileSdk` 37.2. JDK 21, Android SDK 37.2 ve Build Tools 37.0.0 ile `./gradlew :app:assembleDebug :app:lintDebug` komutunu çalıştırın. İmzalı APK oluşturmak için [sürüm talimatlarına](releasing.md) bakın.

Sürüm APK’sı yalnızca `arm64-v8a` mimarisini destekler ve yalnızca desteklenen 10 dili içerir. R8 kod ve kaynak küçültme ile gereksiz üst verilerin kaldırılması sayesinde APK boyutu küçültülmüştür. JNI kitaplıkları, doğrudan APK’dan yüklenebilmeleri için sıkıştırılmadan saklanır.

Profile Tools, [MIT License](../LICENSE) altında lisanslanmıştır. Uygulama Material 3 kullanır ve desteklenen cihazlarda Dynamic Color’ı otomatik olarak uygular. **Açık kaynak lisansları** bölümüne dokunarak uygulama ve kitaplık lisanslarını tam ekranda görüntüleyebilir ve lisans metnini kopyalayabilirsiniz.

### Samsung cihazda Galaxy Store kaybolduysa

One UI 8.5 ve sonrasında Device Owner ayarlandığında Galaxy Store simgesi gizlenebilir. Vector'da Profile Tools kapsamına **Android System** ekleyip modülü yeniden yükleyin. Ardından Profile Tools içinde **Galaxy Store'u göster** seçeneğine dokunun ve durumu kontrol edin. Bu seçenek başlatıcı simgesini etkiler; Knox uygulama içi erişimi ayrıca kısıtlayabilir.

## Geliştirmeye destek olun

Bu projeyi yararlı bulduysanız çalışmalarıma [GitHub Sponsors](https://github.com/sponsors/ryuya0124) üzerinden destek olabilirsiniz.

[![Geliştirmeye destek olun](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)

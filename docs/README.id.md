# Profile Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/ProfileTools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/ProfileTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/ProfileTools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/ProfileTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/ProfileTools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/ProfileTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · Bahasa Indonesia · [Türkçe](README.tr.md) · [Español](README.es.md)

Pada perangkat yang menjadikan Dhizuku sebagai Device Owner untuk pengguna utama, Profile Tools dapat mencabut pembatasan pembuatan profil kerja (Island atau Shelter), ruang pribadi, dan pengguna tambahan.

Diperlukan perangkat `arm64-v8a` dengan Android 15 (API 35) atau lebih baru serta akses root. Anda dapat memasang atau memperbarui Profile Tools menggunakan APK bertanda tangan dari [GitHub Releases](https://github.com/Android-Mods-Tools/ProfileTools/releases) atau melalui [Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager).

## Folder Aman di Samsung

Di Samsung, Profile Tools menampilkan Folder Aman sebagai pengganti Ruang pribadi. Aktifkan Profile Tools di Vector dan tambahkan **Folder Aman** ke cakupannya. Ketuk **Izinkan** di Profile Tools; proses Folder Aman akan dimulai ulang. Lalu buka Folder Aman dan selesaikan pengaturannya. Status **Folder Aman dibuat** menunjukkan bahwa folder sudah ada di perangkat. Simpan cadangan data penting.

## Cara penggunaan

**Jangan simpan data penting di Ruang pribadi.** Jika Android menerapkan kembali pembatasan pada tahap awal boot, Ruang pribadi beserta datanya dapat terhapus sebelum akses root tersedia. Untuk melindungi data tersebut, tombol **Pulihkan** tidak tersedia untuk Ruang pribadi selama ruang tersebut masih ada.

1. Buka aplikasi dari pengguna utama dan berikan akses root.
2. Ketuk **Izinkan** pada item yang ingin diaktifkan.
3. Buat profil kerja melalui Island atau Shelter, serta buat Ruang pribadi atau pengguna tambahan melalui Setelan Android.

Sebagian produsen juga menonaktifkan Ruang pribadi di tingkat firmware. Jika aplikasi mendeteksi pembatasan ini, aktifkan Profile Tools pada versi Vector yang mendukung libxposed API 102 lalu tambahkan **Sistem Android** ke cakupannya. Pada pengaturan pertama, perubahan akan berlaku setelah Vector memuat modul.

Aplikasi memeriksa status saat dibuka dan setiap kali Anda kembali ke layar. Jika akses root belum tersedia setelah mulai ulang, aplikasi hanya akan mencoba ulang item yang sebelumnya diizinkan secara berkala.

## Cache pemindaian sistem dan perlindungan crash

Perangkat yang memerlukan penimpaan firmware menggunakan hasil pemindaian `services.jar` yang disimpan dalam cache. Jika cache tidak ada atau sudah kedaluwarsa saat Vector terhubung, aplikasi akan menjalankan DexKit pada prosesnya sendiri. Target hook Ruang pribadi disimpan dalam cache persisten berdasarkan build OS dan versi modul, lalu dibagikan ke `system_server`. Setelah pembaruan OS, buka aplikasi sekali untuk menyegarkan cache.

Kegagalan startup berulang pada `system_server` akan menjeda hook secara otomatis. Bagian **Perlindungan crash** menampilkan percobaan verifikasi stabilitas startup saat ini atau status jeda hook, serta membedakan catatan yang belum ada, tidak dapat dibaca, dan tidak valid. Muat ulang panas ditunda selama pemeriksaan stabilitas startup yang berlangsung antara 15 dan 50 detik.

Saat terhubung ke Vector, ketuk **Reset perlindungan crash** untuk menghapus blokir tanpa memerlukan akses root. Hook akan berjalan kembali pada startup `system_server` atau muat ulang panas berikutnya. Memperbarui modul atau build OS juga akan menghapus blokir secara otomatis.

## Bahasa yang didukung

Aplikasi ini mendukung 10 bahasa:

- English / 日本語 / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Aplikasi mendukung setelan bahasa per aplikasi di Android 13+ (`locales_config.xml`), sehingga Anda dapat memilih bahasa tampilan khusus aplikasi dari Setelan sistem Android.

## Build dan lisensi

Konfigurasi build: `minSdk` 35, `targetSdk` 36, `compileSdk` 37.2. Dengan JDK 21, Android SDK 37.2, dan Build Tools 37.0.0, jalankan `./gradlew :app:assembleDebug :app:lintDebug`. Lihat [panduan rilis](releasing.md) untuk membangun APK bertanda tangan.

APK rilis hanya mendukung `arm64-v8a` dan hanya menyertakan 10 lokal yang didukung. Penciutan kode dan sumber daya R8 serta penghapusan metadata yang tidak diperlukan digunakan untuk memperkecil ukuran APK. Pustaka JNI disimpan tanpa kompresi agar dapat dimuat langsung dari APK.

Profile Tools dirilis di bawah [MIT License](../LICENSE). Aplikasi menggunakan Material 3 dan menerapkan Dynamic Color secara otomatis pada perangkat yang mendukung. Ketuk **Lisensi sumber terbuka** untuk melihat lisensi aplikasi dan pustaka dalam layar penuh serta menyalin teksnya.

### Galaxy Store hilang di Samsung

Pada One UI 8.5 atau yang lebih baru, ikon Galaxy Store dapat disembunyikan setelah Device Owner ditetapkan. Tambahkan **Android System** ke cakupan Profile Tools di Vector dan muat ulang modul. Lalu ketuk **Tampilkan Galaxy Store** di Profile Tools dan periksa statusnya. Opsi ini hanya mengatur ikon peluncur; Knox mungkin membatasi akses di dalam aplikasi secara terpisah.

## Dukung pengembangan

Jika proyek ini bermanfaat bagi Anda, Anda bisa mendukung pengembangannya melalui [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Dukung pengembangan](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)

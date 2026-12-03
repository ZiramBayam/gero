# Gero

Gero adalah aplikasi Android untuk rutinitas harian, catatan makan dan pengeluaran, habit, dan riwayat perawatan. Gero menyimpan data di perangkat. Health Connect dan notifikasi bersifat opsional.

## Instal dan perbarui

Gunakan APK bertanda tangan dan berkas SHA-256 yang diterbitkan bersama APK. Di direktori unduhan, jalankan `sha256sum -c gero-1.0.0.apk.sha256` jika tersedia. Buka APK di Android. Android mungkin meminta izin instalasi untuk aplikasi yang membuka berkas tersebut.

Untuk memperbarui, pasang APK versi baru di atas instalasi lama. Android memerlukan ID aplikasi dan kunci penandatangan yang sama. Buat backup dari **Settings → Data and privacy** sebelum pembaruan. Menghapus aplikasi ikut menghapus data lokal Gero.

## Pakai data sendiri

Pilih **Start with defaults** atau **Import personal plan** saat pertama membuka aplikasi. Salin `presets/starter.example.json` ke berkas pribadi dan sesuaikan dengan `presets/starter.schema.json`. Gunakan ID yang sama saat mengimpor ulang produk atau rutinitas yang sama. Preset mengisi pengaturan awal dan dapat menambahkan produk serta template rutinitas. Untuk memindahkan riwayat dan foto, gunakan backup ZIP.

**Settings → Data and privacy** mengekspor ZIP tanpa enkripsi. Kamu bisa memilih untuk menyertakan foto. Pulihkan ZIP lewat menu yang sama. Pemulihan mengganti data lokal setelah konfirmasi.

Tes Android memulihkan fixture backup sintetis dari skema rilis 2. Saat versi skema dinaikkan, tambahkan migrasi backup yang diperlukan dan pertahankan tes fixture lama.

Aktifkan notifikasi melalui **Settings**. Pengingat biasa mengikuti jam tenang dan batas Android. Periksa channel notifikasi, izin alarm presisi, dan pembatasan baterai di pengaturan perangkat bila diperlukan. Pada Redmi, buka Gero lagi setelah aplikasi dihentikan paksa. Health Connect memerlukan izin baca langkah dan sumber data yang tersedia. Catatan manual tetap bisa dipakai.

## Build lokal

Gunakan JDK 17, Android SDK Platform 37.0, Android Build Tools 37.0.0, dan Gradle Wrapper.

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
./gradlew :app:connectedDebugAndroidTest
./gradlew :app:assembleRelease
```

Pasang build debug ke perangkat uji dengan `adb install -r app/build/outputs/apk/debug/app-debug.apk`. Tes instrumentasi memerlukan emulator atau perangkat yang terhubung.

Verifikasi lokal mencakup 62 tes unit dan 8 tes instrumentasi di emulator Android API 35. Tes Android mencakup check-in, impor ulang preset, migrasi Room, serta ekspor dan pemulihan backup dengan foto, habit, dan pengingat. Alur utama diuji offline. Upgrade APK bertanda tangan dari kode versi 1 ke 2 mempertahankan progres rutinitas setelah proses aplikasi dimulai ulang. Pemeriksaan pengiriman pengingat saat Redmi tidur, memakai penghemat baterai, dan setelah force-stop perlu dijalankan di Redmi Android 13.

Untuk membuat APK rilis, tetapkan `ANDROID_HOME`, `GERO_KEYSTORE`, `GERO_KEY_ALIAS`, `GERO_STORE_PASSWORD`, dan `GERO_KEY_PASSWORD`. Jalankan skrip di bawah. Simpan keystore dan cadangannya di luar repo agar pembaruan berikutnya bisa memakai tanda tangan yang sama.

```bash
bash scripts/sign-release.sh app/build/outputs/apk/release/app-release-unsigned.apk release
```

Workflow **Sign release APK** berjalan saat dipicu manual. Workflow menghasilkan artefak APK dan checksum untuk ditinjau.

## Uji singkat di Redmi Android 13

1. Pasang APK. Pada instalasi baru, pilih **Start with defaults**. Dalam mode pesawat, coba Check-in dan catat satu rutinitas.
2. Aktifkan notifikasi dan buat pengingat percobaan. Ulangi dengan layar mati dan penghemat baterai MIUI aktif. Catat apakah pengingat muncul dan berapa lama terlambat.
3. Restart HP. Cek pengingat yang masih akan datang. Setelah force-stop, buka lagi Gero dan cek jadwalnya.
4. Tambahkan widget ke layar utama, ubah ukurannya, lalu cek progres setelah menandai rutinitas selesai.
5. Aktifkan TalkBack dan font 200%. Coba buka Today, lewatkan Check-in, catat rutinitas, dan pindah ke Journey.

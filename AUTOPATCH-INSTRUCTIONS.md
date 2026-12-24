# Together Auto Patch — pemasangan mesin pertama kali

## Yang dilakukan
- APK harus dibangun ulang satu kali agar memiliki plugin native `TogetherAutoPatch`.
- Setelah APK baru dipasang, perubahan `index.html` pada branch `main` akan memicu workflow `Publish Together Auto Patch`.
- Workflow membuat `patch.zip`, menghitung SHA-256, lalu menerbitkan `latest.json` dan `patch.zip` pada GitHub Release dengan tag tetap `autopatch`.
- Aplikasi mengecek manifest ketika dibuka. Jika ada versi web baru, pengguna diminta menyetujui download. SHA-256 diverifikasi sebelum file diterapkan.
- Patch pertama ini sengaja hanya mengirim `index.html`, karena aplikasi saat ini memakai satu file HTML utama. Perubahan Java/native Android tetap memerlukan APK baru.

## Cara memasang melalui GitHub
1. Upload/replace isi folder proyek ini ke repository `gunawandk27-droid/Zarraa` pada branch `main`.
2. Pastikan GitHub Actions aktif dan repository mengizinkan workflow memakai `GITHUB_TOKEN` dengan akses read/write contents.
3. Buka tab **Actions**, jalankan **Build Together APK** melalui **Run workflow** jika build tidak otomatis berjalan.
4. Unduh APK dari artifact workflow dan pasang di HP. Ini adalah pemasangan mesin Auto Patch satu kali.
5. Setelah itu, edit `index.html` dan push ke `main`. Workflow **Publish Together Auto Patch** akan menerbitkan patch otomatis.

## Penting
- `APP_VERSION` APK saat ini tetap 1.0.21 pada source yang diberikan. Mesin Auto Patch adalah jalur update konten web terpisah; nomor patch memakai nomor run GitHub Actions.
- APK lama 1.0.21 yang sudah terpasang tidak memiliki plugin native ini. Ia tidak bisa memperoleh kemampuan Auto Patch hanya dengan mengubah file di GitHub; APK yang memuat plugin harus dipasang sekali.
- Sebelum rilis ke pengguna, build harus berhasil dan diuji pada perangkat Android. Jika repository private, pengunduhan GitHub Release privat memerlukan autentikasi tambahan; implementasi ini mengasumsikan repository/release dapat diakses publik.
- Patch ini hanya untuk file `index.html`. Jangan memasukkan file zip lain ke patch tanpa memperluas daftar file yang diizinkan pada plugin.

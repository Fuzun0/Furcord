package com.furcord.platform

import java.io.File

/** Panoya düz metin kopyalar. */
expect fun copyToClipboard(text: String)

/** Panodaki düz metni döner (yoksa null). */
expect fun readClipboardText(): String?

/** URL'yi sistem tarayıcısında açar. Başarısızsa false. */
expect fun openUrlInBrowser(url: String): Boolean

/** Dosyayı sistemin varsayılan uygulamasıyla açar. */
expect fun openFileExternally(file: File)

/** Dosyayı geri dönüşüm kutusuna taşır (desteklenmiyorsa siler). */
expect fun moveToTrash(file: File): Boolean

/** Uygulamayı ön plana getirir (Android: tarayıcıdan giriş dönüşü). Masaüstünde etkisiz. */
expect fun bringAppToFront()

/** Tarayıcı sayfasından uygulamaya dönmek için bağlantı (Android intent: URL'si); masaüstünde null. */
expect fun appReturnLink(): String?

/** Tarayıcıyla giriş (OAuth) boyunca süreci canlı tutar (Android: kısa ömürlü ön plan servisi). Masaüstünde etkisiz. */
expect fun authSessionBegin()
expect fun authSessionEnd()

/** APK kurulumunu başlatır (yalnızca Android). Başarılıysa null, aksi halde kullanıcıya gösterilecek Türkçe hata/yönlendirme mesajı. */
expect fun installApk(file: File): String?

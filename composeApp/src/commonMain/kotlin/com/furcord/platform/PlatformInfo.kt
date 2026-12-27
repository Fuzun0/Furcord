package com.furcord.platform

import java.io.File

/** true = masaüstü (JVM/Windows): yt-dlp/ffmpeg, MSI güncelleme, ekran yakalama, javax.sound sesi vb. çalışır. */
expect val isDesktopPlatform: Boolean

/**
 * Uygulama veri kökü. Masaüstü: kullanıcı ev dizini (`user.home`) — mevcut `.furcord_*` dosya adları/konumları
 * aynen korunur. Android: `Context.filesDir`.
 */
expect fun appDataDir(): File

/** "Furcord Medya" indirme klasörünün ÜST dizini (masaüstü: Masaüstü; Android: harici dosya/indirilenler alanı). */
expect fun mediaParentDir(): File

/** yt-dlp / ffmpeg gibi harici araçların klasörü (yalnız masaüstünde anlamlı). */
expect fun toolsDir(): File

/** Süreç çıktısını yutan yönlendirme (JDK `Redirect.DISCARD`; Android'de Java 9 API'si yok). */
expect fun discardRedirect(): ProcessBuilder.Redirect

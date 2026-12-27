package com.furcord.platform

import androidx.compose.ui.graphics.ImageBitmap
import java.io.File

data class MediaProbe(val durationSec: Double, val hasVideo: Boolean)

/**
 * Masaüstü ve mobil için ortak medya indirme (yt-dlp + ffmpeg) ve kırpma / küçük resim motoru.
 */
expect object PlatformMedia {
    /**
     * Bağlantıdan video ([height] != null -> en çok o yükseklikte MP4) veya ses ([height] == null -> MP3) indirir.
     * Başarıda null, hatada kullanıcıya gösterilecek mesaj döner.
     */
    suspend fun downloadFromUrl(
        url: String,
        outDir: File,
        height: Int?,
        onProgress: (Float) -> Unit,
        onStatus: (String) -> Unit,
    ): String?

    /** Kırpma / küçük resim motorunu hazırlar. Başarıda null, hatada mesaj döner. */
    suspend fun ensureTrimReady(onStatus: (String) -> Unit): String?

    /** Medya dosyasının süresini (sn) ve video akışı içerip içermediğini okur. */
    suspend fun probe(file: File): MediaProbe?

    /** Videonun [timeSec] saniyesinden [width] genişliğinde kare yakalayıp [outFile]'a yazar ve çözer. */
    suspend fun grabFrame(file: File, timeSec: Double, outFile: File, width: Int): ImageBitmap?

    /** Ses dalga formu için [peakCount] adet normalize (0..1) tepe değeri hesaplar. */
    suspend fun computePeaks(file: File, durationSec: Double, peakCount: Int): FloatArray?

    /** [input] dosyasının [startSec]..[endSec] aralığını [out] dosyasına kırpar. Başarıda null, hatada mesaj döner. */
    suspend fun trim(
        input: File,
        out: File,
        startSec: Double,
        endSec: Double,
        onProgress: (Float) -> Unit,
    ): String?

    /** Mobilde dosyayı sistemin genel "İndirilenler/Furcord" klasörüne kopyalar; masaüstünde null döner. */
    suspend fun exportToPublicDownloads(file: File): String?
}

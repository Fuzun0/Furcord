package com.furcord.platform

import java.io.File

/**
 * Ses dosyasını mono 16-bit [targetRate] Hz örneklere çevirir (en çok ~3.5 sn okur).
 * Masaüstü: javax.sound (WAV/AIFF/AU). Desteklenmeyen biçimde istisna fırlatır → çağıran ffmpeg yoluna düşer.
 */
expect fun decodeAudioFileMono(file: File, targetRate: Int): ShortArray

/** Giriş sesi WAV baytlarının geçerli/sınırlar içinde olup olmadığını doğrular. */
expect fun validateJoinWav(bytes: ByteArray, maxSeconds: Double, maxSampleRate: Float): Boolean

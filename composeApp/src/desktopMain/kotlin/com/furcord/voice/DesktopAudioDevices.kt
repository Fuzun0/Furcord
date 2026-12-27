package com.furcord.voice

import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.Mixer
import javax.sound.sampled.SourceDataLine
import javax.sound.sampled.TargetDataLine

/** Giriş/çıkış ses aygıtı listeleme ve bulma yardımcıları (javax.sound Mixer). */
object DesktopAudioDevices {
    private val MONO = AudioFormat(48000f, 16, 1, true, false)

    private fun names(line: Class<*>): List<String> = runCatching {
        AudioSystem.getMixerInfo().filter { info ->
            !info.name.startsWith("Port ") && runCatching {
                AudioSystem.getMixer(info).isLineSupported(DataLine.Info(line, MONO))
            }.getOrDefault(false)
        }.map { it.name }.distinct()
    }.getOrDefault(emptyList())

    /** Yavaş olabilir: Dispatchers.IO üzerinde çağırın. */
    fun inputs(): List<String>  = names(TargetDataLine::class.java)
    fun outputs(): List<String> = names(SourceDataLine::class.java)

    private fun find(name: String, line: Class<*>, format: AudioFormat): Mixer? {
        if (name.isBlank()) return null
        return runCatching {
            val infos = AudioSystem.getMixerInfo().filter { !it.name.startsWith("Port ") }
            val info = infos.firstOrNull { it.name == name }
                ?: infos.firstOrNull { it.name.startsWith(name) || name.startsWith(it.name) }
            val mixer = info?.let { AudioSystem.getMixer(it) }
            if (mixer != null && mixer.isLineSupported(DataLine.Info(line, format))) mixer else null
        }.getOrNull()
    }

    fun findInput(name: String, format: AudioFormat = MONO): Mixer? =
        find(name, TargetDataLine::class.java, format)

    fun findOutput(name: String, format: AudioFormat = MONO): Mixer? =
        find(name, SourceDataLine::class.java, format)

    /** Seçili çıkış aygıtından (yoksa varsayılandan) SourceDataLine alır; açmaz. */
    fun outputLine(name: String, format: AudioFormat): SourceDataLine {
        val info = DataLine.Info(SourceDataLine::class.java, format)
        findOutput(name, format)?.let { m ->
            runCatching { return m.getLine(info) as SourceDataLine }
        }
        return AudioSystem.getLine(info) as SourceDataLine
    }

    /** Seçili giriş aygıtından (yoksa varsayılandan) TargetDataLine alır; açmaz. */
    fun inputLine(name: String, format: AudioFormat): TargetDataLine {
        val info = DataLine.Info(TargetDataLine::class.java, format)
        findInput(name, format)?.let { m ->
            runCatching { return m.getLine(info) as TargetDataLine }
        }
        return AudioSystem.getLine(info) as TargetDataLine
    }
}

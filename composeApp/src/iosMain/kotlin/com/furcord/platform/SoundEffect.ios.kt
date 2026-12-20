package com.furcord.platform

actual object SoundEffect {
    actual fun playJoin()  = Unit
    actual fun playLeave() = Unit
    actual fun playNotify() = Unit
    actual fun playClip(wav: java.io.File) = Unit
}

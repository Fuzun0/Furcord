package com.furcord.platform

import kotlinx.coroutines.flow.StateFlow

/** Çalışan oyunu algılar. Boş string = oyun yok. Yalnızca masaüstünde gerçek bir uygulaması vardır. */
expect object GameActivity {
    /** Şu an oynanan oyunun (kürate edilmiş) görünen adı; yoksa "". */
    val current: StateFlow<String>
    fun start()
    fun stop()
}

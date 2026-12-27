package com.furcord.platform

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Uygulama ön planda mı? Android'de Activity yaşam döngüsünden (onStart/onStop) beslenir;
 * masaüstünde hep true (orada pencere odağı kullanılır). Yoklama döngüleri arka planda seyrelir.
 */
object AppLifecycle {
    var foreground by mutableStateOf(true)
}

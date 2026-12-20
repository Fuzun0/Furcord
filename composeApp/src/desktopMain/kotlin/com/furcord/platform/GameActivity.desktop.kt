package com.furcord.platform

import com.furcord.auth.AppPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

actual object GameActivity {
    private val _current = MutableStateFlow("")
    actual val current: StateFlow<String> = _current

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    /** exe adı (küçük harf) -> görünen ad. Yalnızca bilinen oyunlar raporlanır (gizlilik). */
    private val games = mapOf(
        "valorant-win64-shipping.exe" to "VALORANT",
        "cs2.exe" to "Counter-Strike 2",
        "csgo.exe" to "Counter-Strike: GO",
        "leagueoflegends.exe" to "League of Legends",
        "league of legends.exe" to "League of Legends",
        "dota2.exe" to "Dota 2",
        "fortniteclient-win64-shipping.exe" to "Fortnite",
        "gta5.exe" to "Grand Theft Auto V",
        "gtav.exe" to "Grand Theft Auto V",
        "robloxplayerbeta.exe" to "Roblox",
        "overwatch.exe" to "Overwatch 2",
        "r5apex.exe" to "Apex Legends",
        "eldenring.exe" to "Elden Ring",
        "rocketleague.exe" to "Rocket League",
        "minecraft.exe" to "Minecraft",
        "rainbowsix.exe" to "Rainbow Six Siege",
        "rainbowsix_vulkan.exe" to "Rainbow Six Siege",
        "pubg-win64-shipping.exe" to "PUBG",
        "tslgame.exe" to "PUBG",
        "witcher3.exe" to "The Witcher 3",
        "cyberpunk2077.exe" to "Cyberpunk 2077",
        "destiny2.exe" to "Destiny 2",
        "hogwartslegacy.exe" to "Hogwarts Legacy",
        "terraria.exe" to "Terraria",
        "stardewvalley.exe" to "Stardew Valley",
        "among us.exe" to "Among Us",
        "wow.exe" to "World of Warcraft",
        "hearthstone.exe" to "Hearthstone",
        "fifa23.exe" to "EA FC",
        "fc24.exe" to "EA FC",
        "fc25.exe" to "EA FC",
        "bf2042.exe" to "Battlefield 2042",
        "helldivers2.exe" to "Helldivers 2",
        "palworld-win64-shipping.exe" to "Palworld",
        "marvelrivals_launcher.exe" to "Marvel Rivals",
        "deadlock.exe" to "Deadlock",
        "warframe.x64.exe" to "Warframe",
        "genshinimpact.exe" to "Genshin Impact",
        "yuanshen.exe" to "Genshin Impact",
        "starrail.exe" to "Honkai: Star Rail",
        "tarkov.exe" to "Escape from Tarkov",
        "escapefromtarkov.exe" to "Escape from Tarkov",
        "eurotrucks2.exe" to "Euro Truck Simulator 2",
        "factorygame-win64-shipping.exe" to "Satisfactory",
        "valheim.exe" to "Valheim",
        "rustclient.exe" to "Rust",
        "zomboid64.exe" to "Project Zomboid",
        "projectzomboid64.exe" to "Project Zomboid",
        "metin2client.exe" to "Metin2",
        "knightonline.exe" to "Knight Online",
    )

    private fun detect(): String {
        if (!AppPrefs.showGameActivity) return ""
        return runCatching {
            ProcessHandle.allProcesses().use { stream ->
                for (p in stream) {
                    val cmd = p.info().command().orElse(null) ?: continue
                    val exe = cmd.substringAfterLast('\\').substringAfterLast('/').lowercase()
                    games[exe]?.let { return@use it }
                }
                ""
            }
        }.getOrDefault("")
    }

    actual fun start() {
        if (job?.isActive == true) return
        if (!System.getProperty("os.name", "").contains("Windows", ignoreCase = true)) return
        job = scope.launch {
            while (isActive) {
                val g = detect()
                if (g != _current.value) _current.value = g
                delay(25_000)
            }
        }
    }

    actual fun stop() {
        job?.cancel(); job = null
        _current.value = ""
    }
}

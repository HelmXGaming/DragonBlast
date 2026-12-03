package com.dfdx047.dragonblast

import android.app.Application
import com.dfdx047.dragonblast.data.AppPaths

class DragonBlastApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppPaths.init(this)
    }

    companion object {
        const val GITHUB_URL = "https://github.com/dfdx047"
        const val REPO_URL = "https://github.com/dfdx047/DragonBlast"
        const val YOUTUBE_URL = "https://www.youtube.com/@DFDX47"
        const val DISCORD_URL = "https://discord.gg/nXSANX9V6k"
        const val KOFI_URL = "https://ko-fi.com/dfdx047"
        const val UPSTREAM_URL = "https://github.com/moddedrounds/RB2-Android"
        const val RECOMP_URL = "https://github.com/WistfulHopes/RB2"
    }
}

package com.betterflix.tv

import android.app.Application
import android.os.Build
import com.betterflix.tv.browser.GeckoRuntimeManager
import com.betterflix.tv.companion.QrCompanionServer
import com.betterflix.tv.data.BetterFlixRepository

class BetterFlixApp : Application() {

    lateinit var repository: BetterFlixRepository
        private set

    lateinit var geckoManager: GeckoRuntimeManager
        private set

    lateinit var companionServer: QrCompanionServer
        private set

    override fun onCreate() {
        super.onCreate()
        // Only initialize repository, GeckoRuntimeManager & QR HTTP server in the main app process,
        // NOT inside GeckoView child processes (:tab, :gpu, etc.)!
        val procName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) getProcessName() else packageName
        if (procName != packageName) return

        repository = BetterFlixRepository(this)
        geckoManager = GeckoRuntimeManager(this, repository)
        companionServer = QrCompanionServer(this, repository)
        companionServer.start()
    }

    override fun onTerminate() {
        if (::companionServer.isInitialized) {
            companionServer.stop()
        }
        super.onTerminate()
    }
}

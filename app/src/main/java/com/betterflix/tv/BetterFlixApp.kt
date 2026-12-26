package com.betterflix.tv

import android.app.Application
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
        repository = BetterFlixRepository(this)
        geckoManager = GeckoRuntimeManager(this, repository)
        companionServer = QrCompanionServer(this, repository)
        companionServer.start()
    }

    override fun onTerminate() {
        companionServer.stop()
        super.onTerminate()
    }
}

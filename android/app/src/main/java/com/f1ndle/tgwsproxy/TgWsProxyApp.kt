package com.f1ndle.tgwsproxy

import android.app.Application
import com.f1ndle.tgwsproxy.keepalive.ShizukuHelper

class TgWsProxyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        NativeProxy.load()
        ProxyBridge.syncFromNative()
        ShizukuHelper.init()
    }
}


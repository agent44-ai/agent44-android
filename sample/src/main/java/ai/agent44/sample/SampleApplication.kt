package ai.agent44.sample

import android.app.Application
import ai.agent44.Agent44
import ai.agent44.core.Agent44Storage
import ai.agent44.model.TextContent

class SampleApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Build with -Pagent44.key=a44_pub_… (your Android app's key from Settings › Apps).
        if (BuildConfig.AGENT44_KEY.isBlank()) return
        Agent44.configure(
            context = this,
            publicKey = BuildConfig.AGENT44_KEY,
            storage = Agent44Storage.secureIdentity(this),
            welcomeMessages = listOf(TextContent("Hi there 👋 What can we help you with?")),
            deepLinkSchemes = listOf("agent44sample"),
            onError = { error, context -> android.util.Log.w("sample", "agent44 ${context.name}: $error") },
        )
    }
}

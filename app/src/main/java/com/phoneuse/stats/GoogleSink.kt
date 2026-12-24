package com.phoneuse.stats

import android.content.Context
import android.os.Bundle
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.analytics.FirebaseAnalytics.ConsentStatus
import com.google.firebase.analytics.FirebaseAnalytics.ConsentType

/**
 * Google Analytics for Firebase with everything off that isn't counting: no advertising ID, nothing for ads, no
 * automatic screens (see AndroidManifest.xml), and nothing starts before [open].
 */
internal class GoogleSink private constructor(private val analytics: FirebaseAnalytics) : Sink {
    override fun step(name: String, facts: Map<String, Any>) {
        val with = Bundle(facts.size)
        for ((key, value) in facts) if (value is Number) with.putLong(key, value.toLong()) else with.putString(key, value.toString())
        analytics.logEvent(name, with)
    }

    override fun trait(name: String, value: String) = analytics.setUserProperty(name, value)

    override fun forget(stop: Boolean) {
        analytics.resetAnalyticsData()
        if (stop) analytics.setAnalyticsCollectionEnabled(false)
    }

    companion object {
        /** Starts Google's library: call it off the main thread. Null when the build carries no settings for it. */
        fun open(context: Context): Sink? {
            FirebaseApp.initializeApp(context) ?: return null
            val analytics = FirebaseAnalytics.getInstance(context)
            analytics.setConsent(
                mapOf(
                    ConsentType.ANALYTICS_STORAGE to ConsentStatus.GRANTED,
                    ConsentType.AD_STORAGE to ConsentStatus.DENIED,
                    ConsentType.AD_USER_DATA to ConsentStatus.DENIED,
                    ConsentType.AD_PERSONALIZATION to ConsentStatus.DENIED,
                ),
            )
            analytics.setAnalyticsCollectionEnabled(true)
            return GoogleSink(analytics)
        }
    }
}

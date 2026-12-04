package com.adyen.issuing.exampleapp.common

import android.app.Activity
import java.lang.ref.WeakReference

/**
 * Supplies the currently resumed host to the provisioning SDKs without retaining it across rotation.
 *
 * Forward Activity resume/pause events to this object and pass [requireActivity] as the SDK's
 * activity-provider callback. The SDK resolves the host when needed rather than capturing the
 * Activity that originally created the ViewModel. Call these methods on the main thread.
 */
class ResumedActivityProvider {
    private var resumedActivity = WeakReference<Activity>(null)

    fun onResume(activity: Activity) {
        resumedActivity = WeakReference(activity)
    }

    fun onPause(activity: Activity) {
        if (resumedActivity.get() === activity) resumedActivity.clear()
    }

    /** Returns the current host, or throws if no Activity is resumed. Do not substitute a stale host. */
    fun requireActivity(): Activity = checkNotNull(resumedActivity.get()) {
        "No resumed provisioning Activity"
    }
}

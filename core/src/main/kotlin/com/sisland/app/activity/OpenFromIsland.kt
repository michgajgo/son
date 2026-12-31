package com.sisland.app.activity

/** A tap belongs to a single window. Never follow it with a launch over a new screen. */
class OpenFromIsland(private val destination: String, private val origin: String, private val revision: Long) {
    private var retry = false
    fun stillWaiting(foreground: String, windowRevision: Long) =
        retry && destination != foreground && foreground == origin && revision == windowRevision

    fun retryIfWaiting(foreground: String, windowRevision: Long, launchPackage: () -> Unit) {
        val waiting=stillWaiting(foreground,windowRevision)
        retry=false
        if (waiting) launchPackage()
    }

    fun dispatch(sendActivity: () -> Boolean, launchPackage: () -> Boolean, watchDelivery: () -> Unit): Boolean {
        if (!sendActivity()) return launchPackage()
        // A successful send can still be dropped by Android's background-activity policy.
        if (origin != destination) {
            retry=true
            watchDelivery()
        }
        return true
    }
}

package com.sisland.app.activity

/** A tap belongs to a single window. Never follow it with a launch over a new screen. */
class OpenFromIsland(private val destination: String, private val origin: String, private val revision: Long) {
    fun stillWaiting(foreground: String, windowRevision: Long) =
        destination != foreground && foreground == origin && revision == windowRevision

    fun dispatch(sendActivity: () -> Boolean, launchPackage: () -> Boolean, watchDelivery: () -> Unit): Boolean {
        if (!sendActivity()) return launchPackage()
        // A successful send can still be dropped by Android's background-activity policy.
        if (origin != destination) watchDelivery()
        return true
    }
}

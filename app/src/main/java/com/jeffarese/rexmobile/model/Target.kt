package com.jeffarese.rexmobile.model

/** Where to go when a row is tapped. */
data class Target(val hostId: String, val sessionId: String, val windowId: String, val blockId: String?)

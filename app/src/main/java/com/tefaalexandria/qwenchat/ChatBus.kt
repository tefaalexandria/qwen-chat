package com.tefaalexandria.qwenchat

import java.util.concurrent.CopyOnWriteArrayList

/**
 * The one place the running request publishes to the screen. It lives in the app's single
 * process, so a listener added by the chat screen is called the moment new text arrives,
 * with no broadcast flags or receivers in the way.
 *
 * The text itself belongs to the service; the screen only displays what is here.
 */
object ChatBus {

    /** The answer text received so far for the request in flight, or null. */
    @Volatile
    var liveText: String? = null
        private set

    private val listeners = CopyOnWriteArrayList<(String?) -> Unit>()

    fun add(listener: (String?) -> Unit) {
        listeners.add(listener)
    }

    fun remove(listener: (String?) -> Unit) {
        listeners.remove(listener)
    }

    /** Called by the service on every update; a null means "nothing streaming right now". */
    fun publish(text: String?) {
        liveText = text
        for (listener in listeners) {
            try {
                listener(text)
            } catch (ignored: Throwable) {
                // a screen that went away must not break the request
            }
        }
    }
}

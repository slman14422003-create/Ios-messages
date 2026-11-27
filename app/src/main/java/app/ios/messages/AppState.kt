package app.ios.messages

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow

/** Process-wide, memory-only state shared by the activity, the view-model and the notifier. */
object AppState {
    /** True between onResume and onPause of MainActivity. */
    @Volatile var foreground = false

    /** Prefs.key(address) of the conversation currently on screen, or null. */
    @Volatile var openKey: String? = null

    /**
     * Thread id of an incoming SMS the receiver just handled (-1 when unknown). Lets an open app reload that one
     * conversation instead of everything. Nobody listening (process has no UI) costs nothing.
     */
    val incoming = MutableSharedFlow<Long>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
}

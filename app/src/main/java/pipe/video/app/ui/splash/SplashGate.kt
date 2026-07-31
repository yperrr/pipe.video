package pipe.video.app.ui.splash

/**
 * The intro belongs to a cold start only. This process-wide latch keeps it from
 * replaying when the activity comes back (resume) or is merely recreated —
 * rotation, unfolding, theme or language change. It resets by itself, since a new
 * process is exactly what a real relaunch means.
 */
object SplashGate {

    private var played = false

    /** Returns true for the first caller of the process, false forever after. */
    fun claim(): Boolean {
        if (played) return false
        played = true
        return true
    }
}

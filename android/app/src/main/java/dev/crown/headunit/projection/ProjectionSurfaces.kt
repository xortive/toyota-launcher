package dev.crown.headunit.projection

import android.view.Surface

/**
 * Where projection video goes. The projection page records its surface on the main thread; the head unit's
 * screen on/off state arrives on the projection worker. Both are volatile so either thread can read the result.
 */
class ProjectionSurfaces {
    /** The projection page's surface, or null while the page is not showing. */
    @Volatile var output:Surface?=null; private set
    @Volatile var screenOn=true; private set
    /** The surface video should draw to now: the page's surface while the head unit screen is on. */
    val visible get()=if(screenOn) output else null
    /** Native video command 210 argument: 3 resumes video, 2 pauses it. */
    val videoCommand get()=if(visible!=null)3 else 2
    /** Main thread. */
    fun record(surface:Surface?) { output=surface }
    /** Projection worker. */
    fun screen(on:Boolean) { screenOn=on }
}

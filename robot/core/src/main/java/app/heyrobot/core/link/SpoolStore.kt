package app.heyrobot.core.link

import android.content.Context

/** r2r-msg-2-d F2: Robot's encrypted state store for :link's push receiver while :link's node isn't open; set only in :link (the app's LinkProcessStart). */
object SpoolStore {
    @Volatile var records: ((Context) -> LinkRecords?)? = null
}

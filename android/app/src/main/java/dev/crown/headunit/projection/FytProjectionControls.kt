package dev.crown.headunit.projection

import android.content.Context
import dev.crown.headunit.media.FytModule
import dev.crown.headunit.headunit.PanelVisibility
import dev.crown.headunit.toolkit.FytToolkit
import dev.crown.headunit.toolkit.mainThreadExecutor
import java.util.concurrent.Executor

/** Callbacks are observations: the projection service enqueues them before applying policy. Every callback runs on
 *  [callbacks], so [PanelVisibility] is only touched from that thread. Code 133 is a key event and is never replayed. */
class FytProjectionControls(context:Context,private val key:(Int)->Unit,
    private val screen:(Boolean)->Unit,private val ignition:(Boolean)->Unit,
    private val mixerNavigation:(Boolean?)->Unit={},callbacks:Executor=mainThreadExecutor) {
    private val panel=PanelVisibility()
    private val system=FytModule(context,0,listOf(1,3,111,133,168),{ code,values,_ ->
        if(code==111)mixerNavigation(values?.singleOrNull()?.takeIf {it in 0..1}?.let {it==1})
        values?.firstOrNull()?.let { value ->
            when(code) {
                1->ignition(value==1)
                3,168->panel.observe(code,value)?.let(screen)
                133->ProjectionHardwareKeys.fromAndroid(value)?.let(key)
            }
        }
    },{ready ->if(!ready)mixerNavigation(null)},FytToolkit.get(context),callbacks)
    fun start()=system.start()
    fun close()=system.close()
}

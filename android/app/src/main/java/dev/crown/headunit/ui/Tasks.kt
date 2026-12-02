package dev.crown.headunit.ui

/**
 * A typed action-screen task. [action] and [args] are its saved form inside [ActionScreen], so a task
 * survives activity recreation; each feature's task type produces and decodes its own arguments.
 */
interface Task {
    val action:String
    val args:List<String> get()=emptyList()
}

/** Builds the full-page screen for this task. */
fun Task.screen(title:String,detail:String="",options:List<String> = emptyList(),selected:Int=-1,value:String="",numeric:Boolean=false,confirm:Boolean=false)=
    ActionScreen(action,title,detail,options,selected,value,numeric,args,confirm)

/** What submitting an action screen led to. */
sealed interface TaskResult {
    /** The task finished: its action screens close, then [then] runs on the page they return to. */
    class Done(val then:(()->Unit)?=null):TaskResult
    /** A further step: [screen] opens on top of the current action screen. */
    class Open(val screen:ActionScreen):TaskResult
    /** The input or current state cannot be applied; the screen shows [message] and stays open. */
    class Error(val message:String):TaskResult
}

/** Runs one feature's tasks: [submit] returns null for an action this handler does not own. */
interface TaskHandler {
    fun submit(screen:ActionScreen,index:Int,value:String):TaskResult?
}

/** Every element from [from] on as an Int, or null when any of them is not a number. */
internal fun List<String>.ints(from:Int=0):List<Int>?=drop(from).map { it.toIntOrNull() ?: return null }

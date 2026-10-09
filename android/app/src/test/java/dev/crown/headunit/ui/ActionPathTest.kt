package dev.crown.headunit.ui

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ActionPathTest {
    @Test fun nestedConfirmationBackReturnsToItsChoiceScreen() {
        val path=ActionPath()
        path.open(ActionScreen("radio-region","Region",options=listOf("USA","Japan")))
        path.open(ActionScreen("radio-region-confirm","Change region",args=listOf("1"),confirm=true))
        assertTrue(path.previous()); assertEquals("radio-region",path.last().action)
        assertFalse(path.previous()); assertTrue(path.isEmpty())
    }
    @Test fun revisitingAnActionTrimsNestedStepsAndPreservesFormDraft() {
        val path=ActionPath();val form=ActionScreen("phone-name","Name",value="Crown")
        path.open(form);path[path.lastIndex]=form.copy(value="My Crown")
        path.open(ActionScreen("phone-delete","Delete",args=listOf("phone-1"),confirm=true))
        assertTrue(path.previous());assertEquals("My Crown",path.last().value)
        path.open(ActionScreen("phone-name","Name",value="New Crown"))
        assertEquals(1,path.size);assertEquals("New Crown",path.last().value)
    }
    @Test fun applicationCodeCannotReintroduceModalUiApis() {
        val candidates=listOf(File("src/main/java/dev/crown/headunit"),File("android/app/src/main/java/dev/crown/headunit"))
        val root=candidates.firstOrNull { it.isDirectory } ?: error("Cannot locate application sources")
        val banned=Regex("\\b(AlertDialog|Dialog|DialogFragment|PopupWindow|PopupMenu|DatePickerDialog|TimePickerDialog|BottomSheetDialog|ModalBottomSheet|BasicAlertDialog)\\b")
        val offending=root.walkTopDown().filter { it.extension=="kt" && banned.containsMatchIn(it.readText()) }.map { it.relativeTo(root).path }.toList()
        assertTrue("Modal UI APIs found in $offending",offending.isEmpty())
    }
}

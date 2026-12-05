package app.m1k3.ai.domain.avatar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FaceChoiceTest {
    @Test
    fun theFoxIsTheFaceUntilOneIsPicked() {
        assertEquals(FaceChoice.PHOSPHOR_FOX, FaceChoice.default)
        assertEquals(FaceChoice.PHOSPHOR_FOX, FaceChoice.fromKey(null))
        assertEquals(FaceChoice.PHOSPHOR_FOX, FaceChoice.fromKey(""))
        assertEquals(FaceChoice.PHOSPHOR_FOX, FaceChoice.fromKey("Inkfish"))
    }

    @Test
    fun aSavedKeyReadsBack() {
        for (choice in FaceChoice.entries) assertEquals(choice, FaceChoice.fromKey(choice.key))
    }

    @Test
    fun theKeysAreDistinctAndNotBlank() {
        val keys = FaceChoice.entries.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(keys.none { it.isBlank() })
    }

    @Test
    fun thePickerListsThePixelFaceFirstAndNoneLastAsOnTheIPhone() {
        val listed = FaceChoice.picker()
        assertEquals(FaceChoice.PIXEL_FACE, listed.first())
        assertEquals(FaceChoice.NONE, listed.last())
        assertEquals(FaceChoice.entries.toSet(), listed.toSet())
    }

    @Test
    fun onlyTheFoxAsksForThe3DView() {
        assertTrue(FaceChoice.PHOSPHOR_FOX.wants3D)
        assertFalse(FaceChoice.PIXEL_FACE.wants3D)
        assertFalse(FaceChoice.NONE.wants3D)
    }

    @Test
    fun noneShowsNoFaceAtAll() {
        assertFalse(FaceChoice.NONE.showsFace)
        assertTrue(FaceChoice.PIXEL_FACE.showsFace)
        assertTrue(FaceChoice.PHOSPHOR_FOX.showsFace)
    }

    @Test
    fun everyChoiceSaysWhatItIsInOneLine() {
        for (choice in FaceChoice.entries) {
            assertTrue(choice.displayName.isNotBlank())
            assertTrue(choice.footer.isNotBlank())
            assertFalse(choice.footer.contains('\n'))
        }
    }
}

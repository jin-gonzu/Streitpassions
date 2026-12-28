package com.example.streitpatience

import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartMenuControllerTest {

    @Test
    fun doneActionFinishesWithoutKeyEvent() {
        assertTrue(
            StartMenuController.isNameInputDone(
                EditorInfo.IME_ACTION_DONE,
                KeyEvent.KEYCODE_UNKNOWN,
                KeyEvent.ACTION_UP
            )
        )
    }

    @Test
    fun enterDownFinishesNameInput() {
        assertTrue(
            StartMenuController.isNameInputDone(
                EditorInfo.IME_ACTION_UNSPECIFIED,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.ACTION_DOWN
            )
        )
    }

    @Test
    fun numpadEnterDownFinishesNameInput() {
        assertTrue(
            StartMenuController.isNameInputDone(
                EditorInfo.IME_ACTION_UNSPECIFIED,
                KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.ACTION_DOWN
            )
        )
    }

    @Test
    fun enterUpDoesNotFinishAgain() {
        assertFalse(
            StartMenuController.isNameInputDone(
                EditorInfo.IME_ACTION_UNSPECIFIED,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.ACTION_UP
            )
        )
    }

    @Test
    fun otherKeyDoesNotFinishNameInput() {
        assertFalse(
            StartMenuController.isNameInputDone(
                EditorInfo.IME_ACTION_UNSPECIFIED,
                KeyEvent.KEYCODE_A,
                KeyEvent.ACTION_DOWN
            )
        )
    }
}

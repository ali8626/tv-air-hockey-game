package com.example.airhockey

import android.app.Activity
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent

class MainActivity : Activity() {

    private lateinit var gameView: AirHockeyView
    private val gamepadIds = ArrayList<Int>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Settings.init(this)
        gameView = AirHockeyView(this) { finish() }
        setContentView(gameView)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val up = event.action == KeyEvent.ACTION_UP
        if (!down && !up) return super.dispatchKeyEvent(event)
        if (down && event.repeatCount > 0) return true
        gameView.onKey(event.keyCode, down, playerOf(event.deviceId))
        return true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val isJoystick =
            (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        if (!isJoystick) return super.dispatchGenericMotionEvent(event)
        if (event.action != MotionEvent.ACTION_MOVE) return true

        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        val x = if (hatX != 0f) hatX else event.getAxisValue(MotionEvent.AXIS_X)
        val y = if (hatY != 0f) hatY else event.getAxisValue(MotionEvent.AXIS_Y)

        gameView.setStick(playerOf(event.deviceId), x, y)
        return true
    }

    /**
     * الريموت وأي جهاز غير Gamepad يُعامَل كلاعب 0.
     * أول يد تحكم متصلة تصبح اللاعب 0، والثانية اللاعب 1.
     */
    private fun playerOf(deviceId: Int): Int {
        val dev = InputDevice.getDevice(deviceId) ?: return 0
        val isPad =
            (dev.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (dev.sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        if (!isPad) return 0
        if (!gamepadIds.contains(deviceId)) {
            if (gamepadIds.size >= 2) return 0
            gamepadIds.add(deviceId)
        }
        return gamepadIds.indexOf(deviceId)
    }
}

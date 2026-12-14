package com.example.airhockey

import android.app.Activity
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent

class MainActivity : Activity() {

    private lateinit var gameView: AirHockeyView

    // ربط أجهزة يد التحكم باللاعبين (0 = الأول، 1 = الثاني)
    private val devicePlayer = HashMap<Int, Int>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Settings.init(this)
        gameView = AirHockeyView(this) { finish() }
        setContentView(gameView)
    }

    override fun onResume() {
        super.onResume()
        gameView.resume()
    }

    override fun onPause() {
        gameView.pause()
        super.onPause()
    }

    override fun onDestroy() {
        gameView.release()
        super.onDestroy()
    }

    // أزرار الريموت ويد التحكم
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP) {
            val player = playerOf(event.deviceId, event.source)
            val down = event.action == KeyEvent.ACTION_DOWN
            if (gameView.onKey(event.keyCode, down, player)) return true
        }
        return super.dispatchKeyEvent(event)
    }

    // عصا يد التحكم
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val isJoystick =
            (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK

        if (isJoystick && event.action == MotionEvent.ACTION_MOVE) {
            val player = playerOf(event.deviceId, event.source)
            val x = (event.getAxisValue(MotionEvent.AXIS_X) +
                    event.getAxisValue(MotionEvent.AXIS_HAT_X)).coerceIn(-1f, 1f)
            val y = (event.getAxisValue(MotionEvent.AXIS_Y) +
                    event.getAxisValue(MotionEvent.AXIS_HAT_Y)).coerceIn(-1f, 1f)
            gameView.setStick(player, x, y)
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }

    /**
     * الريموت وأي جهاز غير يد تحكم يتحكم باللاعب الأول.
     * أول يد تحكم تُربط باللاعب الأول، والثانية باللاعب الثاني.
     */
    private fun playerOf(deviceId: Int, source: Int): Int {
        val isPad =
            (source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                    (source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        if (!isPad) return 0

        devicePlayer[deviceId]?.let { return it }
        if (devicePlayer.size >= 2) return 0

        val player = devicePlayer.size
        devicePlayer[deviceId] = player
        return player
    }
}

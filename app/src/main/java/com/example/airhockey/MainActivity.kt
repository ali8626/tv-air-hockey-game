package com.example.airhockey

import android.app.Activity
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent

class MainActivity : Activity() {

    private lateinit var gameView: AirHockeyView

    // ربط كل جهاز تحكم بلاعب (0 = الأيسر، 1 = الأيمن)
    private val deviceToPlayer = HashMap<Int, Int>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        gameView = AirHockeyView(this)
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

    // أزرار الريموت (D-Pad) ويد التحكم
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP) {
            val handled = gameView.onKey(event.keyCode, event.action == KeyEvent.ACTION_DOWN)
            if (handled) return true
        }
        return super.dispatchKeyEvent(event)
    }

    // عصا يد التحكم (Analog Stick)
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val isJoystick =
            (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK

        if (isJoystick && event.action == MotionEvent.ACTION_MOVE) {
            val player = deviceToPlayer.getOrPut(event.deviceId) {
                if (deviceToPlayer.size < 2) deviceToPlayer.size else -1
            }
            if (player >= 0) {
                // بعض الأزرار ترسل الاتجاه عبر HAT بدلاً من العصا
                val x = (event.getAxisValue(MotionEvent.AXIS_X) +
                        event.getAxisValue(MotionEvent.AXIS_HAT_X)).coerceIn(-1f, 1f)
                val y = (event.getAxisValue(MotionEvent.AXIS_Y) +
                        event.getAxisValue(MotionEvent.AXIS_HAT_Y)).coerceIn(-1f, 1f)
                gameView.setStick(player, x, y)
                return true
            }
        }
        return super.dispatchGenericMotionEvent(event)
    }
}

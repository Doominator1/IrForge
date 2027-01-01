package nz.irforge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.ContextCompat
import nz.irforge.data.Engine
import nz.irforge.ui.Root

class MainActivity : ComponentActivity() {
    private val app get() = App.I

    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Engine.ACTION_PERM, UsbManager.ACTION_USB_DEVICE_ATTACHED -> app.engine.refreshDevice(requestPermission = i.action != Engine.ACTION_PERM)
                UsbManager.ACTION_USB_DEVICE_DETACHED -> app.engine.onDetached(
                    if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    else @Suppress("DEPRECATION") i.getParcelableExtra(UsbManager.EXTRA_DEVICE))
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val f = IntentFilter().apply {
            addAction(Engine.ACTION_PERM); addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED); addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(this, rx, f, ContextCompat.RECEIVER_NOT_EXPORTED)
        app.engine.refreshDevice(requestPermission = app.settings.autoConnect.state.value)
        setContent { Root(app) { on -> setKeepOn(on) } }
    }

    private fun setKeepOn(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) app.engine.refreshDevice(true)
    }

    override fun onResume() { super.onResume(); app.engine.refreshDevice(false) }

    override fun onDestroy() {
        try { unregisterReceiver(rx) } catch (_: Exception) { }
        if (isFinishing) app.engine.stopJob()
        super.onDestroy()
    }
}

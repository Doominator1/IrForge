package nz.irforge

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import nz.irforge.ui.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import android.os.Looper

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ShotTest {
    @get:Rule val rule = createComposeRule()

    private fun app(): App {
        val a = App.I
        var n = 0
        while ((a.db.value == null || a.tree.value == null) && n++ < 400) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(25) }
        return a
    }

    private fun shot(name: String, h: Int = 891, content: @androidx.compose.runtime.Composable (App, Nav) -> Unit) {
        val a = app()
        rule.setContent { IRTheme(true) { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.androidx_fill()) { content(a, Nav()) } } }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/shots/$name.png")
    }

    @Test fun remoteJvc() = shot("remote_jvc") { a, n -> RemoteScreen(a, n, "db:TVs/JVC/JVC_LT-49HW97U.ir") }
    @Test fun remoteAc() = shot("remote_ac") { a, n -> RemoteScreen(a, n, a.db.value!!.remotes.first { it.path.startsWith("ACs/") && it.buttonCount > 8 }.key) }
    @Test fun remoteMedia() = shot("remote_media") { a, n -> RemoteScreen(a, n, a.db.value!!.remotes.first { it.path.startsWith("Blu-Ray/") && it.buttonCount > 30 }.key) }
    @Test fun remoteSparse() = shot("remote_sparse") { a, n -> RemoteScreen(a, n, a.db.value!!.remotes.first { it.path.startsWith("Fans/") && it.buttonCount in 3..6 }.key) }
    @Test fun library() = shot("library") { a, n -> LibraryScreen(a, n) }
    @Test fun folderTVs() = shot("folder_tvs") { a, n -> FolderScreen(a, n, "TVs") }
    @Test fun loop() = shot("loop") { a, n -> LoopScreen(a, n) }
    @Test fun home() = shot("home") { a, n -> HomeScreen(a, n) }
}

fun androidx.compose.ui.Modifier.androidx_fill() = this.then(androidx.compose.ui.Modifier.fillMaxSize()).background(androidx.compose.ui.graphics.Color.Black)

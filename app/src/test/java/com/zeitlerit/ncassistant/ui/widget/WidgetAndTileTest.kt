package com.zeitlerit.ncassistant.ui.widget

import android.app.Application
import android.content.ComponentName
import android.content.Context
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.testing.unit.hasStartActivityClickAction
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasTestTag
import androidx.glance.testing.unit.hasText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zeitlerit.ncassistant.R
import com.zeitlerit.ncassistant.ui.launch.LaunchRequest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class WidgetAndTileTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `the widget buttons open a new conversation and the recorder`() =
        runGlanceAppWidgetUnitTest {
            setContext(context)
            provideComposable { GlanceTheme { WidgetContent() } }

            onNode(hasText(context.getString(R.string.new_conversation))).assertExists()
            onNode(hasText(context.getString(R.string.record_and_transcribe))).assertExists()
            onNode(hasTestTag("widget-chat")).assert(hasStartActivityClickAction(LaunchRequest.NewConversation.toIntent(context)))
            onNode(hasTestTag("widget-record")).assert(hasStartActivityClickAction(LaunchRequest.RecordSpeech.toIntent(context)))
        }

    @Test
    fun `the tile opens the recorder and only the system can bind it`() {
        assertEquals(LaunchRequest.RecordSpeech, LaunchRequest.fromIntent(RecordTileService.recordIntent(context)))

        val service = context.packageManager.getServiceInfo(ComponentName(context, RecordTileService::class.java), 0)
        assertEquals("android.permission.BIND_QUICK_SETTINGS_TILE", service.permission)
    }
}

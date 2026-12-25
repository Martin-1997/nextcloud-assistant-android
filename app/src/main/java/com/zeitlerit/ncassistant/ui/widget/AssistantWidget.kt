package com.zeitlerit.ncassistant.ui.widget

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.semantics
import androidx.glance.semantics.testTag
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import com.zeitlerit.ncassistant.R
import com.zeitlerit.ncassistant.ui.launch.LaunchRequest

/** Home-screen widget with two buttons: new conversation, and record speech to transcribe. */
class AssistantWidget : GlanceAppWidget() {
    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) = provideContent { GlanceTheme { WidgetContent() } }
}

class AssistantWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AssistantWidget()
}

@Composable
internal fun WidgetContent() {
    Row(
        GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(24.dp)
            .padding(8.dp),
    ) {
        WidgetButton(R.drawable.ic_glyph_chat, R.string.new_conversation, LaunchRequest.NewConversation, "widget-chat")
        Spacer(GlanceModifier.width(8.dp))
        WidgetButton(R.drawable.ic_glyph_mic, R.string.record_and_transcribe, LaunchRequest.RecordSpeech, "widget-record")
    }
}

@Composable
private fun RowScope.WidgetButton(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    request: LaunchRequest,
    tag: String,
) {
    val context = LocalContext.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            GlanceModifier
                .defaultWeight()
                .fillMaxHeight()
                .background(GlanceTheme.colors.primaryContainer)
                .cornerRadius(16.dp)
                .clickable(actionStartActivity(request.toIntent(context)))
                .padding(4.dp)
                .semantics { testTag = tag },
    ) {
        Image(
            ImageProvider(icon),
            contentDescription = null,
            colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimaryContainer),
            modifier = GlanceModifier.size(24.dp),
        )
        Text(
            context.getString(label),
            maxLines = 2,
            style = TextStyle(color = GlanceTheme.colors.onPrimaryContainer, textAlign = TextAlign.Center),
        )
    }
}

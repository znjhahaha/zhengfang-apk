package com.tyust.course.ui.screen

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tyust.course.schedule.TimetableShareCardModel
import com.tyust.course.schedule.TimetableShareCardRenderer
import com.tyust.course.schedule.TimetableShareCardSharer
import com.tyust.course.ui.system.LiquidSwitch
import com.tyust.course.ui.system.SystemPrimaryButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 课表分享卡片：本地渲染 PNG，可隐藏教师与教室后再调用系统分享。 */
@Composable
fun TimetableShareCardDialog(model: TimetableShareCardModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var showTeacher by remember(model) { mutableStateOf(model.showTeacher) }
    var showLocation by remember(model) { mutableStateOf(model.showLocation) }
    val preview by produceState<Bitmap?>(initialValue = null, model, showTeacher, showLocation) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                TimetableShareCardRenderer.render(model.copy(showTeacher = showTeacher, showLocation = showLocation))
            }.getOrNull()
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().padding(20.dp).widthIn(max = 520.dp)) {
            Column(Modifier.padding(18.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("分享课表卡片", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Box(Modifier.fillMaxWidth().heightIn(max = 380.dp).clip(RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center) {
                    preview?.let {
                        Image(it.asImageBitmap(), contentDescription = "课表卡片预览", contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth())
                    } ?: Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                ShareOptionRow("显示教师", showTeacher) { showTeacher = it }
                ShareOptionRow("显示教室", showLocation) { showLocation = it }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.height(0.dp))
                    SystemPrimaryButton("分享", onClick = {
                        val bitmap = preview ?: return@SystemPrimaryButton
                        runCatching { TimetableShareCardSharer.writeAndShare(context, bitmap) }
                        onDismiss()
                    }, modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun ShareOptionRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        LiquidSwitch(checked = checked, onCheckedChange = onChange)
    }
}

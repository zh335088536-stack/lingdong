package com.personal.lingdong.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.personal.lingdong.data.DiagCategory
import com.personal.lingdong.data.DiagnosticLogger
import com.personal.lingdong.ui.theme.LingDongType
import com.personal.lingdong.ui.theme.LocalLingDongColors
import kotlinx.coroutines.launch

/**
 * 内置「自动脱敏调试日志中心」页面：
 * - 按级别筛选（全部 / 错误 / 网络 / MQTT）实时查看日志
 * - 详细调试模式开关
 * - 一键复制最近 100 行（附设备型号、Android 版本、App 版本头）
 * - 一键通过 FileProvider 导出 .txt 文件（无需全盘存储权限）
 * - 清空日志
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticLogSheet(
    verboseEnabled: Boolean,
    onToggleVerbose: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalLingDongColors.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val ioScope = androidx.compose.runtime.rememberCoroutineScope()

    var selectedFilter by remember { mutableStateOf(DiagCategory.ALL) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var actionHint by remember { mutableStateOf<String?>(null) }
    var lines by remember { mutableStateOf<List<String>>(emptyList()) }

    androidx.compose.runtime.LaunchedEffect(selectedFilter, refreshTick) {
        lines = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            DiagnosticLogger.readLines(filter = selectedFilter, maxLines = 250)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.bgSurface,
        contentColor = colors.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("自动脱敏调试日志", style = LingDongType.ScreenTitle, color = colors.textPrimary)
                    Text(
                        text = "已自动屏蔽 Token、手机号、IMEI、车架号与精确经纬度",
                        style = LingDongType.Caption,
                        color = colors.textSecondary
                    )
                }
                TextButton(onClick = { refreshTick++ }) {
                    Text("刷新", color = colors.accentElectric)
                }
            }

            // 详细调试模式开关
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = colors.bgSurfaceElevated,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("详细调试模式", style = LingDongType.CardTitle, color = colors.textPrimary)
                        Text(
                            text = "默认仅记录精简事件与错误，开启后记录详细 MQTT 下行帧",
                            style = LingDongType.Caption,
                            color = colors.textSecondary
                        )
                    }
                    Switch(
                        checked = verboseEnabled,
                        onCheckedChange = {
                            onToggleVerbose(it)
                            refreshTick++
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.bgCanvas,
                            checkedTrackColor = colors.accentElectric
                        )
                    )
                }
            }

            // 级别筛选芯片
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(DiagCategory.ALL, DiagCategory.ERROR, DiagCategory.NET, DiagCategory.MQTT, DiagCategory.BLE)
                    .forEach { cat ->
                        FilterChip(
                            selected = selectedFilter == cat,
                            onClick = { selectedFilter = cat },
                            label = { Text(cat.label) }
                        )
                    }
            }

            // 实时日志视图
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 300.dp),
                shape = RoundedCornerShape(16.dp),
                color = colors.bgCanvas,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                if (lines.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("暂无匹配日志", style = LingDongType.Caption, color = colors.textTertiary)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(lines.size, key = { idx -> "${idx}_${lines[idx].hashCode()}" }) { idx ->
                            val line = lines[idx]
                            val lineColor = when {
                                line.contains("[ERROR]") -> colors.danger
                                line.contains("[MQTT]") -> colors.info
                                line.contains("[BLE]") -> colors.warning
                                line.contains("[NET]") -> colors.accentElectric
                                else -> colors.textSecondary
                            }
                            Text(
                                text = line,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                color = lineColor
                            )
                        }
                    }
                }
            }

            if (!actionHint.isNullOrBlank()) {
                Text(text = actionHint.orEmpty(), style = LingDongType.Caption, color = colors.accentElectric)
            }

            // 操作按钮区：复制最近 100 行 / 导出 .txt / 清空
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        ioScope.launch {
                            val copyText = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                DiagnosticLogger.buildCopyText(lastN = 100)
                            }
                            clipboard.setText(AnnotatedString(copyText))
                            actionHint = "已复制最近 100 行脱敏日志（含设备与版本信息）"
                        }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, colors.borderSubtle)
                ) {
                    Text("复制100行", color = colors.textPrimary, fontSize = 13.sp)
                }

                Button(
                    onClick = {
                        ioScope.launch {
                            val exportFile = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                DiagnosticLogger.prepareExportTxtFile(context)
                            }
                            if (exportFile != null) {
                                runCatching {
                                    val uri = FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        exportFile
                                    )
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        putExtra(Intent.EXTRA_SUBJECT, "铃动脱敏调试日志")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "导出脱敏日志 (.txt)"))
                                    actionHint = "已生成脱敏日志文件，请选择分享或保存位置"
                                }.onFailure {
                                    actionHint = "导出分享调起失败"
                                }
                            } else {
                                actionHint = "生成导出文件失败"
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentElectric,
                        contentColor = colors.bgCanvas
                    )
                ) {
                    Text("导出 .txt", fontSize = 13.sp)
                }

                OutlinedButton(
                    onClick = {
                        DiagnosticLogger.clearLogs()
                        refreshTick++
                        actionHint = "已清空本地调试日志"
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, colors.danger.copy(alpha = 0.4f))
                ) {
                    Text("清空", color = colors.danger, fontSize = 13.sp)
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

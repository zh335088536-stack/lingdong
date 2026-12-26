package com.personal.lingdong.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.lingdong.ui.LoginPhase
import com.personal.lingdong.ui.LoginUiState
import com.personal.lingdong.ui.theme.LingDongTheme
import com.personal.lingdong.ui.theme.LingDongType
import com.personal.lingdong.ui.theme.LocalLingDongColors

/**
 * 01 & 03 规范登录页：
 * 仅支持「手机号 → 圆角滑块验证弹窗 → 6位短信验证码 → 安全登录」，严禁任何手动 Token 输入入口。
 */
@Composable
fun LoginScreen(
    state: LoginUiState,
    onPhoneChange: (String) -> Unit,
    onSmsCodeChange: (String) -> Unit,
    onRequestCaptcha: () -> Unit,
    onTicketReceived: (String, String) -> Unit,
    onCaptchaError: (String) -> Unit,
    onDismissCaptcha: () -> Unit,
    onSubmitLogin: () -> Unit
) {
    val colors = LocalLingDongColors.current
    val isBusy = state.phase is LoginPhase.VerifyingSlider ||
        state.phase is LoginPhase.SendingSms ||
        state.phase is LoginPhase.LoggingIn

    if (state.phase is LoginPhase.CaptchaShowing) {
        SliderCaptchaSheet(
            macCode = state.macCode,
            onTicketReceived = onTicketReceived,
            onCaptchaError = onCaptchaError,
            onDismiss = onDismissCaptcha
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 24.dp, vertical = 20.dp)
    ) {
        val phoneVisualTransformation = androidx.compose.runtime.remember { PhoneSpacingTransformation() }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Spacer(modifier = Modifier.weight(1f))
            // 上半区：纯净黑曜石留白 + 极简双弧能量环徽标（不直接设 weight 避免弹出键盘时在 verticalScroll 内被压缩裁剪）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                LingDongEmblem(modifier = Modifier.size(84.dp))
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = "铃动",
                    fontSize = 30.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 2.sp,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "轻盈掌控，静默相伴",
                    style = LingDongType.Body,
                    color = colors.textSecondary
                )
            }
            Spacer(modifier = Modifier.weight(1f))

            // 下半区：浮动圆角卡片（严格仅 4 个核心交互元素）
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = colors.bgSurface,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // 1. 手机号输入框（11位数字，自动格式化 138 0000 0000）
                    OutlinedTextField(
                        value = state.phoneDigits,
                        onValueChange = onPhoneChange,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = {
                            Text("请输入 11 位手机号", color = colors.textTertiary)
                        },
                        textStyle = LingDongType.BodyTabular.copy(
                            fontSize = 16.sp,
                            color = colors.textPrimary
                        ),
                        singleLine = true,
                        visualTransformation = phoneVisualTransformation,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.accentElectric,
                            unfocusedBorderColor = colors.borderSubtle,
                            focusedContainerColor = colors.bgSurfaceElevated,
                            unfocusedContainerColor = colors.bgSurfaceElevated,
                            cursorColor = colors.accentElectric
                        )
                    )

                    // 2. 6位短信验证码输入框，右侧内嵌「获取验证码 / 60s」胶囊按钮
                    OutlinedTextField(
                        value = state.smsCode,
                        onValueChange = onSmsCodeChange,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = {
                            Text("6 位短信验证码", color = colors.textTertiary)
                        },
                        textStyle = LingDongType.BodyTabular.copy(
                            fontSize = 16.sp,
                            color = colors.textPrimary
                        ),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(16.dp),
                        trailingIcon = {
                            val canRequest = !isBusy && state.countdownSeconds == 0
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (canRequest) colors.accentGlow else colors.bgSurface,
                                border = BorderStroke(
                                    1.dp,
                                    if (canRequest) colors.accentElectric.copy(alpha = 0.4f) else colors.borderSubtle
                                ),
                                modifier = Modifier.padding(end = 6.dp)
                            ) {
                                TextButton(
                                    onClick = onRequestCaptcha,
                                    enabled = canRequest,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = when {
                                            state.phase is LoginPhase.VerifyingSlider -> "校验中"
                                            state.phase is LoginPhase.SendingSms -> "发送中"
                                            state.countdownSeconds > 0 -> "${state.countdownSeconds}s"
                                            else -> "获取验证码"
                                        },
                                        style = LingDongType.CaptionTabular,
                                        color = if (canRequest) colors.accentElectric else colors.textTertiary
                                    )
                                }
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.accentElectric,
                            unfocusedBorderColor = colors.borderSubtle,
                            focusedContainerColor = colors.bgSurfaceElevated,
                            unfocusedContainerColor = colors.bgSurfaceElevated,
                            cursorColor = colors.accentElectric
                        )
                    )

                    // 4. 全宽主按钮「安全登录」
                    Button(
                        onClick = onSubmitLogin,
                        enabled = !isBusy && state.phoneDigits.length == 11 && state.smsCode.length >= 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accentElectric,
                            contentColor = colors.bgCanvas,
                            disabledContainerColor = colors.bgSurfaceElevated,
                            disabledContentColor = colors.textTertiary
                        )
                    ) {
                        if (state.phase is LoginPhase.LoggingIn) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = colors.bgCanvas
                            )
                        } else {
                            Text(
                                text = "安全登录",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    // 轻量化成功/状态提示
                    AnimatedVisibility(
                        visible = !state.infoBanner.isNullOrBlank(),
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        Text(
                            text = state.infoBanner.orEmpty(),
                            style = LingDongType.Caption,
                            color = colors.accentElectric,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }

                    // 规范 03：平滑淡入的 SemanticDanger 轻提示条（非 AlertDialog）
                    AnimatedVisibility(
                        visible = !state.errorBanner.isNullOrBlank(),
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = colors.danger.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, colors.danger.copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = state.errorBanner.orEmpty(),
                                style = LingDongType.Caption,
                                color = colors.danger,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

/**
 * 极简双弧能量环几何徽标（Canvas 绘制）
 */
@Composable
private fun LingDongEmblem(modifier: Modifier = Modifier) {
    val colors = LocalLingDongColors.current
    Canvas(modifier = modifier) {
        val strokeOuter = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
        val strokeInner = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)

        // 微弱环境光晕
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(colors.accentGlow, colors.bgCanvas.copy(alpha = 0f))
            ),
            radius = size.minDimension * 0.65f
        )

        // 外弧
        val padOuter = 8.dp.toPx()
        drawArc(
            color = colors.accentElectric,
            startAngle = -140f,
            sweepAngle = 220f,
            useCenter = false,
            topLeft = Offset(padOuter, padOuter),
            size = Size(size.width - padOuter * 2, size.height - padOuter * 2),
            style = strokeOuter
        )

        // 内弧
        val padInner = 20.dp.toPx()
        drawArc(
            color = colors.textPrimary.copy(alpha = 0.85f),
            startAngle = 30f,
            sweepAngle = 210f,
            useCenter = false,
            topLeft = Offset(padInner, padInner),
            size = Size(size.width - padInner * 2, size.height - padInner * 2),
            style = strokeInner
        )
    }
}

/**
 * 将 11 位手机号视觉格式化为 `138 0000 0000`
 */
private class PhoneSpacingTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val formatted = buildString {
            raw.forEachIndexed { index, ch ->
                append(ch)
                if ((index == 2 || index == 6) && index != raw.lastIndex) {
                    append(' ')
                }
            }
        }
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int {
                return when {
                    offset <= 3 -> offset
                    offset <= 7 -> offset + 1
                    else -> offset + 2
                }.coerceAtMost(formatted.length)
            }

            override fun transformedToOriginal(offset: Int): Int {
                return when {
                    offset <= 3 -> offset
                    offset <= 8 -> offset - 1
                    else -> offset - 2
                }.coerceAtMost(raw.length)
            }
        }
        return TransformedText(AnnotatedString(formatted), mapping)
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF090B0E)
@Composable
private fun LoginScreenPreview() {
    LingDongTheme(themeMode = com.personal.lingdong.data.model.ThemeMode.DARK) {
        LoginScreen(
            state = LoginUiState(
                phoneDigits = "13800000000",
                smsCode = "123456",
                countdownSeconds = 42,
                phase = LoginPhase.CodeCountdown(42),
                infoBanner = "验证码已发送"
            ),
            onPhoneChange = {},
            onSmsCodeChange = {},
            onRequestCaptcha = {},
            onTicketReceived = { _, _ -> },
            onCaptchaError = {},
            onDismissCaptcha = {},
            onSubmitLogin = {}
        )
    }
}

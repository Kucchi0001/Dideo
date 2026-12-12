package io.github.kucchi0001.dideo.ui.connect

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kucchi0001.dideo.R
import io.github.kucchi0001.dideo.ui.theme.DideoColors
import io.github.kucchi0001.dideo.ui.theme.DideoMotion
import io.github.kucchi0001.dideo.ui.theme.DideoRadius
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState

/**
 * 连接页。
 *
 * 设计上刻意只有三个元素：品牌、一个输入框、一个按钮。
 * 开屏不该让用户做决定，只该让他做一件事。
 */
@Composable
fun ConnectionScreen(
    onConnected: (baseUrl: String) -> Unit,
    viewModel: ConnectionViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // 连上了就交给上层跳转；这一刻不需要动画，用户已经等过一次网络往返
    LaunchedEffect(state) {
        (state as? ConnectUiState.Connected)?.let { onConnected(it.baseUrl) }
    }

    // 键盘弹起时不能继续居中 —— 平板上键盘能吃掉大半屏，
    // 居中会让输入框和按钮一起被顶出可视区。改成靠上 + 可滚动。
    // isImeVisible 还是实验性 API，这里用 ime 的高度判断，稳定且语义一样
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DideoColors.Base)
            .imePadding(),
        contentAlignment = if (imeVisible) Alignment.TopCenter else Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp)
                .padding(top = if (imeVisible) 24.dp else 0.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BrandMark()

            Spacer(Modifier.height(12.dp))

            Text(
                text = when (state) {
                    is ConnectUiState.Booting -> "正在读取上次的连接…"
                    is ConnectUiState.Connecting -> "正在连接…"
                    is ConnectUiState.Connected -> "已连接"
                    is ConnectUiState.Failed -> "连接失败"
                    is ConnectUiState.NeedPassword -> "这台服务器需要口令"
                    is ConnectUiState.Idle -> "连接到你的视频服务器"
                },
                style = TextStyle(fontSize = 13.sp, lineHeight = 20.sp),
                color = DideoColors.FgMute,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(32.dp))

            when (val s = state) {
                is ConnectUiState.Booting -> Unit

                is ConnectUiState.Connecting -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        color = DideoColors.Accent,
                        strokeWidth = 2.dp,
                    )
                }

                is ConnectUiState.Idle -> {
                    if (s.discovered.isNotEmpty()) {
                        DiscoveredList(
                            servers = s.discovered,
                            onPick = { server -> viewModel.pickDiscovered(server) },
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "或手动输入",
                            fontSize = 11.5.sp,
                            color = DideoColors.FgOff,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    AddressField(
                        value = s.input,
                        onValueChange = viewModel::onInputChange,
                        onSubmit = viewModel::connect,
                        autoFocus = s.discovered.isEmpty(),
                    )
                    Spacer(Modifier.height(12.dp))
                    ErrorLine(s.error)
                    Spacer(Modifier.height(if (s.error != null) 12.dp else 4.dp))
                    PrimaryButton(text = "连接", enabled = s.input.isNotBlank(), onClick = viewModel::connect)
                    Spacer(Modifier.height(6.dp))
                    if (s.searching) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                color = DideoColors.FgMute,
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.size(8.dp))
                            Text("正在搜索局域网…", fontSize = 12.sp, color = DideoColors.FgMute)
                        }
                    } else {
                        TextAction(
                            text = if (s.searched && s.discovered.isEmpty()) {
                                "没搜到服务器，再搜一次"
                            } else {
                                "搜索局域网"
                            },
                            onClick = viewModel::searchLan,
                        )
                    }
                }

                is ConnectUiState.Failed -> {
                    AddressField(
                        value = s.input,
                        onValueChange = viewModel::onInputChange,
                        onSubmit = viewModel::connect,
                        autoFocus = false,
                    )
                    Spacer(Modifier.height(12.dp))
                    ErrorLine(s.error)
                    Spacer(Modifier.height(16.dp))
                    PrimaryButton(text = "重试", enabled = true, onClick = viewModel::retry)
                    if (s.hadSaved) {
                        Spacer(Modifier.height(8.dp))
                        TextAction(text = "换一台服务器", onClick = viewModel::forget)
                    }
                }

                is ConnectUiState.NeedPassword -> {
                    PasswordField(
                        value = s.password,
                        onValueChange = viewModel::onPasswordChange,
                        onSubmit = viewModel::submitPassword,
                    )
                    Spacer(Modifier.height(12.dp))
                    ErrorLine(s.error)
                    Spacer(Modifier.height(if (s.error != null) 12.dp else 16.dp))
                    if (s.submitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = DideoColors.Accent,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        PrimaryButton(
                            text = "进入",
                            enabled = s.password.isNotBlank(),
                            onClick = viewModel::submitPassword,
                        )
                    }
                }

                is ConnectUiState.Connected -> Unit
            }
        }
    }
}

@Composable
private fun DiscoveredList(
    servers: List<io.github.kucchi0001.dideo.data.discovery.DiscoveredServer>,
    onPick: (io.github.kucchi0001.dideo.data.discovery.DiscoveredServer) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(DideoRadius.Sm.dp))
            .border(1.dp, DideoColors.Line, RoundedCornerShape(DideoRadius.Sm.dp)),
    ) {
        servers.forEachIndexed { i, server ->
            if (i > 0) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(DideoColors.LineSoft))
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onPick(server) },
                    )
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = server.name,
                        fontSize = 13.5.sp,
                        color = DideoColors.Fg,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${server.host}:${server.port}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = DideoColors.FgMute,
                    )
                }
            }
        }
    }
}

/**
 * 开屏品牌。
 *
 * 图标 + 文字 + 一道琥珀短线。图标用的是和侧栏同一个品牌资源 ——
 * 之前这里只有文字，进主界面后突然多出个图标，像是两个 App。
 */
@Composable
private fun BrandMark() {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Image(
            painter = painterResource(R.drawable.ic_brand_large),
            contentDescription = null,
            modifier = Modifier.size(56.dp),
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = "Dideo",
            style = TextStyle(
                fontSize = 30.sp,
                lineHeight = 36.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = (-0.7).sp,
            ),
            color = DideoColors.Fg,
        )
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .size(width = 28.dp, height = 2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(DideoColors.Accent),
        )
    }
}

/**
 * 自绘输入框。
 *
 * 不用 OutlinedTextField：Material3 的默认外观（浮动 label、内边距、聚焦色）
 * 和这个产品的语言冲突，改起来比自绘还费劲。
 */
@Composable
private fun AddressField(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    autoFocus: Boolean,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(autoFocus) {
        if (autoFocus) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(DideoRadius.Sm.dp))
            .background(DideoColors.Inset)
            .border(1.dp, DideoColors.Line, RoundedCornerShape(DideoRadius.Sm.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            Text(
                text = "192.168.1.10:2400",
                style = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 14.sp,
                    color = DideoColors.FgOff,
                ),
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 14.sp,
                color = DideoColors.Fg,
            ),
            cursorBrush = SolidColor(DideoColors.Accent),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Go,
            ),
            keyboardActions = KeyboardActions(onGo = {
                keyboard?.hide()
                onSubmit()
            }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
        )
    }
}

@Composable
private fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(DideoRadius.Sm.dp))
            .background(DideoColors.Inset)
            .border(1.dp, DideoColors.Line, RoundedCornerShape(DideoRadius.Sm.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            Text(
                text = "访问口令",
                style = TextStyle(fontSize = 14.sp, color = DideoColors.FgOff),
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            textStyle = TextStyle(fontSize = 14.sp, color = DideoColors.Fg),
            cursorBrush = SolidColor(DideoColors.Accent),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Go,
            ),
            keyboardActions = KeyboardActions(onGo = {
                keyboard?.hide()
                onSubmit()
            }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
        )
    }
}

@Composable
private fun ErrorLine(message: String?) {
    if (message == null) return
    Text(
        text = message,
        style = TextStyle(fontSize = 12.5.sp, lineHeight = 18.sp),
        color = DideoColors.Danger,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PrimaryButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.98f else 1f,
        animationSpec = tween(DideoMotion.Instant),
        label = "btn-scale",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .graphicsLayerScale(scale)
            .clip(RoundedCornerShape(DideoRadius.Sm.dp))
            .background(if (enabled) DideoColors.Accent else DideoColors.Raised)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
            color = if (enabled) DideoColors.FgInv else DideoColors.FgMute,
        )
    }
}

@Composable
private fun TextAction(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = TextStyle(fontSize = 13.sp),
            color = DideoColors.FgDim,
        )
    }
}

private fun Modifier.graphicsLayerScale(scale: Float): Modifier =
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }

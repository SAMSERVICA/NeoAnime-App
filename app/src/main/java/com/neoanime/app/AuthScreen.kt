package com.neoanime.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex

@Composable
fun GlassAuthScreen(
    emailInput: String,
    onEmailChange: (String) -> Unit,
    passInput: String,
    onPassChange: (String) -> Unit,
    rememberMe: Boolean,
    onRememberChange: (Boolean) -> Unit,
    isRegisterMode: Boolean,
    onToggleMode: () -> Unit,
    authMsg: String?,
    authLoading: Boolean,
    onSubmit: () -> Unit,
    onForgotClick: () -> Unit,
    onDismiss: () -> Unit
) {
    var showPassword by remember { mutableStateOf(false) }

    val navy = Color(0xFF071E3D)
    val inputBg = Color(0xE03A5270)
    val placeholderCol = Color(0xFFB8C6DA)
    val mutedLink = Color(0xFF415573)

    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color(0xFFC28C88),
                        Color(0xFF9687AA),
                        Color(0xFF284B93)
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(size.width, size.height)
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xAAE6A092), Color.Transparent),
                    center = Offset(size.width * 0.14f, size.height * 0.12f),
                    radius = size.maxDimension * 0.55f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xBB4B357B), Color.Transparent),
                    center = Offset(size.width * 0.88f, size.height * 0.10f),
                    radius = size.maxDimension * 0.52f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xAA7F8EA0), Color.Transparent),
                    center = Offset(size.width * 0.10f, size.height * 0.88f),
                    radius = size.maxDimension * 0.55f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xAA173D87), Color.Transparent),
                    center = Offset(size.width * 0.90f, size.height * 0.85f),
                    radius = size.maxDimension * 0.52f
                )
            )
        }

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier.widthIn(max = 350.dp).fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Column(
                        modifier = Modifier
                            .padding(top = 42.dp)
                            .fillMaxWidth()
                            .shadow(16.dp, RoundedCornerShape(26.dp), ambientColor = Color(0x44071E3D), spotColor = Color(0x55071E3D))
                            .clip(RoundedCornerShape(26.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        Color(0xDFDCD8E2),
                                        Color(0xD2C4CAE0),
                                        Color(0xCC9BB0D4)
                                    ),
                                    start = Offset(0f, 0f),
                                    end = Offset(800f, 900f)
                                )
                            )
                            .border(BorderStroke(1.dp, Color(0x66FFFFFF)), RoundedCornerShape(26.dp))
                            .padding(start = 24.dp, end = 24.dp, top = 58.dp, bottom = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (isRegisterMode) "ساخت حساب کاربری جدید" else "ورود به حساب کاربری",
                            color = navy,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .clip(RoundedCornerShape(2.dp))
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .background(navy),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Person, contentDescription = null, tint = Color.White, modifier = Modifier.size(21.dp))
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .background(inputBg)
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (emailInput.isEmpty()) {
                                    Text("Email ID / ایمیل", color = placeholderCol, fontSize = 13.sp)
                                }
                                BasicTextField(
                                    value = emailInput,
                                    onValueChange = onEmailChange,
                                    singleLine = true,
                                    textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                    cursorBrush = SolidColor(Color.White),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Email,
                                        imeAction = ImeAction.Next
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .clip(RoundedCornerShape(2.dp))
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .background(navy),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(19.dp))
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .background(inputBg)
                                    .padding(start = 14.dp, end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                    if (passInput.isEmpty()) {
                                        Text("Password / رمز عبور", color = placeholderCol, fontSize = 13.sp)
                                    }
                                    BasicTextField(
                                        value = passInput,
                                        onValueChange = onPassChange,
                                        singleLine = true,
                                        textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                        cursorBrush = SolidColor(Color.White),
                                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Password,
                                            imeAction = ImeAction.Done
                                        ),
                                        keyboardActions = KeyboardActions(onDone = { onSubmit() }),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                Icon(
                                    imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = null,
                                    tint = Color(0xAAC8D6EA),
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) { showPassword = !showPassword }
                                )
                            }
                        }

                        // مرا به خاطر بسپار و فراموشی رمز فقط در بخش ورود نمایش داده می‌شوند
                        if (!isRegisterMode) {
                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable { onRememberChange(!rememberMe) }
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(if (rememberMe) navy else Color.Transparent)
                                            .border(1.5.dp, navy, RoundedCornerShape(2.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (rememberMe) {
                                            Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "مرا به خاطر بسپار",
                                        color = mutedLink,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }

                                Text(
                                    text = "فراموشی رمز؟",
                                    color = mutedLink,
                                    fontSize = 11.5.sp,
                                    fontStyle = FontStyle.Italic,
                                    modifier = Modifier.clickable { onForgotClick() }
                                )
                            }
                        }

                        if (!authMsg.isNullOrBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = authMsg,
                                color = Color(0xFFB00D3B),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(86.dp)
                            .shadow(10.dp, CircleShape)
                            .clip(CircleShape)
                            .background(navy),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.size(44.dp)) {
                            val stroke = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                            drawCircle(
                                color = Color.White,
                                radius = size.width * 0.21f,
                                center = Offset(size.width / 2f, size.height * 0.30f),
                                style = stroke
                            )
                            drawArc(
                                color = Color.White,
                                startAngle = 180f,
                                sweepAngle = 180f,
                                useCenter = false,
                                topLeft = Offset(size.width * 0.14f, size.height * 0.54f),
                                size = Size(size.width * 0.72f, size.height * 0.68f),
                                style = stroke
                            )
                            drawLine(
                                color = Color.White,
                                start = Offset(size.width * 0.14f, size.height * 0.88f),
                                end = Offset(size.width * 0.86f, size.height * 0.88f),
                                strokeWidth = 2.6.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .widthIn(max = 240.dp)
                        .fillMaxWidth(0.68f)
                        .height(46.dp)
                        .shadow(10.dp, RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp))
                        .clip(RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp))
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0x995B6F99),
                                    Color(0xD49BB0CE),
                                    Color(0xE0B4C2DC)
                                )
                            )
                        )
                        .border(
                            BorderStroke(1.dp, Color(0x44FFFFFF)),
                            RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)
                        )
                        .clickable(enabled = !authLoading) { onSubmit() },
                    contentAlignment = Alignment.Center
                ) {
                    if (authLoading) {
                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Text(
                            text = if (isRegisterMode) "ثبت‌نام" else "ورود",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                Text(
                    text = if (isRegisterMode) "قبلاً حساب دارید؟ وارد شوید" else "حساب کاربری ندارید؟ ثبت‌نام کنید",
                    color = Color.White.copy(alpha = 0.94f),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.Black.copy(alpha = 0.22f))
                        .clickable(enabled = !authLoading) { onToggleMode() }
                        .padding(horizontal = 18.dp, vertical = 8.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .zIndex(10f)
                .padding(top = 18.dp, end = 18.dp)
                .size(42.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.28f))
                .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape)
                .clickable(enabled = !authLoading) { onDismiss() },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Close, contentDescription = "بستن", tint = Color.White, modifier = Modifier.size(22.dp))
        }
    }
}

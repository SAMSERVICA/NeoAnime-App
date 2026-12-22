package com.neoanime.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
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
fun NeoAuthScreen(
    palette: NeoPalette,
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

    Box(modifier = Modifier.fillMaxSize()) {
        // پس‌زمینه نقطه‌دار Neo-Brutalism دقیقاً هماهنگ با اپ اصلی
        NeoDotBackground(palette = palette)

        // دکمه بستن مربعی با سایه سخت در گوشه بالا
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .zIndex(10f)
                .padding(top = 18.dp, end = 16.dp)
                .size(44.dp)
                .neoSurface(palette.red, palette.line, palette.shadow, shadowOffset = 3.dp, borderWidth = 2.5.dp)
                .clickable(enabled = !authLoading) { onDismiss() },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Close, contentDescription = "بستن", tint = Color.White, modifier = Modifier.size(22.dp))
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // نشانگر لوگو و تیتر کج Neo-Brutalism
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .neoSurface(palette.yellow, palette.line, palette.shadow, shadowOffset = 4.dp, borderWidth = 2.5.dp)
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text("KURO", color = Color(0xFF111111), fontWeight = FontWeight.Black, fontSize = 20.sp)
                Spacer(Modifier.width(5.dp))
                Box(modifier = Modifier.background(Color(0xFF111111)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                    Text("▶", color = palette.yellow, fontWeight = FontWeight.Black, fontSize = 12.sp)
                }
            }

            Spacer(Modifier.height(14.dp))

            NeoSectionHeader(
                title = if (isRegisterMode) "ساخت حساب جدید" else "ورود به حساب",
                bgColor = if (isRegisterMode) palette.pink else palette.accent,
                textColor = Color(0xFF111111),
                palette = palette
            )

            Spacer(Modifier.height(18.dp))

            // کارت اصلی فرم با کادر ضخیم و سایه سخت
            Column(
                modifier = Modifier
                    .widthIn(max = 380.dp)
                    .fillMaxWidth()
                    .neoSurface(palette.paper, palette.line, palette.shadow, shadowOffset = 6.dp, borderWidth = 3.dp)
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // تب دوگانه ورود / ثبت‌نام به سبک Segmented Control در Neo-Brutalism
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .neoSurface(palette.paper, palette.line, palette.shadow, shadowOffset = 3.dp, borderWidth = 2.5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .background(if (!isRegisterMode) palette.accent else palette.paper)
                            .clickable(enabled = !authLoading && isRegisterMode) { onToggleMode() }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "ورود",
                            color = if (!isRegisterMode) Color(0xFF111111) else palette.ink,
                            fontWeight = FontWeight.Black,
                            fontSize = 13.5.sp
                        )
                    }
                    Box(modifier = Modifier.width(2.5.dp).height(42.dp).background(palette.line))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .background(if (isRegisterMode) palette.pink else palette.paper)
                            .clickable(enabled = !authLoading && !isRegisterMode) { onToggleMode() }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "ثبت‌نام",
                            color = if (isRegisterMode) Color(0xFF111111) else palette.ink,
                            fontWeight = FontWeight.Black,
                            fontSize = 13.5.sp
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))

                // فیلد ایمیل (چپ‌چین برای تایپ راحت ایمیل)
                Text(
                    "ایمیل کاربری",
                    color = palette.ink,
                    fontWeight = FontWeight.Black,
                    fontSize = 12.5.sp,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .neoSurface(palette.bg, palette.line, palette.shadow, shadowOffset = 3.dp, borderWidth = 2.5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(44.dp)
                                .fillMaxHeight()
                                .background(palette.cobalt),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Person, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        Box(modifier = Modifier.width(2.5.dp).fillMaxHeight().background(palette.line))
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (emailInput.isEmpty()) {
                                Text("you@example.com", color = palette.muted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                            BasicTextField(
                                value = emailInput,
                                onValueChange = onEmailChange,
                                singleLine = true,
                                textStyle = TextStyle(color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold),
                                cursorBrush = SolidColor(palette.accent),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Email,
                                    imeAction = ImeAction.Next
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                // فیلد رمز عبور
                Text(
                    "رمز عبور",
                    color = palette.ink,
                    fontWeight = FontWeight.Black,
                    fontSize = 12.5.sp,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .neoSurface(palette.bg, palette.line, palette.shadow, shadowOffset = 3.dp, borderWidth = 2.5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(44.dp)
                                .fillMaxHeight()
                                .background(palette.yellow),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, tint = Color(0xFF111111), modifier = Modifier.size(19.dp))
                        }
                        Box(modifier = Modifier.width(2.5.dp).fillMaxHeight().background(palette.line))
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(start = 12.dp, end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (passInput.isEmpty()) {
                                    Text("••••••••", color = palette.muted, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                }
                                BasicTextField(
                                    value = passInput,
                                    onValueChange = onPassChange,
                                    singleLine = true,
                                    textStyle = TextStyle(color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold),
                                    cursorBrush = SolidColor(palette.accent),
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
                                tint = palette.ink,
                                modifier = Modifier
                                    .size(20.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { showPassword = !showPassword }
                            )
                        }
                    }
                }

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
                                    .size(22.dp)
                                    .background(if (rememberMe) palette.green else palette.paper)
                                    .border(2.5.dp, palette.line),
                                contentAlignment = Alignment.Center
                            ) {
                                if (rememberMe) {
                                    Icon(Icons.Default.Check, contentDescription = null, tint = Color(0xFF111111), modifier = Modifier.size(15.dp))
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "مرا به خاطر بسپار",
                                color = palette.ink,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }

                        Box(
                            modifier = Modifier
                                .background(palette.yellow)
                                .border(2.dp, palette.line)
                                .clickable { onForgotClick() }
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "فراموشی رمز؟",
                                color = Color(0xFF111111),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }
                }

                if (!authMsg.isNullOrBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.red)
                            .border(2.5.dp, palette.line)
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = authMsg,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))

                // دکمه اصلی ورود / ثبت‌نام به سبک Neo-Brutalism
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .neoSurface(
                            bg = if (isRegisterMode) palette.green else palette.cobalt,
                            line = palette.line,
                            shadow = palette.shadow,
                            shadowOffset = 4.dp,
                            borderWidth = 2.5.dp
                        )
                        .clickable(enabled = !authLoading) { onSubmit() },
                    contentAlignment = Alignment.Center
                ) {
                    if (authLoading) {
                        CircularProgressIndicator(
                            color = if (isRegisterMode) Color(0xFF111111) else Color.White,
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp
                        )
                    } else {
                        Text(
                            text = if (isRegisterMode) "✓ ساخت حساب کاربری" else "▶ ورود به KuroStream",
                            color = if (isRegisterMode) Color(0xFF111111) else Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Box(
                modifier = Modifier
                    .neoSurface(palette.paper, palette.line, palette.shadow, shadowOffset = 3.dp, borderWidth = 2.5.dp)
                    .clickable(enabled = !authLoading) { onToggleMode() }
                    .padding(horizontal = 16.dp, vertical = 9.dp)
            ) {
                Text(
                    text = if (isRegisterMode) "قبلاً حساب دارید؟ وارد شوید ←" else "حساب کاربری ندارید؟ ثبت‌نام کنید ←",
                    color = palette.ink,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Black
                )
            }
        }
    }
}

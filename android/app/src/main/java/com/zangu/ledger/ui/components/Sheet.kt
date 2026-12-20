package com.zangu.ledger.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zangu.ledger.ui.theme.Palette

/** 统一底部弹层：大圆角、清晰标题、固定主按钮、完整展开。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BottomSheet(
    title: String,
    confirmText: String = "保存",
    confirmEnabled: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        modifier = Modifier.statusBarsPadding(),
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Palette.Card,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 10.dp)
                    .width(38.dp)
                    .height(4.dp)
                    .background(Palette.Line2, RoundedCornerShape(2.dp))
            )
        }
    ) {
        Column(
            Modifier
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 20.dp)
        ) {
            Text(title, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
            Spacer(Modifier.height(16.dp))
            content()
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = onConfirm,
                enabled = confirmEnabled,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Palette.Primary,
                    contentColor = Color.White,
                    disabledContainerColor = Palette.Line,
                    disabledContentColor = Palette.Sub
                ),
                shape = RoundedCornerShape(14.dp)
            ) { Text(confirmText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

/** 表单字段：标签 + 输入框；格式示例只放 placeholder，不加解释小字。 */
@Composable
fun Field(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    numeric: Boolean = false,
    placeholder: String? = null,
    enabled: Boolean = true
) {
    Column(Modifier.padding(bottom = 13.dp)) {
        Text(label, fontSize = 12.sp, color = Palette.Ink2, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(7.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            enabled = enabled,
            placeholder = placeholder?.let { { Text(it, fontSize = 14.sp, color = Palette.Sub) } },
            textStyle = LocalTextStyle.current.copy(fontSize = 15.sp, color = Palette.Ink),
            keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Palette.Primary,
                unfocusedBorderColor = Palette.Line,
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Palette.Panel.copy(alpha = 0.55f),
                disabledContainerColor = Palette.Panel
            )
        )
    }
}

/** 可滚动内容包装（弹层里字段多时用）。 */
@Composable
fun SheetScroll(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 420.dp)
            .verticalScroll(rememberScrollState()),
        content = content
    )
}

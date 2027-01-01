package com.virtus.macroblue.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.virtus.macroblue.Hub

/** Yazılan metni anında gönderen alan: silinen karakter kadar geri silme, eklenen kadar yazma yapar. */
@Composable
fun LiveTypeField(hub: Hub, modifier: Modifier = Modifier, autoFocus: Boolean = false) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    OutlinedTextField(
        value = text,
        onValueChange = { new ->
            val p = text.commonPrefixWith(new).length
            val del = text.length - p
            if (del > 0) hub.typer.backspace(del)
            if (new.length > p) hub.typer.type(new.substring(p))
            text = new
        },
        label = { Text("Yazdığınız anında gönderilir") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { hub.typer.key(0x28, fromText = true); text = "" }),
        modifier = modifier.fillMaxWidth().focusRequester(focus),
    )
    if (autoFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** Kumanda ve touchpad'den sekme değiştirmeden hızlı yazma. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickTypeSheet(hub: Hub, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding().imePadding()) {
            Text("Hızlı yazma", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            LiveTypeField(hub, autoFocus = true)
            Spacer(Modifier.height(16.dp))
        }
    }
}

package com.ogomez92.vibessh.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ogomez92.vibessh.data.model.KnownHost
import com.ogomez92.vibessh.ui.common.ConfirmDialog
import com.ogomez92.vibessh.ui.common.EmptyState
import com.ogomez92.vibessh.ui.common.ScreenTitle
import com.ogomez92.vibessh.ui.common.appViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KnownHostsScreen(onBack: () -> Unit) {
    val vm = appViewModel { KnownHostsViewModel(it) }
    val hosts by vm.hosts.collectAsStateWithLifecycle()
    var pending by remember { mutableStateOf<KnownHost?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { ScreenTitle("Known hosts") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        val list = hosts ?: return@Scaffold
        if (list.isEmpty()) {
            EmptyState("No known hosts", "Servers appear here after you trust their key on first connection.", Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(Modifier.padding(padding)) {
            items(list.sortedBy { it.host }, key = { it.id }) { host ->
                val target = if (host.port == 22) host.host else "${host.host}:${host.port}"
                ListItem(
                    headlineContent = { Text(target) },
                    supportingContent = {
                        Text("${host.keyType} ${host.fingerprint}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    },
                    trailingContent = {
                        IconButton(onClick = { pending = host }) { Icon(Icons.Filled.Delete, contentDescription = "Forget $target") }
                    },
                )
                HorizontalDivider()
            }
        }
    }

    pending?.let { host ->
        ConfirmDialog(
            title = "Forget ${host.host}?",
            message = "You will be asked to confirm its fingerprint again on the next connection.",
            confirmLabel = "Forget",
            onConfirm = { vm.forget(host) },
            onDismiss = { pending = null },
        )
    }
}

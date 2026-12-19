package com.nexora.forge.ui.screens.preview

import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.nexora.forge.ForgeApp
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreviewScreen(
    app: ForgeApp,
    projectId: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var html by remember { mutableStateOf("") }
    var logs by remember { mutableStateOf("") }
    var projectDir by remember { mutableStateOf<File?>(null) }

    LaunchedEffect(projectId) {
        val project = app.projectRepository.getProject(projectId)
        if (project != null) {
            val dir = app.projectRepository.projectDir(project)
            projectDir = dir
            val index = File(dir, "index.html")
            html = if (index.exists()) index.readText() else "<html><body><p>No index.html yet.</p></body></html>"
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Preview") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        val dir = projectDir ?: return@IconButton
                        val index = File(dir, "index.html")
                        html = if (index.exists()) index.readText() else html
                        logs = ""
                    }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
                    }
                }
            )
        }
    ) { padding ->
        PreviewPanel(
            html = html,
            logs = logs,
            onRefresh = {
                val dir = projectDir ?: return@PreviewPanel
                val index = File(dir, "index.html")
                html = if (index.exists()) index.readText() else html
                logs = ""
            },
            onConsoleMessage = { logs = (logs + "\n" + it).takeLast(8000).trim() },
            modifier = Modifier.padding(padding).fillMaxSize(),
            baseDir = projectDir
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PreviewPanel(
    html: String,
    logs: String,
    onRefresh: () -> Unit,
    onConsoleMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    baseDir: File? = null
) {
    val context = LocalContext.current
    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            webViewClient = WebViewClient()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView.stopLoading()
            webView.destroy()
        }
    }

    LaunchedEffect(html) {
        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                if (consoleMessage != null) {
                    val line = "[${consoleMessage.messageLevel()}] ${consoleMessage.message()} (${consoleMessage.sourceId()}:${consoleMessage.lineNumber()})"
                    onConsoleMessage(line)
                }
                return true
            }
        }
        val baseUrl = if (baseDir != null) "file://${baseDir.absolutePath}/" else "file:///android_asset/"
        webView.loadDataWithBaseURL(baseUrl, html.ifBlank { "<html><body><p>No preview yet.</p></body></html>" }, "text/html", "utf-8", null)
    }

    Column(modifier = modifier.fillMaxSize().padding(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text("Preview", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = onRefresh) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh preview")
            }
        }
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {
            AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text("Console", style = MaterialTheme.typography.labelLarge)
        Spacer(modifier = Modifier.height(4.dp))
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth().height(140.dp)
        ) {
            val scroll = rememberScrollState()
            LaunchedEffect(logs) { scroll.animateScrollTo(scroll.maxValue) }
            Text(
                text = logs.ifBlank { "No console output yet." },
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.padding(12.dp).verticalScroll(scroll)
            )
        }
    }
}

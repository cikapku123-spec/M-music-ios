package com.mmusic.ui

import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mmusic.R
import com.mmusic.ui.components.HdAsyncImage

/** One message from the app team, stored in the Firestore `inbox` collection. */
data class InboxMessage(
    val id: String,
    val text: String,
    val imageBase64: String? = null,
    val timestamp: Long = 0L,
)

/**
 * Mail-style inbox opened from the envelope icon on Beranda. The list, the
 * message detail and the compose screen share one back stack managed here.
 */
@Composable
fun InboxScreen(viewModel: AppViewModel, onClose: () -> Unit) {
    var openedId by remember { mutableStateOf<String?>(null) }
    var composing by remember { mutableStateOf(false) }
    val opened = openedId?.let { id -> viewModel.inboxMessages.firstOrNull { it.id == id } }

    BackHandler {
        when {
            composing -> composing = false
            opened != null -> openedId = null
            else -> onClose()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        when {
            composing -> InboxComposeScreen(
                viewModel = viewModel,
                onBack = { composing = false },
                onSent = { composing = false },
            )

            opened != null -> InboxDetailScreen(
                message = opened,
                onBack = { openedId = null },
                onMarkRead = { viewModel.markInboxRead(it) },
            )

            else -> InboxListScreen(
                viewModel = viewModel,
                onClose = onClose,
                onOpen = { openedId = it.id },
                onCompose = { composing = true },
            )
        }
    }
}

@Composable
private fun InboxListScreen(
    viewModel: AppViewModel,
    onClose: () -> Unit,
    onOpen: (InboxMessage) -> Unit,
    onCompose: () -> Unit,
) {
    var pendingDelete by remember { mutableStateOf<InboxMessage?>(null) }

    Column(Modifier.fillMaxSize()) {
        InboxTopBar(
            title = "Inbox",
            onBack = onClose,
            action = if (viewModel.inboxIsAdmin) {
                {
                    IconButton(onClick = onCompose) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Tulis pesan",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                null
            },
        )

        val messages = viewModel.inboxMessages
        when {
            viewModel.inboxLoading && messages.isEmpty() -> InboxEmptyState(
                icon = Icons.Rounded.MailOutline,
                title = "Memuat inbox",
                subtitle = null,
                loading = true,
            )

            viewModel.inboxError != null && messages.isEmpty() -> InboxEmptyState(
                icon = Icons.Rounded.MailOutline,
                title = "Inbox tidak bisa dimuat",
                subtitle = "Periksa koneksi internet lalu buka lagi.",
            )

            messages.isEmpty() -> InboxEmptyState(
                icon = Icons.Rounded.MailOutline,
                title = "Belum ada pengumuman",
                subtitle = "Pengumuman dari tim M-Music akan muncul di sini.",
            )

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(messages, key = { it.id }) { message ->
                    InboxCard(
                        message = message,
                        unread = !viewModel.isInboxRead(message.id),
                        onClick = { onOpen(message) },
                        onLongPress = { pendingDelete = message },
                    )
                }
            }
        }
    }

    pendingDelete?.let { message ->
        val global = viewModel.inboxIsAdmin
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(if (global) "Hapus pengumuman?" else "Hapus dari inbox?") },
            text = {
                Text(
                    if (global) {
                        "Pengumuman ini akan dihapus untuk semua pengguna."
                    } else {
                        "Pengumuman ini akan disembunyikan dari inbox akunmu. " +
                            "Tidak memengaruhi pengguna lain."
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        if (global) {
                            viewModel.deleteInboxMessage(message.id)
                        } else {
                            viewModel.dismissInboxMessage(message.id)
                        }
                    },
                ) { Text("Hapus") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Batal") }
            },
        )
    }
}

@Composable
private fun InboxDetailScreen(
    message: InboxMessage,
    onBack: () -> Unit,
    onMarkRead: (String) -> Unit,
) {
    LaunchedEffect(message.id) { onMarkRead(message.id) }

    Column(Modifier.fillMaxSize()) {
        InboxTopBar(title = "Pengumuman", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                InboxAvatar(size = 48)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "M-Music",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = inboxTime(message.timestamp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            if (message.text.isNotBlank()) {
                Text(
                    text = message.titleText(),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val body = message.bodyText()
                if (body.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(18.dp))
            }
            message.imageBase64?.let { raw ->
                InboxBase64Image(raw)
                Spacer(Modifier.height(18.dp))
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun InboxComposeScreen(
    viewModel: AppViewModel,
    onBack: () -> Unit,
    onSent: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) pickedUri = uri
    }
    LaunchedEffect(Unit) { viewModel.clearInboxSendResult() }

    Column(Modifier.fillMaxSize()) {
        InboxTopBar(title = "Tulis pesan", onBack = onBack)
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp),
                placeholder = { Text("Tulis pesan...") },
                shape = RoundedCornerShape(18.dp),
            )
            Text(
                text = "Baris pertama tampil sebagai judul, baris berikutnya sebagai ringkasan.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (pickedUri != null) {
                Box {
                    HdAsyncImage(
                        model = pickedUri,
                        contentDescription = "Pratinjau gambar",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                            .clip(RoundedCornerShape(16.dp)),
                    )
                    IconButton(
                        onClick = { pickedUri = null },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f)),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Hapus gambar",
                            tint = Color.White,
                        )
                    }
                }
            } else {
                OutlinedButton(
                    onClick = {
                        picker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Rounded.Photo, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Pilih gambar")
                }
            }
            viewModel.inboxSendResult?.let { result ->
                val success = result.contains("terkirim", ignoreCase = true)
                Text(
                    text = result,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (success) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error,
                )
            }
        }
        Button(
            onClick = { viewModel.sendInboxMessage(text, pickedUri) { onSent() } },
            enabled = !viewModel.inboxSending && (text.isNotBlank() || pickedUri != null),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .height(52.dp),
        ) {
            if (viewModel.inboxSending) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            } else {
                Icon(Icons.Rounded.Send, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Kirim")
            }
        }
    }
}

@Composable
private fun InboxTopBar(
    title: String,
    onBack: () -> Unit,
    action: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // The inbox draws over the whole app (outside the scaffold that
            // applies status-bar insets), so reserve the status bar here or the
            // title and compose action end up under the system icons.
            .statusBarsPadding()
            .padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.Rounded.ArrowBack,
                contentDescription = "Kembali",
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        action?.invoke()
    }
}

@Composable
private fun InboxCard(
    message: InboxMessage,
    unread: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    val subject = message.titleText()
    val snippet = message.snippetText()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 76.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (unread) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongPress)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InboxAvatar(size = 44)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = subject,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = snippet,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = inboxTime(message.timestamp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            if (unread) {
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}

@Composable
private fun InboxAvatar(size: Int) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(Color.Black)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        // ic_launcher(_round) is an <adaptive-icon> XML on API 26+ and Compose's
        // painterResource cannot render it (it throws). The foreground PNG is
        // the same artwork and is a normal bitmap, so it is safe everywhere.
        // The launcher background color is black (see colors.xml).
        Image(
            painter = painterResource(R.mipmap.ic_launcher_foreground),
            contentDescription = "M-Music",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape),
        )
    }
}

@Composable
private fun InboxBase64Image(raw: String) {
    val bitmap = remember(raw) {
        runCatching {
            val bytes = Base64.decode(raw, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Gambar pesan",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                // Announcement images are full width but capped so a tall
                // screenshot cannot push the rest of the message off screen.
                .heightIn(max = 360.dp)
                .clip(RoundedCornerShape(20.dp)),
        )
    }
}

@Composable
private fun InboxEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    loading: Boolean = false,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        if (subtitle != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** First non-blank line of a message, used as the announcement title. */
private fun InboxMessage.titleText(): String {
    val first = text.lines().map { it.trim() }.firstOrNull { it.isNotBlank() }
    return first ?: if (imageBase64 != null) "Gambar terlampir" else "Pengumuman"
}

/** Everything after the title line, keeping the author's line breaks. */
private fun InboxMessage.bodyText(): String {
    val lines = text.lines()
    val firstIndex = lines.indexOfFirst { it.isNotBlank() }
    if (firstIndex < 0) return ""
    return lines.drop(firstIndex + 1).joinToString("\n").trim()
}

/** One-line preview shown under the title in the list. */
private fun InboxMessage.snippetText(): String {
    val snippet = bodyText().replace("\n", " ").trim()
    if (snippet.isNotBlank()) return snippet
    return if (imageBase64 != null) "Ketuk untuk melihat gambar" else ""
}

private fun inboxTime(timestamp: Long): String {
    if (timestamp <= 0L) return ""
    val diff = System.currentTimeMillis() - timestamp
    return when {
        diff < 60_000L -> "Baru saja"
        diff < 3_600_000L -> "${diff / 60_000L} mnt"
        diff < 86_400_000L -> "${diff / 3_600_000L} jam"
        diff < 7 * 86_400_000L -> "${diff / 86_400_000L} hari"
        else -> java.text.SimpleDateFormat("d MMM", java.util.Locale("id", "ID"))
            .format(java.util.Date(timestamp))
    }
}

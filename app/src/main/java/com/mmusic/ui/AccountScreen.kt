package com.mmusic.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SpatialAudio
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.mmusic.BuildConfig
import com.mmusic.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.mmusic.playback.AudioPresets
import com.mmusic.ui.components.HdAsyncImage

private enum class AccountSection(val title: String) {
    PROFIL("Profil"),
    TAMPILAN("Tampilan"),
    UMUM("Umum"),
    PEMUTARAN("Pemutaran"),
    LIRIK("Lyrics"),
    TENTANG("Tentang"),
}

/**
 * Akun tab: profile header (banner + photo, both changeable, name fields),
 * then the settings categories as iOS-style grouped inset cards (colored
 * icon tile + label + value + chevron), each opening its own page.
 */
@Composable
fun AccountScreen(
    viewModel: AppViewModel,
    bottomContentPadding: Dp = 0.dp,
    onOpenPlaylistTab: () -> Unit = {},
) {
    var section by remember { mutableStateOf<AccountSection?>(null) }
    BackHandler(enabled = section != null) { section = null }

    // Slide open/close between the account list and a settings section:
    // forward slides in from the right, back slides out to the right.
    AnimatedContent(
        targetState = section,
        transitionSpec = {
            if (targetState != null) {
                (slideInHorizontally(tween(320)) { it } + fadeIn(tween(240))) togetherWith
                    (slideOutHorizontally(tween(320)) { -it / 4 } + fadeOut(tween(220)))
            } else {
                (slideInHorizontally(tween(320)) { -it / 4 } + fadeIn(tween(240))) togetherWith
                    (slideOutHorizontally(tween(320)) { it } + fadeOut(tween(220)))
            }
        },
        label = "accountSectionSlide",
    ) { sectionPage ->
    if (sectionPage != null) {
        AccountSectionPage(
            viewModel = viewModel,
            section = sectionPage,
            bottomContentPadding = bottomContentPadding,
            onBack = { section = null },
            onOpenPlaylistTab = onOpenPlaylistTab,
        )
    } else {

    // Display-only profile header; editing lives in the Profil category.
    val profile = viewModel.profile

    val iosPalette = iosSettingsPalette()
    val settingsGroups = listOf(
        "Akun" to listOf(AccountSection.PROFIL),
        "Pengaturan" to listOf(
            AccountSection.TAMPILAN,
            AccountSection.UMUM,
            AccountSection.PEMUTARAN,
            AccountSection.LIRIK,
        ),
        "Lainnya" to listOf(AccountSection.TENTANG),
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(iosPalette.background),
    ) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomContentPadding),
    ) {
        item(key = "profile-header") {
            Column(Modifier.clickable { section = AccountSection.PROFIL }) {
                // Banner (top) with the avatar overlapping its bottom edge.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(212.dp),
                ) {
                    val hasBanner = profile.bannerUri.isNotBlank()
                    ProfileBannerImage(
                        bannerUri = profile.bannerUri,
                        scale = profile.bannerScale,
                        offsetX = profile.bannerOffsetX,
                        offsetY = profile.bannerOffsetY,
                        cornerRadius = if (hasBanner) 20.dp else 0.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (hasBanner) 140.dp else 168.dp),
                    )
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 16.dp)
                            .size(96.dp),
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .border(3.dp, MaterialTheme.colorScheme.background, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (profile.photoUri.isNotBlank()) {
                                HdAsyncImage(
                                    model = Uri.parse(profile.photoUri),
                                    contentDescription = "Foto profil",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(40.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = profile.displayName.ifBlank { "Pengguna M-Music" },
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 16.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "@" + profile.username,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                viewModel.authUser?.email?.takeIf { it.isNotBlank() }?.let { email ->
                    Text(
                        text = email,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                Text(
                    text = "Ketuk untuk mengubah profil",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, top = 6.dp),
                )
            }
        }

        settingsGroups.forEach { (header, grouped) ->
            item(key = "settings-group-$header") {
                IosSettingsGroup(header = header) {
                    grouped.forEachIndexed { index, target ->
                        if (index > 0) IosRowDivider()
                        IosSettingsRow(
                            icon = target.icon,
                            iconColor = target.iconColor,
                            title = target.title,
                            subtitle = target.subtitle(viewModel),
                            onClick = { section = target },
                        )
                    }
                }
            }
        }
    }
    }
    }
    }
}

// ---------------------------------------------------------------------------
// iOS-style settings building blocks: grouped inset cards, colored icon
// tiles and thin inset separators.
// ---------------------------------------------------------------------------

private data class IosSettingsPalette(
    val background: Color,
    val card: Color,
    val label: Color,
    val secondaryLabel: Color,
    val separator: Color,
    val chevron: Color,
    val searchField: Color,
    val isDark: Boolean,
)

/** Follows the applied app theme (dark/light) rather than a hard-coded mode. */
@Composable
private fun iosSettingsPalette(): IosSettingsPalette {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (dark) {
        IosSettingsPalette(
            background = Color(0xFF000000),
            card = Color(0xFF1C1C1E),
            label = Color.White,
            secondaryLabel = Color(0xFF8E8E93),
            separator = Color(0xFF38383A),
            chevron = Color(0xFF636366),
            searchField = Color(0xFF2C2C2E),
            isDark = true,
        )
    } else {
        IosSettingsPalette(
            background = Color(0xFFF2F2F7),
            card = Color.White,
            label = Color.Black,
            secondaryLabel = Color(0xFF6D6D72),
            separator = Color(0xFFD8D8DC),
            chevron = Color(0xFFC5C5C7),
            searchField = Color(0xFFE9E9EE),
            isDark = false,
        )
    }
}

private val AccountSection.icon: ImageVector
    get() = when (this) {
        AccountSection.PROFIL -> Icons.Rounded.Person
        AccountSection.TAMPILAN -> Icons.Rounded.Palette
        AccountSection.UMUM -> Icons.Rounded.Settings
        AccountSection.PEMUTARAN -> Icons.Rounded.PlayArrow
        AccountSection.LIRIK -> Icons.Rounded.MusicNote
        AccountSection.TENTANG -> Icons.Rounded.Info
    }

private val AccountSection.iconColor: Color
    get() = when (this) {
        AccountSection.PROFIL -> Color(0xFFFF6B9D)
        AccountSection.TAMPILAN -> Color(0xFF8E6BFF)
        AccountSection.UMUM -> Color(0xFF5B8DEF)
        AccountSection.PEMUTARAN -> Color(0xFF3FB97F)
        AccountSection.LIRIK -> Color(0xFFFF7A59)
        AccountSection.TENTANG -> Color(0xFF9AA0B5)
    }

@Composable
private fun AccountSection.subtitle(viewModel: AppViewModel): String = when (this) {
    AccountSection.PROFIL -> "@${viewModel.profile.username}" +
        if (viewModel.profile.displayName.isNotBlank()) " · ${viewModel.profile.displayName}" else ""
    AccountSection.TAMPILAN ->
        "${viewModel.settings.themeMode} · ${themeColorName(viewModel.settings.themeColor)}"
    AccountSection.UMUM -> viewModel.settings.language
    AccountSection.PEMUTARAN -> "Audio ${viewModel.settings.audioQuality}" +
        if (viewModel.settings.lossless) " · Lossless" else ""
    AccountSection.LIRIK -> viewModel.settings.lyricsStyle
    AccountSection.TENTANG -> "M-Music ${BuildConfig.VERSION_NAME}"
}

/** Grouped inset card with an optional small header above it. */
@Composable
private fun IosSettingsGroup(
    header: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = iosSettingsPalette()
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        header?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelMedium,
                color = palette.secondaryLabel,
                modifier = Modifier.padding(start = 16.dp, bottom = 6.dp),
            )
        }
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = palette.card,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(content = content)
        }
    }
}

/** One row: 28dp colored icon tile, label (+ value), grey chevron. */
@Composable
private fun IosSettingsRow(
    icon: ImageVector,
    iconColor: Color,
    title: String,
    subtitle: String? = null,
    showChevron: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val palette = iosSettingsPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 44.dp)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(iconColor),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(17.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(
            Modifier
                .weight(1f)
                .padding(vertical = 4.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = palette.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showChevron) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = palette.chevron,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** 1dp separator inset to align with the row labels (after the icon tile). */
@Composable
private fun IosRowDivider(startInset: Dp = 56.dp) {
    val palette = iosSettingsPalette()
    HorizontalDivider(
        modifier = Modifier.padding(start = startInset),
        thickness = 1.dp,
        color = palette.separator,
    )
}

@Composable
private fun themeColorName(argb: Long): String =
    if (argb == 0L) "Ungu" else THEME_COLORS.firstOrNull { it.second == argb }?.first ?: "Kustom"

@Composable
private fun AccountSectionPage(
    viewModel: AppViewModel,
    section: AccountSection,
    bottomContentPadding: Dp,
    onBack: () -> Unit,
    onOpenPlaylistTab: () -> Unit,
) {
    val palette = iosSettingsPalette()
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
        contentPadding = PaddingValues(top = 4.dp, bottom = bottomContentPadding),
    ) {
        item(key = "header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Kembali")
                }
                Text(
                    text = section.title,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        when (section) {
            AccountSection.PROFIL -> item(key = "profil") {
                ProfileEditSettings(viewModel)
            }
            AccountSection.TAMPILAN -> item(key = "tampilan") {
                TampilanSettings(viewModel)
            }
            AccountSection.UMUM -> item(key = "umum") {
                UmumSettings(viewModel, onBackToAbout = { })
            }
            AccountSection.PEMUTARAN -> item(key = "pemutaran") {
                PemutaranSettings(viewModel, onOpenPlaylistTab)
            }
            AccountSection.LIRIK -> item(key = "lirik") {
                LyricsSettings(viewModel)
            }
            AccountSection.TENTANG -> item(key = "tentang") {
                TentangSettings(viewModel)
            }
        }
    }
}

@Composable
private fun SectionCard(content: @Composable () -> Unit) {
    val palette = iosSettingsPalette()
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = palette.card,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(vertical = 4.dp)) { content() }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
            )
            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ChoiceGroup(
    title: String,
    options: List<String>,
    descriptions: Map<String, String> = emptyMap(),
    selected: String,
    onSelect: (String) -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        options.forEach { option ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(option) }
                    .padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = option,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    descriptions[option]?.let { desc ->
                        Text(
                            text = desc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                RadioButton(selected = selected == option, onClick = { onSelect(option) })
            }
        }
    }
}

@Composable
private fun ColorSwatches(
    title: String,
    options: List<Pair<String, Long>>,
    selected: Long,
    onSelect: (Long) -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            options.forEach { (name, argb) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(if (argb == 0L) Color(0xFF9AA0B5) else Color(argb.toInt()))
                            .border(
                                width = if (selected == argb) 3.dp else 0.dp,
                                color = MaterialTheme.colorScheme.onSurface,
                                shape = CircleShape,
                            )
                            .clickable { onSelect(argb) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected == argb) {
                            Icon(
                                Icons.Rounded.Check, contentDescription = name,
                                tint = Color.White, modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = name,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Profil category: banner/photo pickers plus the editable name fields. */
@Composable
private fun ProfileEditSettings(viewModel: AppViewModel) {
    val context = LocalContext.current
    val profile = viewModel.profile
    var accountName by remember(profile.accountName) { mutableStateOf(profile.accountName) }
    var displayName by remember(profile.displayName) { mutableStateOf(profile.displayName) }
    var username by remember(profile.username) { mutableStateOf(profile.username) }
    var savedMessage by remember { mutableStateOf<String?>(null) }
    // Recovery phone editor (dialog). Stored only, never used to send SMS.
    var phoneDialog by remember { mutableStateOf(false) }
    var phoneInput by remember { mutableStateOf("") }
    var phoneError by remember { mutableStateOf<String?>(null) }
    // Banner being cropped in the adjustment dialog; null when it is closed.
    var bannerDialogUri by remember { mutableStateOf<Uri?>(null) }
    var bannerFromPicker by remember { mutableStateOf(false) }

    val photoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            // Copy into this account's own photo file + cloud sync, so the
            // picture is still there after logging in on another device.
            viewModel.saveProfilePhoto(uri)
        }
    }
    val bannerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            // Pick first, then let the user choose the visible part.
            bannerDialogUri = uri
            bannerFromPicker = true
        }
    }

    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .height(212.dp),
        ) {
            val hasBanner = profile.bannerUri.isNotBlank()
            ProfileBannerImage(
                bannerUri = profile.bannerUri,
                scale = profile.bannerScale,
                offsetX = profile.bannerOffsetX,
                offsetY = profile.bannerOffsetY,
                cornerRadius = if (hasBanner) 20.dp else 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (hasBanner) 140.dp else 168.dp),
            )
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (profile.bannerUri.isNotBlank()) {
                    IconButton(
                        onClick = {
                            bannerDialogUri = Uri.parse(profile.bannerUri)
                            bannerFromPicker = false
                        },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f)),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Sesuaikan banner",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                IconButton(
                    onClick = { bannerLauncher.launch(arrayOf("image/*")) },
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f)),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = "Ganti banner",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp)
                    .size(96.dp),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(3.dp, MaterialTheme.colorScheme.background, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (profile.photoUri.isNotBlank()) {
                        HdAsyncImage(
                            model = Uri.parse(profile.photoUri),
                            contentDescription = "Foto profil",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                }
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable { photoLauncher.launch(arrayOf("image/*")) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = "Ganti foto profil",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = accountName,
                onValueChange = { accountName = it },
                label = { Text("Nama akun") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
            )
            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text("Nama pengguna") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
            )
            OutlinedTextField(
                value = username,
                onValueChange = { username = it.removePrefix("@") },
                label = { Text("Username") },
                prefix = { Text("@") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
            )
            Button(
                onClick = {
                    val cleanUsername = username.trim().lowercase()
                        .replace(Regex("[^a-z0-9_]"), "_")
                    username = cleanUsername
                    viewModel.saveProfile(
                        profile.copy(
                            accountName = accountName.trim(),
                            displayName = displayName.trim(),
                            username = cleanUsername,
                        )
                    )
                    savedMessage = "Profil tersimpan."
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Simpan profil")
            }
            savedMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(4.dp))
            // Recovery phone: editable row, masked when set.
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        phoneInput = profile.recoveryPhone
                        phoneError = null
                        phoneDialog = true
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Phone,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Nomor HP (untuk pemulihan)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = profile.recoveryPhone.takeIf { it.isNotBlank() }
                                ?.let { maskPhone(it) } ?: "Belum diatur",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Ubah nomor HP",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(
                text = "Hanya untuk pemulihan akun. Tidak ada SMS atau verifikasi yang dikirim.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = viewModel::logout,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Keluar dari akun")
            }
        }
    }

    val dialogUri = bannerDialogUri
    if (dialogUri != null) {
        BannerAdjustDialog(
            imageUri = dialogUri,
            initialScale = if (bannerFromPicker) 1f else profile.bannerScale,
            initialOffsetX = if (bannerFromPicker) 0.5f else profile.bannerOffsetX,
            initialOffsetY = if (bannerFromPicker) 0.5f else profile.bannerOffsetY,
            onSave = { scale, offsetX, offsetY ->
                if (bannerFromPicker) {
                    // Copy into this account's banner file + cloud sync.
                    viewModel.saveProfileBanner(dialogUri, scale, offsetX, offsetY)
                } else {
                    viewModel.saveProfile(
                        profile.copy(
                            bannerScale = scale,
                            bannerOffsetX = offsetX,
                            bannerOffsetY = offsetY,
                        )
                    )
                }
                bannerDialogUri = null
            },
            onDismiss = { bannerDialogUri = null },
        )
    }

    if (phoneDialog) {
        AlertDialog(
            onDismissRequest = { phoneDialog = false },
            title = { Text("Nomor HP untuk pemulihan") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = phoneInput,
                        onValueChange = {
                            phoneInput = it
                            phoneError = null
                        },
                        label = { Text("Nomor HP") },
                        placeholder = { Text("+62 812 3456 7890") },
                        singleLine = true,
                        isError = phoneError != null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    )
                    phoneError?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Text(
                        text = "Hanya disimpan untuk pemulihan akun. Tidak ada SMS " +
                            "atau verifikasi yang dikirim.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val normalized = normalizePhone(phoneInput)
                        if (normalized == null) {
                            phoneError = "Nomor tidak valid. Pakai 8-15 digit, boleh diawali +."
                        } else {
                            viewModel.saveProfile(profile.copy(recoveryPhone = normalized))
                            phoneDialog = false
                        }
                    },
                ) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { phoneDialog = false }) { Text("Batal") }
            },
        )
    }
}

/** Keeps an optional leading "+", then 8-15 digits; strips spaces/dashes/dots. */
private fun normalizePhone(raw: String): String? {
    val compact = raw.trim().replace(Regex("[\\s\\-().]"), "")
    return compact.takeIf { Regex("^\\+?\\d{8,15}$").matches(it) }
}

/** Masks the middle of a phone number: +62 8•••• •• 7890. */
private fun maskPhone(phone: String): String {
    val trimmed = phone.trim()
    val hasPlus = trimmed.startsWith("+")
    val digits = trimmed.filter { it.isDigit() }
    if (digits.length < 8) return trimmed
    val country = digits.take(2)
    val first = digits[2]
    val tail = digits.takeLast(4)
    val maskedCount = (digits.length - 2 - 1 - 4).coerceAtLeast(1)
    val masked = "•".repeat(maskedCount).chunked(4).joinToString(" ")
    return buildString {
        if (hasPlus) append('+')
        append(country)
        append(' ')
        append(first)
        append(masked)
        append(' ')
        append(tail)
    }
}

@Composable
private fun TampilanSettings(viewModel: AppViewModel) {
    val s = viewModel.settings
    Column {
        SectionCard {
            ChoiceGroup(
                title = "Mode terang / gelap",
                options = listOf("Sistem", "Terang", "Gelap"),
                descriptions = mapOf(
                    "Sistem" to "Mengikuti pengaturan HP",
                    "Terang" to "Light mode",
                    "Gelap" to "Dark mode",
                ),
                selected = s.themeMode,
                onSelect = { value -> viewModel.updateSettings { it.copy(themeMode = value) } },
            )
        }
        SectionCard {
            ColorSwatches(
                title = "Warna tema aplikasi",
                options = THEME_COLORS,
                selected = s.themeColor.takeIf { it != 0L } ?: THEME_COLORS[0].second,
                onSelect = { value -> viewModel.updateSettings { it.copy(themeColor = value) } },
            )
        }
        SectionCard {
            ChoiceGroup(
                title = "Font aplikasi",
                options = com.mmusic.ui.theme.APP_FONT_NAMES,
                descriptions = mapOf(
                    "Default" to "Font bawaan aplikasi",
                    "Caveat" to "Tulisan tangan",
                    "JetBrains Mono" to "Monospace",
                ),
                selected = s.appFont,
                onSelect = { value -> viewModel.updateSettings { it.copy(appFont = value) } },
            )
        }
        SectionCard {
            ChoiceGroup(
                title = "Sumber lirik",
                options = listOf("Otomatis", "BetterLyrics", "Unison", "Limusic", "SimpMusic", "LRCLIB"),
                descriptions = mapOf("Otomatis" to "Mencoba semua sumber, yang punya timing kata didahulukan"),
                selected = s.lyricsSource,
                onSelect = { value -> viewModel.updateSettings { it.copy(lyricsSource = value) } },
            )
        }
        SectionCard {
            ChoiceGroup(
                title = "Tampilan lock screen",
                options = listOf("Lengkap", "Minimal", "Lirik Besar"),
                descriptions = mapOf(
                    "Lengkap" to "Jam, lirik, dan kartu lagu",
                    "Minimal" to "Hanya jam dan kartu lagu",
                    "Lirik Besar" to "Lirik ditampilkan besar di tengah",
                ),
                selected = s.lockScreenStyle,
                onSelect = { value -> viewModel.updateSettings { it.copy(lockScreenStyle = value) } },
            )
            SwitchRow(
                title = "Lirik di lock screen",
                checked = s.showLyricsOnLock,
                onCheckedChange = { viewModel.updateSettings { c -> c.copy(showLyricsOnLock = it) } },
            )
        }
        SectionCard {
            ChoiceGroup(
                title = "Tampilan aplikasi",
                options = listOf("Standar", "Kompak", "Nyaman"),
                descriptions = mapOf(
                    "Kompak" to "Teks sedikit lebih kecil",
                    "Nyaman" to "Teks sedikit lebih besar",
                ),
                selected = s.appAppearance,
                onSelect = { value -> viewModel.updateSettings { it.copy(appAppearance = value) } },
            )
            SwitchRow(
                title = "Poster",
                subtitle = "Tampilkan cover sebagai poster di layar pemutar",
                checked = s.posterCreate,
                onCheckedChange = { viewModel.updateSettings { c -> c.copy(posterCreate = it) } },
            )
        }
        SectionCard {
            SwitchRow(
                title = "Progress di miniplayer",
                subtitle = "Garis kemajuan lagu di miniplayer",
                checked = s.miniPlayerProgress,
                onCheckedChange = { viewModel.updateSettings { c -> c.copy(miniPlayerProgress = it) } },
            )
            SwitchRow(
                title = "Tombol berikutnya di miniplayer",
                checked = s.miniPlayerNextButton,
                onCheckedChange = { viewModel.updateSettings { c -> c.copy(miniPlayerNextButton = it) } },
            )
            SwitchRow(
                title = "Artis di miniplayer",
                subtitle = "Tampilkan nama artis di bawah judul lagu",
                checked = s.miniPlayerArtist,
                onCheckedChange = { viewModel.updateSettings { c -> c.copy(miniPlayerArtist = it) } },
            )
            SwitchRow(
                title = "Navbar sembunyi otomatis",
                subtitle = "Navigasi bawah mengecil saat kamu scroll ke bawah",
                checked = s.navBarAutoHide,
                onCheckedChange = { viewModel.updateSettings { c -> c.copy(navBarAutoHide = it) } },
            )
            SwitchRow(
                title = "Jam di lock screen",
                subtitle = "Tampilkan tanggal dan jam besar di layar kunci",
                checked = s.lockScreenClock,
                onCheckedChange = { viewModel.updateSettings { c -> c.copy(lockScreenClock = it) } },
            )
        }
    }
}

@Composable
private fun UmumSettings(viewModel: AppViewModel, onBackToAbout: () -> Unit) {
    val s = viewModel.settings
    Column {
        SectionCard {
            SwitchRow(
                title = "Download hanya lewat Wi-Fi",
                subtitle = "Hemat kuota saat mengunduh lagu",
                checked = s.downloadWifiOnly,
                onCheckedChange = { viewModel.updateSettings { c -> c.copy(downloadWifiOnly = it) } },
            )
            SwitchRow(
                title = "Lirik di lock screen",
                checked = s.showLyricsOnLock,
                onCheckedChange = { viewModel.updateSettings { c -> c.copy(showLyricsOnLock = it) } },
            )
            SwitchRow(
                title = "Simpan riwayat putar",
                subtitle = "Lagu yang diputar masuk ke Terakhir Diputar di Library",
                checked = s.recordHistory,
                onCheckedChange = { viewModel.updateSettings { c -> c.copy(recordHistory = it) } },
            )
        }
        SectionCard {
            var clearedMessage by remember { mutableStateOf<String?>(null) }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(
                    text = "Cache gambar",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Cover yang sudah dimuat akan dimuat ulang dari internet setelah dibersihkan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        viewModel.clearImageCache()
                        clearedMessage = "Cache gambar dibersihkan."
                    },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Bersihkan cache gambar")
                }
                clearedMessage?.let { message ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        BackupRestoreCard(viewModel)
        SectionCard {
            val batteryContext = LocalContext.current
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(
                    text = "Jalan di latar belakang",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Di beberapa HP (terutama Samsung), aplikasi yang tidak diizinkan bisa dimatikan sistemnya saat tidak dibuka sehingga musik berhenti. Izinkan baterai tidak terbatas agar musik terus jalan di background.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        val intent = Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:${batteryContext.packageName}"),
                        )
                        runCatching { batteryContext.startActivity(intent) }
                            .onFailure {
                                runCatching {
                                    batteryContext.startActivity(
                                        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                    )
                                }
                            }
                    },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Izinkan baterai tidak terbatas")
                }
            }
        }
        SectionCard {
            ChoiceGroup(
                title = "Bahasa",
                options = listOf("Indonesia", "English"),
                selected = s.language,
                onSelect = { value -> viewModel.updateSettings { it.copy(language = value) } },
            )
        }
        SectionCard {
            ChoiceGroup(
                title = "Wilayah",
                options = REGIONS,
                descriptions = mapOf(
                    "Indonesia" to "Beranda & kotak cepat didominasi lagu Indonesia"
                ),
                selected = s.region,
                onSelect = { value ->
                    viewModel.updateSettings { it.copy(region = value) }
                    viewModel.onRegionChanged()
                },
            )
        }
        SectionCard {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Language, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Penyimpanan",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Lagu lokal dibaca dari perangkat. Cache beranda dan lirik " +
                        "tersimpan di perangkat agar lagu favorit cepat dibuka kembali.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        SectionCard {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(
                    text = "Sinkronisasi akun",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (viewModel.cloudSyncActive) {
                        "Aktif — Terakhir Diputar, playlist impor, download, dan profil tersimpan di cloud akun ini dan ikut muncul di perangkat lain saat login yang sama."
                    } else {
                        "Tidak aktif di perangkat ini. Masuk dengan email/Google agar data akun tersinkron antar perangkat."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Versi aplikasi: ${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

@Composable
private fun PemutaranSettings(viewModel: AppViewModel, onOpenPlaylistTab: () -> Unit) {
    val s = viewModel.settings
    var link by remember { mutableStateOf("") }
    Column {
        SectionCard {
            ChoiceGroup(
                title = "Kualitas audio",
                options = listOf("Otomatis", "Rendah", "Tinggi"),
                descriptions = mapOf(
                    "Otomatis" to "Bitrate disesuaikan jaringan",
                    "Tinggi" to "Bitrate tertinggi yang tersedia",
                ),
                selected = s.audioQuality,
                onSelect = { value -> viewModel.updateSettings { it.copy(audioQuality = value) } },
            )
            SwitchRow(
                title = "Dolby Atmos",
                subtitle = "Memprioritaskan format audio spasial (MP4) bila tersedia",
                checked = s.dolbyAtmos,
                onCheckedChange = { viewModel.updateSettings { c -> c.copy(dolbyAtmos = it) } },
            )
            SwitchRow(
                title = "Lossless",
                subtitle = "Memprioritaskan format MP4 kualitas tertinggi yang tersedia",
                checked = s.lossless,
                onCheckedChange = { viewModel.updateSettings { c -> c.copy(lossless = it) } },
            )
            SwitchRow(
                title = "Mixing otomatis",
                subtitle = "Transisi halus ke lagu berikutnya 18 detik sebelum lagu habis",
                checked = s.mixingEnabled,
                onCheckedChange = { viewModel.updateSettings { c -> c.copy(mixingEnabled = it) } },
            )
            SwitchRow(
                title = "Putar lagu berikutnya otomatis",
                subtitle = "Lanjut ke lagu berikutnya saat lagu selesai diputar",
                checked = s.autoAdvance,
                onCheckedChange = { viewModel.updateSettings { c -> c.copy(autoAdvance = it) } },
            )
        }
        SectionCard {
            ChoiceGroup(
                title = "Kecepatan putar",
                options = listOf("0.75x", "1.0x", "1.25x", "1.5x", "2.0x"),
                descriptions = mapOf("1.0x" to "Kecepatan normal"),
                selected = "${s.playbackSpeed}x",
                onSelect = { value ->
                    val speed = value.removeSuffix("x").toFloatOrNull() ?: 1f
                    viewModel.updateSettings { it.copy(playbackSpeed = speed) }
                },
            )
            ChoiceGroup(
                title = "Ukuran cache audio",
                options = listOf("50 MB", "100 MB", "200 MB", "400 MB"),
                descriptions = mapOf("200 MB" to "Berlaku setelah aplikasi dibuka ulang"),
                selected = "${s.audioCacheMb} MB",
                onSelect = { value ->
                    val mb = value.removeSuffix(" MB").toIntOrNull() ?: 200
                    viewModel.updateSettings { it.copy(audioCacheMb = mb) }
                },
            )
        }
        SectionCard {
            ChoiceGroup(
                title = "Preset EQ",
                options = AudioPresets.presets.keys.toList(),
                descriptions = mapOf(
                    "Flat" to "Tanpa perubahan suara",
                    "Custom" to "Geser slider di bawah untuk atur sendiri",
                ),
                selected = viewModel.audioPreset,
                onSelect = { value -> viewModel.applyAudioPreset(value) },
            )
            var saveEqName by remember { mutableStateOf<String?>(null) }
            var showAutoEq by remember { mutableStateOf(false) }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    text = "Equalizer manual",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                AudioPresets.bandLabels.forEachIndexed { index, label ->
                    val gain = viewModel.customEqGains.getOrElse(index) { 0f }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(52.dp),
                        )
                        Slider(
                            value = gain,
                            onValueChange = { viewModel.updateEqBand(index, it) },
                            valueRange = -1f..1f,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = if (gain > 0) "+${(gain * 12).toInt()}dB" else "${(gain * 12).toInt()}dB",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(44.dp),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { saveEqName = "" }) {
                        Text("Simpan sebagai preset")
                    }
                    OutlinedButton(onClick = {
                        viewModel.updateEqBand(0, 0f); viewModel.updateEqBand(1, 0f)
                        viewModel.updateEqBand(2, 0f); viewModel.updateEqBand(3, 0f)
                        viewModel.updateEqBand(4, 0f)
                    }) {
                        Text("Atur ulang")
                    }
                }
                if (viewModel.userEqPresets.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Preset kamu (tap untuk pakai, × untuk hapus)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 6.dp),
                    ) {
                        items(viewModel.userEqPresets.keys.toList()) { name ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FilterChip(
                                    selected = viewModel.audioPreset == "Custom",
                                    onClick = { viewModel.applyUserEqPreset(name) },
                                    label = { Text(name) },
                                )
                                IconButton(onClick = { viewModel.deleteUserEqPreset(name) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Hapus preset $name")
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { showAutoEq = true }) {
                    Text("Cari profil headphone (AutoEq)")
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
            }
            if (showAutoEq) {
                AutoEqSearchDialog(
                    viewModel = viewModel,
                    onDismiss = { showAutoEq = false },
                )
            }
            if (saveEqName != null) {
                AlertDialog(
                    onDismissRequest = { saveEqName = null },
                    title = { Text("Simpan preset EQ") },
                    text = {
                        OutlinedTextField(
                            value = saveEqName.orEmpty(),
                            onValueChange = { saveEqName = it },
                            label = { Text("Nama preset") },
                            singleLine = true,
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            viewModel.saveUserEqPreset(saveEqName.orEmpty())
                            saveEqName = null
                        }) { Text("Simpan") }
                    },
                    dismissButton = {
                        TextButton(onClick = { saveEqName = null }) { Text("Batal") }
                    },
                )
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    text = "Bass boost · ${viewModel.bassStrength}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Slider(
                    value = viewModel.bassStrength.toFloat(),
                    onValueChange = { viewModel.updateBassStrength(it.toInt()) },
                    valueRange = 0f..1000f,
                )
                Text(
                    text = "Virtualizer · ${viewModel.virtualizerStrength}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Slider(
                    value = viewModel.virtualizerStrength.toFloat(),
                    onValueChange = { viewModel.updateVirtualizerStrength(it.toInt()) },
                    valueRange = 0f..1000f,
                )
                Text(
                    text = "Efek diterapkan langsung ke pemutaran yang sedang berjalan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        ListeningStatsCard(viewModel)

        SectionCard {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(
                    text = "Tambahan playlist Anda",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Tempelkan tautan playlist publik dari Spotify, YouTube, atau " +
                        "Apple Music. Setiap lagu dicocokkan ke versi studio terbaiknya " +
                        "di YouTube Music (judul, artis, dan durasi dibandingkan).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = link,
                    onValueChange = { link = it },
                    label = { Text("Tempelkan link tautan playlist") },
                    placeholder = { Text("https://open.spotify.com/playlist/…") },
                    leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { viewModel.importPlaylistFromLink(link) },
                    enabled = link.isNotBlank() && !viewModel.playlistImportLoading,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (viewModel.playlistImportLoading) "Mengimpor…" else "Impor playlist")
                }
                if (viewModel.playlistImportLoading) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { viewModel.playlistImportProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Mencocokkan lagu… ${(viewModel.playlistImportProgress * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                viewModel.playlistImportMessage?.let { message ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (viewModel.importedPlaylists.isNotEmpty()) {
            SectionCard {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(
                        text = "Playlist hasil impor",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    viewModel.importedPlaylists.forEach { imported ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.openImportedPlaylist(imported)
                                    onOpenPlaylistTab()
                                }
                                .padding(vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Rounded.MusicNote, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = imported.title,
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${imported.source} · ${imported.songs.size} lagu",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        viewModel.lastImport?.let { imported ->
            OutlinedButton(
                onClick = {
                    viewModel.openImportedPlaylist(imported)
                    onOpenPlaylistTab()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Buka playlist: ${imported.title}")
            }
        }
    }
}

@Composable
private fun ListeningStatsCard(viewModel: AppViewModel) {
    var confirmReset by remember { mutableStateOf(false) }
    var showRecap by remember { mutableStateOf(false) }
    fun fmtMinutes(sec: Long): String {
        val minutes = sec / 60
        return if (minutes >= 60) "${minutes / 60}j ${minutes % 60}m" else "$minutes mnt"
    }
    SectionCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = "Statistik dengar",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${viewModel.listeningTotalPlays} putaran · " +
                    "${fmtMinutes(viewModel.listeningTotalSeconds)} total · " +
                    "${fmtMinutes(viewModel.listeningWeekSeconds)} minggu ini",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (viewModel.listeningTopSongs.isEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Putar lagu dulu, statistikmu akan muncul di sini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Lagu teratas",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                viewModel.listeningTopSongs.forEachIndexed { index, stat ->
                    Text(
                        text = "${index + 1}. ${stat.title}" +
                            (if (stat.artist.isNotBlank()) " - ${stat.artist}" else "") +
                            " · ${stat.plays}x",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Artis teratas",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                viewModel.listeningTopArtists.forEachIndexed { index, (artist, sec) ->
                    Text(
                        text = "${index + 1}. $artist · ${fmtMinutes(sec)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { showRecap = true },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Lihat Recap")
                }
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = { confirmReset = true }) {
                    Text("Atur ulang statistik", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Atur ulang statistik?") },
            text = { Text("Semua hitungan lagu yang diputar di perangkat ini akan dihapus.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.resetListeningStats()
                        confirmReset = false
                    },
                ) {
                    Text("Atur ulang", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("Batal") }
            },
        )
    }
    if (showRecap) {
        RecapDialog(viewModel = viewModel, onDismiss = { showRecap = false })
    }
}

/** Story-style recap of the user's listening stats, like Auralys Recap. */
@Composable
private fun RecapDialog(viewModel: AppViewModel, onDismiss: () -> Unit) {
    fun fmtDuration(sec: Long): String {
        val h = sec / 3600
        val m = (sec % 3600) / 60
        return if (h > 0) "$h jam $m menit" else "$m menit"
    }
    val topSong = viewModel.listeningTopSongs.firstOrNull()
    val topArtist = viewModel.listeningTopArtists.firstOrNull()
    val pages = listOf(
        "Total waktu dengarmu" to fmtDuration(viewModel.listeningTotalSeconds),
        "Lagu teratasmu" to (topSong?.title ?: "—"),
        "Artis teratasmu" to (topArtist?.first ?: "—"),
        "Streak dengar" to "${viewModel.listeningStreakDays} hari beruntun",
        "Selama ini kamu memutar" to "${viewModel.listeningTotalPlays} lagu",
    )
    var page by remember { mutableStateOf(0) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                MaterialTheme.colorScheme.primaryContainer,
                                MaterialTheme.colorScheme.surface,
                            ),
                        ),
                    )
                    .clickable {
                        if (page < pages.lastIndex) page++ else onDismiss()
                    }
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pages.indices.forEach { i ->
                        Box(
                            Modifier
                                .height(4.dp)
                                .width(if (i == page) 28.dp else 14.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(
                                    if (i <= page) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                ),
                        )
                    }
                }
                Spacer(Modifier.height(36.dp))
                Text(
                    text = pages[page].first,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = pages[page].second,
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                if (topSong != null && page == 1 && topSong.artist.isNotBlank()) {
                    Text(
                        text = topSong.artist,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
                Spacer(Modifier.height(36.dp))
                Text(
                    text = if (page < pages.lastIndex) "Tap untuk lanjut" else "Tap untuk tutup",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Search box over the real AutoEq database on GitHub (Auralys EQ wizard source). */
@Composable
private fun AutoEqSearchDialog(viewModel: AppViewModel, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Profil headphone AutoEq") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Nama headphone, mis. HD 600") },
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    enabled = !viewModel.autoEqSearching && query.isNotBlank(),
                    onClick = { viewModel.searchAutoEq(query) },
                ) {
                    Text(if (viewModel.autoEqSearching) "Mencari…" else "Cari")
                }
                viewModel.autoEqMessage?.let { msg ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (viewModel.autoEqResults.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Tap profil untuk memakai EQ-nya:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        items(viewModel.autoEqResults, key = { it.path }) { profile ->
                            Text(
                                text = profile.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.applyAutoEqProfile(profile) }
                                    .padding(vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Tutup") }
        },
    )
}

@Composable
private fun BackupRestoreCard(viewModel: AppViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                working = true
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val json = viewModel.buildBackupJson()
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                        } ?: error("Tidak bisa menulis file")
                        true
                    }.getOrDefault(false)
                }
                working = false
                message = if (ok) "Backup disimpan. Simpan file ini baik-baik."
                else "Gagal membuat backup."
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                working = true
                message = withContext(Dispatchers.IO) {
                    runCatching {
                        val text = context.contentResolver.openInputStream(uri)
                            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                            ?: error("File tidak terbaca")
                        viewModel.importBackupJson(text)
                    }.getOrElse { "Gagal memulihkan: ${it.message ?: "file tidak valid"}" }
                }
                working = false
            }
        }
    }

    SectionCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(
                text = "Backup & Restore",
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Simpan semua pengaturan, profil, playlist, download, dan statistik ke satu file. " +
                    "Pulihkan file itu di perangkat lain untuk memindahkan semuanya. Kata sandi login tidak ikut tersimpan.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    enabled = !working,
                    onClick = { exportLauncher.launch("mmusic-backup.json") },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Buat backup")
                }
                OutlinedButton(
                    enabled = !working,
                    onClick = { importLauncher.launch(arrayOf("application/json")) },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Pulihkan backup")
                }
            }
            message?.let { msg ->
                Spacer(Modifier.height(8.dp))
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun LyricsSettings(viewModel: AppViewModel) {
    val s = viewModel.settings
    Column {
        SectionCard {
            ChoiceGroup(
                title = "Tampilan lirik",
                options = listOf("Apple Music", "Halus", "Statis"),
                descriptions = mapOf(
                    "Apple Music" to "Animasi karaoke per kata + baris aktif membesar",
                    "Halus" to "Animasi lembut tanpa karaoke per kata",
                    "Statis" to "Tanpa animasi sama sekali",
                ),
                selected = s.lyricsStyle,
                onSelect = { value -> viewModel.updateSettings { it.copy(lyricsStyle = value) } },
            )
            SwitchRow(
                title = "Gerakan halus",
                subtitle = "Transisi gulir dan fade lirik lebih lembut",
                checked = s.lyricsSmooth,
                onCheckedChange = { viewModel.updateSettings { c -> c.copy(lyricsSmooth = it) } },
            )
        }
        SectionCard {
            ChoiceGroup(
                title = "Ukuran teks lirik",
                options = listOf("18", "22", "26", "30"),
                descriptions = mapOf("22" to "Ukuran bawaan"),
                selected = s.lyricsTextSize.toInt().toString(),
                onSelect = { value ->
                    val size = value.toFloatOrNull() ?: 22f
                    viewModel.updateSettings { it.copy(lyricsTextSize = size) }
                },
            )
            SwitchRow(
                title = "Karaoke per kata",
                subtitle = "Sapuan per kata gaya Apple Music (butuh sumber ber-timing kata)",
                checked = s.karaokeEnabled,
                onCheckedChange = { viewModel.updateSettings { c -> c.copy(karaokeEnabled = it) } },
            )
            SwitchRow(
                title = "Lirik tebal",
                checked = s.lyricsBold,
                onCheckedChange = { viewModel.updateSettings { c -> c.copy(lyricsBold = it) } },
            )
            SwitchRow(
                title = "Rata tengah",
                subtitle = "Lirik rata tengah (karaoke nonaktif saat ini aktif)",
                checked = s.lyricsCenter,
                onCheckedChange = { viewModel.updateSettings { c -> c.copy(lyricsCenter = it) } },
            )
        }
        SectionCard {
            ColorSwatches(
                title = "Warna lirik",
                options = LYRIC_COLORS,
                selected = s.lyricColor,
                onSelect = { value -> viewModel.updateSettings { it.copy(lyricColor = value) } },
            )
        }
        SectionCard {
            Text(
                text = "Sumber lirik dipilih di Tampilan > Sumber lirik. " +
                    "Karaoke per kata hanya muncul untuk lagu yang sumbernya menyediakan timing kata.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun TentangSettings(viewModel: AppViewModel) {
    val context = LocalContext.current
    Column {
        // Topmost: developer banner + profile photo, then the app identity.
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(196.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.about_banner),
                    contentDescription = "Banner pengembang",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    MaterialTheme.colorScheme.background.copy(alpha = 0.25f),
                                    MaterialTheme.colorScheme.background,
                                )
                            )
                        )
                )
                Image(
                    painter = painterResource(R.drawable.admin_profile),
                    contentDescription = "Foto profil pengembang",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 16.dp)
                        .size(92.dp)
                        .clip(CircleShape)
                        .border(3.dp, MaterialTheme.colorScheme.background, CircleShape),
                )
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(
                    text = "Muhammad Revan",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Pengembang M-Music",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.clickable {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("https://whatsapp.com/channel/0029VbApLHUJ3jupgtqM8811"),
                                )
                            )
                        }
                    },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Join saluran M-Music",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AboutAppIcon()
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "M-Music",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Khusus musik — pemutar lagu lokal & online.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        SectionCard {
            TentangRow("Pengembang", "Muhammad Revan")
            TentangRow("Versi aplikasi", BuildConfig.VERSION_NAME)
            TentangRow("Paket", BuildConfig.APPLICATION_ID)
            TentangRow("Platform", "Android (min. API 24)")
            TentangRow("Mesin pemutar", "Media3 / ExoPlayer")
            TentangRow("Streaming online", "InnerTubeX (YouTube Music)")
            TentangRow("Gambar cover", "Coil")
            TentangRow("Jaringan", "Ktor")
            TentangRow("Dibangun dengan", "Kotlin + Jetpack Compose")
            TentangRow("Lisensi", "GPL-3.0 (InnerTubeX)")
        }
        SectionCard {
            val updateContext = LocalContext.current
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    text = "Pembaruan",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Versi terpasang: ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = viewModel::checkForUpdates,
                    enabled = !viewModel.updateChecking,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (viewModel.updateChecking) "Memeriksa…" else "Cek Update Aplikasi")
                }
                viewModel.updateStatus?.let { status ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                val apkUrl = viewModel.updateApkUrl
                if (viewModel.updateAvailableVersion != null && !apkUrl.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { viewModel.downloadUpdateApk() },
                        enabled = !viewModel.updateDownloading,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            if (viewModel.updateDownloading) {
                                "Mengunduh… ${(viewModel.updateProgress * 100).toInt()}%"
                            } else {
                                "Download & Pasang v${viewModel.updateAvailableVersion}"
                            }
                        )
                    }
                    if (viewModel.updateDownloading) {
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { viewModel.updateProgress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Atau download lewat browser",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clickable {
                                runCatching {
                                    updateContext.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl))
                                    )
                                }
                            }
                            .padding(4.dp),
                    )
                }
            }
        }
        SectionCard {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(
                    text = "Lisensi & catatan",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "InnerTubeX berlisensi GPL-3.0; bila M-Music didistribusikan, " +
                        "seluruh kode wajib dirilis dengan GPL-3.0 dan sumber tersedia. " +
                        "Streaming lewat API tidak resmi mengikuti ketentuan layanan " +
                        "masing-masing platform dan dapat berubah sewaktu-waktu.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "© 2026 M-Music. Dibuat untuk mendengarkan musik.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // Keep the SpatialAudio import referenced for the audio-quality rows above.
        Spacer(Modifier.height(6.dp))
        Box(Modifier.size(1.dp)) {
            Icon(Icons.Rounded.SpatialAudio, contentDescription = null)
        }
    }
}

/** Purple anime-eyes banner drawn for the About header. */
@Composable
private fun AboutEyesBanner(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(
            Brush.verticalGradient(
                listOf(Color(0xFF2A0830), Color(0xFF8E2AA8), Color(0xFFD85BC0), Color(0xFF57106E))
            )
        )
        fun eye(cx: Float, cy: Float, ew: Float, eh: Float) {
            // Sclera
            drawOval(
                color = Color(0xFFF6DFF7),
                topLeft = Offset(cx - ew / 2, cy - eh / 2),
                size = Size(ew, eh),
            )
            // Iris: violet -> cyan
            val irisR = eh * 0.34f
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Color(0xFF7A4DFF), Color(0xFF2FB9E8), Color(0xFF173A8A)),
                    center = Offset(cx, cy),
                    radius = irisR,
                ),
                radius = irisR,
                center = Offset(cx, cy),
            )
            // Pupil + highlights
            drawOval(
                color = Color(0xFF0B2410),
                topLeft = Offset(cx - irisR * 0.34f, cy - irisR * 0.52f),
                size = Size(irisR * 0.68f, irisR * 1.04f),
            )
            drawCircle(Color.White, irisR * 0.20f, Offset(cx - irisR * 0.38f, cy - irisR * 0.42f))
            drawCircle(Color.White.copy(alpha = 0.85f), irisR * 0.11f, Offset(cx + irisR * 0.30f, cy + irisR * 0.34f))
            // Upper eyelid / lash line
            drawArc(
                color = Color(0xFF1B0522),
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(cx - ew / 2, cy - eh / 2),
                size = Size(ew, eh),
                style = Stroke(width = eh * 0.14f),
            )
        }
        eye(w * 0.27f, h * 0.52f, w * 0.34f, h * 0.42f)
        eye(w * 0.78f, h * 0.68f, w * 0.24f, h * 0.30f)
        // Dark hair strands across the top
        listOf(0.08f, 0.30f, 0.55f, 0.80f).forEach { fx ->
            drawLine(
                color = Color(0xFF12031C),
                start = Offset(w * fx, 0f),
                end = Offset(w * (fx + 0.10f), h * 0.30f),
                strokeWidth = h * 0.05f,
            )
        }
    }
}

/** The app's holographic icon artwork, shown on the About page. */
@Composable
private fun AboutAppIcon() {
    Image(
        painter = painterResource(R.drawable.about_app_icon),
        contentDescription = "Icon aplikasi M-Music",
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .size(58.dp)
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(14.dp)),
    )
}

@Composable
private fun TentangRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

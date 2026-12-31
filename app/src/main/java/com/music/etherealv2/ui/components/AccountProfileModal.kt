package com.music.etherealv2.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.etherealv2.R
import com.music.etherealv2.data.listentogether.ListenTogether
import com.music.etherealv2.data.model.Account
import com.music.etherealv2.data.settings.AppSettings
import com.music.etherealv2.ui.components.backdrop.Backdrop
import com.music.etherealv2.ui.icons.SfIcons
import com.music.etherealv2.ui.player.additiveChrome
import com.music.etherealv2.ui.utils.containSheetGestures
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private val PROFILE_MODAL_SHAPE = RoundedCornerShape(28.dp)
private val PROFILE_MODAL_MAX_WIDTH = 440.dp
private const val PROFILE_AVATAR_DIR = "profile_avatar"
private const val PROFILE_AVATAR_MAX_PX = 512
private const val DISPLAY_NAME_LIMIT = 60
private const val USERNAME_BASE_LIMIT = 30

/**
 * Large frosted glass modal for customizing the user's display name and
 * profile picture from Settings -> Accounts & Integrations.
 */
@Composable
fun AccountProfileModal(
    rawAccount: Account?,
    hazeState: HazeState,
    backdrop: Backdrop?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val plain by AppSettings.disableBlendEffects.collectAsStateWithLifecycle()
    val savedCustomName by AppSettings.customProfileName.collectAsStateWithLifecycle()
    val savedCustomUsername by AppSettings.customProfileUsername.collectAsStateWithLifecycle()
    val savedCustomAvatar by AppSettings.customProfileAvatar.collectAsStateWithLifecycle()
    val colors = iosMenuColors()

    val profileTag = remember { AppSettings.ensureProfileTag() }
    val rawHandleBase = remember(rawAccount) {
        rawAccount?.email.orEmpty()
            .substringBefore('@').takeIf { rawAccount?.email?.contains('@') == true && !rawAccount?.email?.startsWith("@")!! }
            ?: rawAccount?.email.orEmpty().removePrefix("@").substringBeforeLast('-')
    }
    val initialUsernameBase = remember(rawAccount, savedCustomUsername, profileTag) {
        val source = savedCustomUsername.ifBlank { rawAccount?.email.orEmpty() }
            .removePrefix("@")
            .substringBefore('@')
        source.removeSuffix("-$profileTag").ifBlank { rawHandleBase }
    }
    val previousDisplayedName = remember(rawAccount, savedCustomName) {
        savedCustomName.ifBlank { rawAccount?.name.orEmpty() }
    }
    var nameInput by remember(rawAccount, savedCustomName) {
        mutableStateOf(previousDisplayedName)
    }
    var usernameInput by remember(rawAccount, savedCustomUsername) {
        mutableStateOf(initialUsernameBase)
    }
    var customAvatarDraft by remember(savedCustomAvatar) {
        mutableStateOf(savedCustomAvatar)
    }
    var pendingTempAvatar by remember { mutableStateOf<String?>(null) }
    var savingPhoto by remember { mutableStateOf(false) }

    val activePreviewAvatar = customAvatarDraft.ifBlank { rawAccount?.thumbnailUrl }
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val scrim = Color.Black.copy(alpha = if (dark) 0.42f else 0.22f)

    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(backdrop, reduceDynamicBlur) {
        if (!shown) {
            awaitBackdropSnapshot(backdrop, reduceDynamicBlur)
            shown = true
        }
    }

    val cleanupTempAndDismiss: () -> Unit = {
        val temp = pendingTempAvatar
        if (temp != null && temp != savedCustomAvatar) {
            runCatching { Uri.parse(temp).path?.let(::File)?.delete() }
        }
        onDismiss()
    }

    BackHandler(onBack = cleanupTempAndDismiss)

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { pickedUri ->
        if (pickedUri == null) return@rememberLauncherForActivityResult
        savingPhoto = true
        scope.launch {
            val savedPath = savePickedAvatar(context, pickedUri)
            savingPhoto = false
            if (savedPath != null) {
                val oldTemp = pendingTempAvatar
                if (oldTemp != null && oldTemp != savedCustomAvatar) {
                    runCatching { Uri.parse(oldTemp).path?.let(::File)?.delete() }
                }
                pendingTempAvatar = savedPath
                customAvatarDraft = savedPath
            }
        }
    }

    val launchPicker: () -> Unit = {
        focusManager.clearFocus()
        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    val commitSave: () -> Unit = {
        focusManager.clearFocus()
        val trimmed = nameInput.trim().take(DISPLAY_NAME_LIMIT)
        val defaultName = rawAccount?.name.orEmpty().trim()
        val storedName = if (trimmed == defaultName) "" else trimmed

        val cleanedUser = usernameInput.trim().removePrefix("@")
            .filter { it.isLetterOrDigit() || it == '_' || it == '.' }
            .take(USERNAME_BASE_LIMIT)
        val storedUsername = if (cleanedUser.isBlank() || cleanedUser == rawHandleBase) {
            ""
        } else {
            "@$cleanedUser-$profileTag"
        }

        val oldPartyNick = ListenTogether.nickname().trim()

        AppSettings.setCustomProfileName(storedName)
        AppSettings.setCustomProfileUsername(storedUsername)
        AppSettings.setCustomProfileAvatar(customAvatarDraft)
        if (trimmed.isNotBlank() && (oldPartyNick.isBlank() || oldPartyNick == previousDisplayedName)) {
            ListenTogether.setNickname(trimmed)
        }
        val activeFile = customAvatarDraft.takeIf { it.startsWith("file:") }
            ?.let { runCatching { Uri.parse(it).path?.let(::File)?.name }.getOrNull() }
        cleanupStaleAvatarFiles(context, keepFileName = activeFile)
        onDismiss()
    }

    val panelSurface = frostedPanelModifier(
        shape = PROFILE_MODAL_SHAPE,
        colors = colors,
        hazeState = hazeState,
        backdrop = backdrop,
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .containSheetGestures()
            .background(scrim)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = cleanupTempAndDismiss,
            )
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedVisibility(
            visible = shown,
            enter = fadeIn(tween(200, easing = FastOutSlowInEasing)) +
                scaleIn(initialScale = 0.94f, animationSpec = tween(240, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.95f, animationSpec = tween(150)),
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = PROFILE_MODAL_MAX_WIDTH)
                    .fillMaxWidth()
                    .then(panelSurface)
                    .clip(PROFILE_MODAL_SHAPE)
                    .border(0.5.dp, colors.rim, PROFILE_MODAL_SHAPE)
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                        onClick = {},
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .then(
                            if (dark && !plain && !reduceDynamicBlur) {
                                Modifier.additiveChrome(true)
                            } else {
                                Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            },
                        )
                        .padding(horizontal = 24.dp, vertical = 26.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(R.string.edit_profile),
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = colors.label,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.edit_profile_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryLabel,
                        textAlign = TextAlign.Center,
                    )

                    Spacer(Modifier.height(24.dp))

                    val avatarInteraction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .size(116.dp)
                            .pressScale(avatarInteraction, enabled = !savingPhoto)
                            .clickable(
                                interactionSource = avatarInteraction,
                                indication = null,
                                enabled = !savingPhoto,
                                onClick = launchPicker,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (activePreviewAvatar != null) {
                            AsyncImage(
                                model = activePreviewAvatar,
                                contentDescription = stringResource(R.string.change_photo),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(116.dp)
                                    .clip(CircleShape)
                                    .thumbnailBorder(CircleShape),
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(116.dp)
                                    .clip(CircleShape)
                                    .background(colors.label.copy(alpha = 0.12f))
                                    .thumbnailBorder(CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = SfIcons.Person,
                                    contentDescription = null,
                                    tint = colors.secondaryLabel,
                                    modifier = Modifier.size(48.dp),
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .border(2.dp, colors.fill, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (savingPhoto) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.PhotoCamera,
                                    contentDescription = stringResource(R.string.change_photo),
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val photoButtonInteraction = remember { MutableInteractionSource() }
                        OutlinedButton(
                            onClick = launchPicker,
                            enabled = !savingPhoto,
                            interactionSource = photoButtonInteraction,
                            shape = CircleShape,
                            modifier = Modifier
                                .height(40.dp)
                                .pressScale(photoButtonInteraction, enabled = !savingPhoto),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoCamera,
                                contentDescription = null,
                                tint = colors.label,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.change_photo), color = colors.label)
                        }

                        if (customAvatarDraft.isNotBlank() && rawAccount?.thumbnailUrl != null) {
                            val resetPhotoInteraction = remember { MutableInteractionSource() }
                            OutlinedButton(
                                onClick = { customAvatarDraft = "" },
                                interactionSource = resetPhotoInteraction,
                                shape = CircleShape,
                                modifier = Modifier
                                    .height(40.dp)
                                    .pressScale(resetPhotoInteraction),
                            ) {
                                Text(stringResource(R.string.reset_photo), color = colors.secondaryLabel)
                            }
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.display_name),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.label,
                            modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
                        )
                        PillTextField(
                            value = nameInput,
                            onValueChange = { next ->
                                if (next.length <= DISPLAY_NAME_LIMIT) nameInput = next
                            },
                            placeholder = stringResource(R.string.display_name_hint),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Words,
                                imeAction = ImeAction.Next,
                            ),
                        )

                        Spacer(Modifier.height(16.dp))

                        Text(
                            text = stringResource(R.string.username),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.label,
                            modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(Modifier.weight(1f)) {
                                PillTextField(
                                    value = usernameInput,
                                    onValueChange = { next ->
                                        val filtered = next.removePrefix("@")
                                            .filter { it.isLetterOrDigit() || it == '_' || it == '.' }
                                        if (filtered.length <= USERNAME_BASE_LIMIT) usernameInput = filtered
                                    },
                                    placeholder = stringResource(R.string.username),
                                    keyboardOptions = KeyboardOptions(
                                        imeAction = ImeAction.Done,
                                    ),
                                    keyboardActions = KeyboardActions(onDone = { commitSave() }),
                                )
                            }
                            Text(
                                text = "-$profileTag",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.secondaryLabel,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.label.copy(alpha = 0.08f))
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                            )
                        }
                    }

                    Spacer(Modifier.height(24.dp))

                    SheetActionPair(
                        primaryLabel = stringResource(R.string.save_changes),
                        onPrimary = commitSave,
                        secondaryLabel = stringResource(R.string.cancel),
                        onSecondary = cleanupTempAndDismiss,
                        colors = colors,
                        primaryEnabled = !savingPhoto,
                    )

                    if (savedCustomName.isNotBlank() || savedCustomUsername.isNotBlank() || savedCustomAvatar.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        val resetAllInteraction = remember { MutableInteractionSource() }
                        TextButton(
                            onClick = {
                                focusManager.clearFocus()
                                AppSettings.setCustomProfileName("")
                                AppSettings.setCustomProfileUsername("")
                                AppSettings.setCustomProfileAvatar("")
                                cleanupStaleAvatarFiles(context, keepFileName = null)
                                onDismiss()
                            },
                            interactionSource = resetAllInteraction,
                            modifier = Modifier.pressScale(resetAllInteraction),
                        ) {
                            Text(
                                text = stringResource(R.string.reset_profile_to_default),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.secondaryLabel,
                            )
                        }
                    }
                }
            }
        }
    }
}

private suspend fun savePickedAvatar(context: Context, sourceUri: Uri): String? =
    withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = decodeScaledBitmap(context, sourceUri, PROFILE_AVATAR_MAX_PX) ?: return@runCatching null
            val dir = File(context.filesDir, PROFILE_AVATAR_DIR).apply { mkdirs() }
            val outFile = File(dir, "avatar_${System.currentTimeMillis()}.jpg")
            FileOutputStream(outFile).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, stream)
            }
            bitmap.recycle()
            Uri.fromFile(outFile).toString()
        }.getOrNull()
    }

private fun decodeScaledBitmap(context: Context, uri: Uri, maxEdge: Int): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val srcW = info.size.width.coerceAtLeast(1)
            val srcH = info.size.height.coerceAtLeast(1)
            val scale = maxEdge.toFloat() / maxOf(srcW, srcH).coerceAtLeast(1)
            if (scale < 1f) {
                decoder.setTargetSize(
                    (srcW * scale).toInt().coerceAtLeast(1),
                    (srcH * scale).toInt().coerceAtLeast(1),
                )
            }
        }
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sampleSize = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > maxEdge * 2) {
        sampleSize *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val raw = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, opts)
    } ?: return null
    val longest = maxOf(raw.width, raw.height).coerceAtLeast(1)
    if (longest <= maxEdge) return raw
    val ratio = maxEdge.toFloat() / longest
    val scaled = Bitmap.createScaledBitmap(
        raw,
        (raw.width * ratio).toInt().coerceAtLeast(1),
        (raw.height * ratio).toInt().coerceAtLeast(1),
        true,
    )
    if (scaled !== raw) raw.recycle()
    return scaled
}

private fun cleanupStaleAvatarFiles(context: Context, keepFileName: String?) {
    val dir = File(context.filesDir, PROFILE_AVATAR_DIR)
    dir.listFiles()?.forEach { file ->
        if (keepFileName == null || file.name != keepFileName) {
            file.delete()
        }
    }
}

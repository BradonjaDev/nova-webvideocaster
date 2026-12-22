package dev.bradonja.novacast.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.bradonja.novacast.cast.CastConnectionState
import dev.bradonja.novacast.core.UrlUtils
import dev.bradonja.novacast.ui.theme.Motion
import dev.bradonja.novacast.ui.theme.Nova
import dev.bradonja.novacast.ui.theme.Radius
import dev.bradonja.novacast.ui.theme.Size
import dev.bradonja.novacast.ui.theme.Space
import java.io.File

/** Icon-only action with a full 48dp touch target and a spoken label. */
@Composable
fun NovaIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = Nova.colors.text,
    background: Color = Color.Transparent,
    iconSize: Dp = 24.dp,
) {
    Box(
        modifier = modifier
            .size(Size.touch)
            .clip(CircleShape)
            .background(background)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled) tint else Nova.colors.textFaint.copy(alpha = 0.5f), modifier = Modifier.size(iconSize))
    }
}

enum class ButtonKind { PRIMARY, SECONDARY, GHOST, DANGER }

@Composable
fun NovaButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.PRIMARY,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val c = Nova.colors
    val (bg, fg) = when (kind) {
        ButtonKind.PRIMARY -> c.accent to c.onAccent
        ButtonKind.SECONDARY -> c.surfaceHigh to c.text
        ButtonKind.GHOST -> Color.Transparent to c.accent
        ButtonKind.DANGER -> c.danger.copy(alpha = 0.16f) to c.danger
    }
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = Size.touch)
            .clip(Radius.pill)
            .background(if (enabled) bg else c.surfaceRaised)
            .clickable(enabled = enabled && !loading, role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.lg, vertical = Space.sm),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val content = if (enabled) fg else c.textFaint
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = content, strokeWidth = 2.dp)
            Spacer(Modifier.width(Space.xs))
        } else if (icon != null) {
            Icon(icon, null, tint = content, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(Space.xs))
        }
        Text(text, style = Nova.type.label.copy(fontSize = 14.sp), color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun NovaCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    shape: Shape = Radius.lg,
    color: Color = Nova.colors.surface,
    contentPadding: PaddingValues = PaddingValues(Space.md),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .clip(shape)
            .background(color)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(contentPadding),
        content = content,
    )
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        modifier = modifier.fillMaxWidth().padding(start = Space.page, end = Space.xs).heightIn(min = Size.touch),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = Nova.type.title, color = Nova.colors.text, modifier = Modifier.weight(1f).semantics { heading() })
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) { Text(actionLabel, style = Nova.type.label, color = Nova.colors.accent) }
        } else Spacer(Modifier.width(Space.sm))
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = Space.xxl, vertical = Space.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(Nova.colors.surfaceRaised), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Nova.colors.accent, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(Space.md))
        Text(title, style = Nova.type.title, color = Nova.colors.text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(Space.xxs))
        Text(text, style = Nova.type.body, color = Nova.colors.textMuted, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(Space.lg))
            NovaButton(actionLabel, onAction)
        }
    }
}

/** Small tag, e.g. stream type or quality. */
@Composable
fun Tag(text: String, modifier: Modifier = Modifier, color: Color = Nova.colors.textMuted, background: Color = Nova.colors.surfaceHigh) {
    Text(
        text,
        style = Nova.type.overline,
        color = color,
        maxLines = 1,
        modifier = modifier.clip(Radius.sm).background(background).padding(horizontal = 7.dp, vertical = 3.dp),
    )
}

@Composable
fun ThinProgress(fraction: Float, modifier: Modifier = Modifier, color: Color = Nova.colors.accent, track: Color = Nova.colors.surfaceHigh) {
    Box(modifier.fillMaxWidth().height(3.dp).clip(Radius.pill).background(track)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).clip(Radius.pill).background(color))
    }
}

/** Poster or thumbnail; a quiet gradient with the title's initial when there is no image. */
@Composable
fun Artwork(url: String?, title: String, modifier: Modifier = Modifier, shape: Shape = Radius.md, showInitial: Boolean = true, overlay: @Composable BoxScope.() -> Unit = {}) {
    Box(modifier.clip(shape).background(Nova.colors.artworkGradient), contentAlignment = Alignment.Center) {
        if (showInitial) Text(
            title.trim().take(1).uppercase().ifEmpty { "▶" },
            style = Nova.type.display.copy(fontSize = 28.sp),
            color = Nova.colors.onAccentContainer.copy(alpha = 0.55f),
        )
        if (!url.isNullOrBlank()) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        }
        overlay()
    }
}

/** A site's icon as the browser saw it, or a letter tile until then. */
@Composable
fun SiteIcon(url: String?, faviconPath: String?, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val host = UrlUtils.displayHost(url)
    Box(modifier.size(size).clip(Radius.sm).background(Nova.colors.surfaceHigh), contentAlignment = Alignment.Center) {
        Text(host.take(1).uppercase(), style = Nova.type.bodyStrong, color = Nova.colors.accent)
        if (faviconPath != null) {
            AsyncImage(model = File(faviconPath), contentDescription = null, modifier = Modifier.size(size * 0.6f).clip(Radius.sm))
        }
    }
}

/** The cast control. Always in the same place, always saying which TV is connected. */
@Composable
fun CastChip(state: CastConnectionState, onClick: () -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
    val c = Nova.colors
    val connected = state is CastConnectionState.Connected
    val busy = state.isBusy
    val bg by animateColorAsState(if (connected) c.ice.copy(alpha = 0.16f) else c.surfaceRaised, tween(Motion.BASE), label = "castBg")
    val fg by animateColorAsState(if (connected) c.ice else c.text, tween(Motion.BASE), label = "castFg")
    val name = state.deviceNameOrNull
    val description = when (state) {
        is CastConnectionState.Connected -> "Verbunden mit ${state.deviceName}. Tippen zum Verwalten."
        is CastConnectionState.Connecting -> "Verbinde mit ${state.deviceName}"
        is CastConnectionState.Reconnecting -> "Verbindung zu ${state.deviceName} wird wiederhergestellt"
        is CastConnectionState.Disconnecting -> "Trenne von ${state.deviceName}"
        is CastConnectionState.Unavailable -> "Cast nicht verfügbar"
        is CastConnectionState.Disconnected -> "Mit Fernseher verbinden"
    }
    Row(
        modifier = modifier
            .heightIn(min = Size.touch)
            .clip(Radius.pill)
            .background(bg)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description; stateDescription = if (connected) "verbunden" else "nicht verbunden" }
            .padding(horizontal = if (compact && name == null) Space.sm else Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = fg, strokeWidth = 2.dp)
        else Icon(if (connected) Icons.Rounded.CastConnected else Icons.Rounded.Cast, null, tint = fg, modifier = Modifier.size(22.dp))
        if (name != null && !compact) {
            Spacer(Modifier.width(Space.xs))
            Text(name, style = Nova.type.label, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 132.dp))
        }
    }
}

@Composable
fun NovaTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leading: (@Composable RowScope.() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    singleLine: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Done,
    onImeAction: (() -> Unit)? = null,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val c = Nova.colors
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        singleLine = singleLine,
        textStyle = Nova.type.body.copy(color = c.text),
        cursorBrush = SolidColor(c.accent),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onAny = { onImeAction?.invoke() }),
        interactionSource = interactionSource,
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = Size.touch).clip(Radius.md).background(c.surfaceRaised).padding(horizontal = Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leading?.invoke(this)
                Box(Modifier.weight(1f).padding(horizontal = Space.xxs, vertical = Space.sm)) {
                    if (value.isEmpty()) Text(placeholder, style = Nova.type.body, color = c.textFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
                trailing?.invoke(this)
            }
        },
    )
}

/** One row of a list: leading visual, two lines of text, trailing actions. */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    titleColor: Color = Nova.colors.text,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 64.dp)
            .padding(start = Space.page, end = Space.xs, top = Space.xs, bottom = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(Space.sm))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = Nova.type.bodyStrong, color = titleColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = Nova.type.caption, color = Nova.colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) trailing() else Spacer(Modifier.width(Space.sm))
    }
}

/** Banner for something that went wrong, with what to do about it. */
@Composable
fun NoticeBanner(
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    tone: Color = Nova.colors.danger,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(
        modifier.fillMaxWidth().clip(Radius.lg).background(tone.copy(alpha = 0.12f)).border(1.dp, tone.copy(alpha = 0.35f), Radius.lg).padding(Space.md),
    ) {
        Text(title, style = Nova.type.bodyStrong, color = tone)
        Spacer(Modifier.height(Space.xxs))
        Text(text, style = Nova.type.body, color = Nova.colors.text)
        Row(Modifier.padding(top = Space.sm), horizontalArrangement = Arrangement.spacedBy(Space.xs), content = actions)
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit, destructive: Boolean = false) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = Nova.type.title) },
        text = { Text(text, style = Nova.type.body, color = Nova.colors.textMuted) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirmLabel, color = if (destructive) Nova.colors.danger else Nova.colors.accent, style = Nova.type.label) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen", color = Nova.colors.textMuted, style = Nova.type.label) } },
        containerColor = Nova.colors.surfaceRaised,
        shape = Radius.xl,
    )
}

/** One or two text inputs in a dialog: naming things, adding a URL. */
@Composable
fun InputDialog(
    title: String,
    confirmLabel: String,
    firstLabel: String,
    onConfirm: (String, String) -> Unit,
    onDismiss: () -> Unit,
    initialFirst: String = "",
    secondLabel: String? = null,
    initialSecond: String = "",
    firstKeyboard: KeyboardType = KeyboardType.Text,
    validate: (String) -> Boolean = { it.isNotBlank() },
) {
    var first by remember { mutableStateOf(initialFirst) }
    var second by remember { mutableStateOf(initialSecond) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = Nova.type.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                NovaTextField(first, { first = it }, firstLabel, keyboardType = firstKeyboard, imeAction = if (secondLabel == null) ImeAction.Done else ImeAction.Next)
                if (secondLabel != null) NovaTextField(second, { second = it }, secondLabel)
            }
        },
        confirmButton = {
            TextButton(enabled = validate(first), onClick = { onConfirm(first.trim(), second.trim()); onDismiss() }) {
                Text(confirmLabel, style = Nova.type.label, color = if (validate(first)) Nova.colors.accent else Nova.colors.textFaint)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen", color = Nova.colors.textMuted, style = Nova.type.label) } },
        containerColor = Nova.colors.surfaceRaised,
        shape = Radius.xl,
    )
}

/** Subtle top-to-bottom wash behind page headers. */
@Composable
fun headerWash(): Brush = Brush.verticalGradient(listOf(Nova.colors.accentContainer.copy(alpha = if (Nova.colors.isDark) 0.45f else 0.6f), Nova.colors.bg))

/** Ripple-free click for decorative containers. */
@Composable
fun Modifier.quietClickable(onClick: () -> Unit): Modifier =
    clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)

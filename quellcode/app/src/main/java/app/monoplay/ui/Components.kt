package app.monoplay.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.monoplay.AppViewModel
import app.monoplay.data.Category
import app.monoplay.data.MediaItemInfo
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

/** Grundbaustein für alles Antippbare. Zeigt auf dem Fernseher deutlich, wo der Fokus steht. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Tap(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = LocalUi.current.shape,
    bg: Color = Color.Transparent,
    grow: Float = 1f,
    onLongClick: (() -> Unit)? = null,
    align: Alignment = Alignment.TopStart,
    onFocus: (() -> Unit)? = null,
    /** Form des Fokusrahmens, falls sie von [shape] abweicht. */
    ring: Shape = shape,
    content: @Composable BoxScope.(Boolean) -> Unit,
) {
    val ui = LocalUi.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    // Nur mit Fernbedienung und nur wo nötig animieren: in langen Listen zählt jede Zeile.
    val scale = if (ui.tv && grow != 1f) animateFloatAsState(if (focused && ui.animations) grow else 1f, label = "fokus") else null
    if (onFocus != null) LaunchedEffect(focused) { if (focused) onFocus() }
    Box(
        modifier
            .then(if (scale == null) Modifier else Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value })
            .clip(shape)
            .then(if (focused && bg == Color.Transparent) Modifier.background(ui.colors.raised) else if (bg != Color.Transparent) Modifier.background(bg) else Modifier)
            .then(if (focused) Modifier.border(2.dp, ui.colors.accent, ring) else Modifier)
            .combinedClickable(
                interactionSource = source,
                indication = LocalIndication.current,
                onLongClick = onLongClick,
                onClick = onClick,
            ),
        contentAlignment = align,
    ) { content(focused) }
}

/** Setzt den Fokus beim Erscheinen, aber nur auf dem Fernseher. */
@Composable
fun Modifier.focusFirst(active: Boolean = true): Modifier {
    val tv = LocalUi.current.tv
    if (!tv || !active) return this
    val r = remember { FocusRequester() }
    val has = remember { booleanArrayOf(false) }
    LaunchedEffect(Unit) {
        // Verschwindet der vorher gewählte Eintrag, springt der Fokus kurz woanders hin. Deshalb notfalls nachfassen.
        for (wait in longArrayOf(80, 60, 100, 160)) {
            delay(wait)
            if (!has[0]) runCatching { r.requestFocus() }
        }
    }
    return this.focusRequester(r).onFocusChanged { has[0] = it.hasFocus }
}

@Composable
fun Modifier.focusReturn(vm: AppViewModel, key: String): Modifier =
    focusFirst(remember(key) { vm.focusKey == key })

@Composable
fun Txt(
    text: String, style: TextStyle = Type.body, color: Color = LocalUi.current.colors.text,
    modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE, align: TextAlign? = null,
) = Text(text, modifier, color = color, style = style, maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = align)

/** Farbverläufe für die bunten Symbole. */
enum class Tint(val from: Long, val to: Long) {
    RED(0xFFFF7A59, 0xFFE8274B), VIOLET(0xFFA78BFA, 0xFF6D3BEF), TEAL(0xFF34D8B4, 0xFF0A8F9C),
    AMBER(0xFFFFC94D, 0xFFF08A12), BLUE(0xFF5CB8FF, 0xFF2563EB), PINK(0xFFFF8AC6, 0xFFDB2777),
    GREEN(0xFF74E08C, 0xFF17964A), SLATE(0xFF94A3B8, 0xFF475569),
}

@Composable
fun ColorIcon(icon: ImageVector, tint: Tint, size: Dp, label: String? = null, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(Brush.verticalGradient(listOf(Color(tint.from), Color(tint.to)))),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, Modifier.size(size * 0.62f), tint = Color.White) }
}

@Composable
fun IconBtn(
    icon: ImageVector, label: String, modifier: Modifier = Modifier, size: Dp = 46.dp, filled: Boolean = false,
    tint: Color = LocalUi.current.colors.text, onClick: () -> Unit,
) {
    val c = LocalUi.current.colors
    Tap(onClick, modifier.size(size), LocalUi.current.pill, if (filled) c.accent else Color.Transparent, 1.08f, align = Alignment.Center) {
        Icon(icon, label, Modifier.size(size * 0.52f), tint = if (filled) c.onAccent else tint)
    }
}

@Composable
fun Btn(
    text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, primary: Boolean = false,
    enabled: Boolean = true, onClick: () -> Unit,
) {
    val ui = LocalUi.current
    val c = ui.colors
    val fg = when { !enabled -> c.dim; primary -> c.onAccent; else -> c.text }
    Tap({ if (enabled) onClick() }, modifier, ui.pill, if (primary && enabled) c.accent else c.raised, 1.04f, align = Alignment.Center) { focused ->
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = fg)
            Txt(text + if (focused && primary && ui.tv) "  ›" else "", Type.item, fg, lines = 1)
        }
    }
}

@Composable
fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, icon: ImageVector? = null, count: Int = -1, onClick: () -> Unit) {
    val ui = LocalUi.current
    val c = ui.colors
    val fg = if (selected) c.onAccent else c.text
    Tap(onClick, modifier, ui.pill, if (selected) c.accent else c.surface, 1.05f) { focused ->
        Row(
            Modifier.padding(horizontal = 15.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(17.dp), tint = fg)
            Txt(text, Type.body, if (focused && !selected) c.accent else fg, lines = 1)
            if (count >= 0) Txt(count.toString(), Type.small, if (selected) c.onAccent.copy(alpha = 0.65f) else c.dim, lines = 1)
        }
    }
}

@Composable
fun Header(title: String, onBack: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = LocalUi.current.edge - 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        IconBtn(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück", onClick = onBack)
        Txt(title, Type.title, modifier = Modifier.weight(1f), lines = 1)
        trailing()
    }
}

/** Bild mit Ersatztext, solange nichts geladen ist. */
@Composable
fun Picture(url: String, name: String, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop, style: TextStyle = Type.small) {
    var ok by remember(url) { mutableStateOf(false) }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (!ok) Txt(name, style, LocalUi.current.colors.dim, Modifier.padding(8.dp), lines = 4, align = TextAlign.Center)
        if (url.isNotBlank()) AsyncImage(
            model = url, contentDescription = null, modifier = Modifier.fillMaxSize(),
            onSuccess = { ok = true }, onError = { ok = false }, contentScale = scale,
        )
    }
}

@Composable
fun Logo(url: String, name: String, width: Dp, height: Dp) {
    val ui = LocalUi.current
    Box(Modifier.size(width, height).clip(ui.small).background(ui.colors.raised)) {
        Picture(url, name.take(14), Modifier.fillMaxSize().padding(5.dp), ContentScale.Fit)
    }
}

@Composable
fun ProgressLine(progress: Float, modifier: Modifier = Modifier, height: Dp = 3.dp) {
    val c = LocalUi.current.colors
    Box(modifier.fillMaxWidth().height(height).clip(LocalUi.current.pill).background(c.text.copy(alpha = 0.18f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(c.accent))
    }
}

@Composable
fun Poster(
    title: String, image: String, rating: String, width: Dp?, modifier: Modifier = Modifier,
    favorite: Boolean = false, progress: Float = 0f, showTitle: Boolean = true, sub: String = "",
    isNew: Boolean = false, onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val ui = LocalUi.current
    Column(if (width != null) modifier.width(width) else modifier) {
        Tap(onClick, Modifier.fillMaxWidth().aspectRatio(2f / 3f), ui.shape, ui.colors.raised, 1.05f, onLongClick) {
            Picture(image, title, Modifier.fillMaxSize())
            if (rating.isNotEmpty()) Row(
                Modifier.align(Alignment.TopEnd).padding(6.dp).clip(ui.small).background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(Icons.Rounded.Star, null, Modifier.size(11.dp), tint = Color.White)
                Txt(rating, Type.small, Color.White)
            }
            if (favorite) Icon(
                Icons.Rounded.Favorite, "Favorit",
                Modifier.align(Alignment.TopStart).padding(8.dp).size(16.dp), tint = Color.White,
            )
            if (isNew && progress == 0f) NewBadge(Modifier.align(Alignment.BottomStart).padding(7.dp))
            if (progress > 0f) ProgressLine(progress, Modifier.align(Alignment.BottomCenter).padding(8.dp), 4.dp)
        }
        if (showTitle) Txt(title, Type.small, modifier = Modifier.padding(top = 7.dp, start = 2.dp), lines = 2)
        if (sub.isNotEmpty()) Txt(sub, Type.small, ui.colors.dim, Modifier.padding(start = 2.dp), lines = 1)
    }
}

/** Auf dem Handy von unten, auf Fernseher und Tablet als Leiste rechts. */
@Composable
fun Panel(title: String, onClose: () -> Unit, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val ui = LocalUi.current
    val c = ui.colors
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize(), contentAlignment = if (ui.wide) Alignment.CenterEnd else Alignment.BottomCenter) {
            // Fläche hinter dem Fenster schließt es. Auf dem TV nicht fokussierbar, dort gibt es die Zurück-Taste.
            if (!ui.tv) Tap(onClose, Modifier.fillMaxSize(), RectangleShape, Color.Black.copy(alpha = 0.01f)) {}
            Column(
                (if (ui.wide) Modifier.fillMaxHeight().width(420.dp).padding(16.dp)
                else Modifier.fillMaxWidth().heightIn(max = 620.dp).padding(10.dp).navigationBarsPadding())
                    .clip(ui.shape).background(c.surface).border(1.dp, c.line, ui.shape).padding(vertical = 18.dp),
            ) {
                Txt(title, Type.title, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp), lines = 2)
                Column(
                    if (scroll) Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 10.dp)
                    else Modifier.padding(horizontal = 10.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
fun PanelRow(
    text: String, sub: String = "", icon: ImageVector? = null, selected: Boolean = false,
    modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    val ui = LocalUi.current
    val c = ui.colors
    Tap(onClick, modifier.fillMaxWidth(), ui.small, if (selected) c.accent else Color.Transparent) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = if (selected) c.onAccent else c.text)
            Column(Modifier.weight(1f)) {
                Txt(text, Type.item, if (selected) c.onAccent else c.text, lines = 2)
                if (sub.isNotEmpty()) Txt(sub, Type.small, if (selected) c.onAccent.copy(alpha = 0.7f) else c.dim, lines = 3)
            }
        }
    }
}

@Composable
fun Field(
    value: String, label: String, modifier: Modifier = Modifier, password: Boolean = false,
    type: KeyboardType = KeyboardType.Text, action: ImeAction = ImeAction.Next, onDone: () -> Unit = {},
    onChange: (String) -> Unit,
) {
    val ui = LocalUi.current
    val c = ui.colors
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true, textStyle = Type.body,
        label = { Text(label) }, shape = ui.small,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = action),
        keyboardActions = KeyboardActions(
            onNext = { focus.moveFocus(FocusDirection.Down) },
            onDone = { focus.clearFocus(); onDone() },
            onSearch = { focus.clearFocus(); onDone() },
        ),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = c.accent, unfocusedBorderColor = c.line, cursorColor = c.accent,
            focusedLabelColor = c.accent, unfocusedLabelColor = c.dim,
            focusedContainerColor = c.surface, unfocusedContainerColor = c.surface,
            focusedTextColor = c.text, unfocusedTextColor = c.text,
        ),
        // Mit der Fernbedienung soll man hoch und runter aus dem Textfeld herauskommen.
        modifier = modifier.fillMaxWidth().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) false else when (e.key) {
                Key.DirectionDown -> focus.moveFocus(FocusDirection.Down)
                Key.DirectionUp -> focus.moveFocus(FocusDirection.Up)
                else -> false
            }
        },
    )
}

@Composable
fun Empty(title: String, text: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Column(
        modifier.fillMaxWidth().padding(36.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Txt(title, Type.title, align = TextAlign.Center)
        Txt(text, Type.body, LocalUi.current.colors.dim, align = TextAlign.Center)
        action()
    }
}

@Composable
fun NewBadge(modifier: Modifier = Modifier) = Txt(
    "NEU", Type.small, Color.White,
    modifier.clip(LocalUi.current.pill).background(Color(Tint.GREEN.to)).padding(horizontal = 7.dp, vertical = 2.dp),
)

@Composable
fun Spinner(text: String, modifier: Modifier = Modifier) {
    val c = LocalUi.current.colors
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        CircularProgressIndicator(Modifier.size(34.dp), color = c.accent, strokeWidth = 3.dp)
        if (text.isNotEmpty()) Txt(text, Type.body, c.dim)
    }
}

/** Ziffernfeld für die PIN, mit Fernbedienung bedienbar. */
@Composable
fun PinPanel(title: String, onClose: () -> Unit, onPin: (String) -> Boolean) {
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    Panel(title, onClose) {
        Txt(
            if (wrong) "Falsche PIN" else "●".repeat(pin.length).padEnd(4, '○'), Type.display,
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), align = TextAlign.Center,
        )
        listOf("123", "456", "789", "⌫0 ").forEachIndexed { r, row ->
            Row(Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEachIndexed { i, ch ->
                    if (ch == ' ') Spacer(Modifier.weight(1f)) else Btn(
                        ch.toString(), Modifier.weight(1f).focusFirst(r == 0 && i == 0),
                    ) {
                        wrong = false
                        if (ch == '⌫') pin = pin.dropLast(1) else if (pin.length < 4) {
                            pin += ch
                            if (pin.length == 4) { if (!onPin(pin)) { wrong = true }; pin = "" }
                        }
                    }
                }
            }
        }
    }
}

fun categoryName(list: List<Category>, item: MediaItemInfo) = list.firstOrNull { it.id == item.categoryId }?.name.orEmpty()

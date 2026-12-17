package com.yume.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.yume.app.engine.FontDownloads
import com.yume.app.engine.FontLang
import com.yume.app.engine.FontOffer
import com.yume.app.engine.TextFonts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** The group looked at last, kept while the app runs. */
private var lastLang: FontLang? = null

/** The group to open with: what the words are written in, else the last one, else the device's language. */
private fun firstLang(words: String): FontLang =
    FontLang.of(words) ?: lastLang ?: when (java.util.Locale.getDefault().language) {
        "ja" -> FontLang.Japanese
        "ko" -> FontLang.Korean
        "zh" -> FontLang.of("字") ?: FontLang.ChineseSimplified
        "ru", "uk", "be", "bg", "sr", "mk", "kk" -> FontLang.Cyrillic
        "el" -> FontLang.Greek
        "vi" -> FontLang.Vietnamese
        "ar", "fa", "ur" -> FontLang.Arabic
        "he", "iw" -> FontLang.Hebrew
        "th" -> FontLang.Thai
        "hi", "mr", "ne" -> FontLang.Hindi
        "bn" -> FontLang.Bengali
        "ta" -> FontLang.Tamil
        "te" -> FontLang.Telugu
        "kn" -> FontLang.Kannada
        "ml" -> FontLang.Malayalam
        "gu" -> FontLang.Gujarati
        "pa" -> FontLang.Punjabi
        "or" -> FontLang.Odia
        "si" -> FontLang.Sinhala
        "km" -> FontLang.Khmer
        "my" -> FontLang.Burmese
        "lo" -> FontLang.Lao
        "bo" -> FontLang.Tibetan
        else -> FontLang.Comic
    }

/** Free fonts by language: a tap fetches one and uses it. */
@Composable
internal fun FontBrowser(words: String, current: String, onPick: (String) -> Unit, onClose: () -> Unit) {
    var lang by rememberSaveable { mutableStateOf(firstLang(words)) }
    val status by FontDownloads.status.collectAsState()
    val arrived by FontDownloads.installed.collectAsState()
    var here by remember { mutableStateOf(TextFonts.imported().associate { it.label to it.id }) }
    // The font tapped last is used as soon as it is here.
    var wanted by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(arrived) {
        here = withContext(Dispatchers.IO) { TextFonts.imported().associate { it.label to it.id } }
        wanted?.let { w -> here[w]?.let { onPick(it); wanted = null } }
    }
    val list = rememberLazyListState()
    val tall = LocalConfiguration.current.screenHeightDp / (com.yume.app.data.AppSettings.uiScale * UI_SCALE_BASE)
    Dialog(onDismissRequest = onClose) {
        PanelCard(Modifier.widthIn(max = 460.dp).fillMaxWidth().heightIn(max = (tall * 0.86f).dp)) {
            PanelHeader("More fonts", onClose)
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // The group it opened with comes first, so it is in sight.
                val first = remember { lang }
                for (l in listOf(first) + FontLang.entries.filter { it != first }) ChoiceChip(l.label, l == lang) {
                    lang = l
                    lastLang = l
                }
            }
            val fonts = remember(lang) { lang.fonts }
            LaunchedEffect(lang) { list.scrollToItem(0) }
            LazyColumn(Modifier.weight(1f, fill = false), state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(fonts, key = { it.name }) { f ->
                    val id = here[f.name]
                    FontRow(f, lang, id, id != null && id == current, status[f.name]) {
                        if (id != null) { wanted = null; onPick(id) } else { wanted = f.name; FontDownloads.start(listOf(f)) }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            val missing = fonts.filter { it.name !in here }
            val running = status.values.any { it.error == null }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Free fonts from Google Fonts. Each downloads once, then works offline.",
                    style = MaterialTheme.typography.bodySmall, color = YumeColors.textDim, modifier = Modifier.weight(1f)
                )
                if (running) SmallButton("Stop") { wanted = null; FontDownloads.cancel() }
                else if (missing.size > 1) SmallButton("Get all ${missing.size} (${(missing.sumOf { it.bytes } / 1e6).roundToInt().coerceAtLeast(1)} MB)") {
                    FontDownloads.start(missing)
                }
            }
        }
    }
}

@Composable
private fun FontRow(f: FontOffer, lang: FontLang, id: String?, on: Boolean, status: FontDownloads.Status?, onClick: () -> Unit) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(14.dp)
    val picture by produceState<ImageBitmap?>(null, f, lang) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.assets.open(f.preview(lang)).use { BitmapFactory.decodeStream(it) }?.asImageBitmap() }.getOrNull()
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (on) YumeColors.accentSoft else YumeColors.panelAlt)
            .border(1.dp, if (on) YumeColors.accent else YumeColors.hairline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Box(Modifier.height(34.dp), contentAlignment = Alignment.CenterStart) {
                val p = picture
                if (p != null) Image(
                    p, lang.sample, Modifier.height(34.dp), alignment = Alignment.CenterStart,
                    contentScale = ContentScale.Fit, colorFilter = ColorFilter.tint(YumeColors.text)
                ) else if (id != null) {
                    val family = remember(id) { FontFamily(TextFonts.typeface(id)) }
                    Text(lang.sample, fontFamily = family, fontSize = 20.sp, color = YumeColors.text, maxLines = 1)
                }
            }
            Text(
                "${f.name} · ${f.note}", style = MaterialTheme.typography.bodySmall,
                color = YumeColors.textDim, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            status?.error?.let { Text("$it. Tap to try again.", style = MaterialTheme.typography.bodySmall, color = YumeColors.accent) }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            when {
                on -> "In use"
                id != null -> "Use"
                status != null && status.error == null -> status.part?.let { "${(it * 100).roundToInt()}%" } ?: "Waiting"
                else -> f.size
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (id != null || status != null) YumeColors.accent else YumeColors.textDim
        )
    }
}

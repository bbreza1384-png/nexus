package app.nexusvpn.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nexusvpn.R
import app.nexusvpn.design.Nexus
import app.nexusvpn.design.NexusIconButton
import app.nexusvpn.design.NexusIcons

/** Look of the app that can change while it is running. */
object Appearance {
    var dark by mutableStateOf(true)
}

/** Opens the three-line menu. */
internal val LocalOpenMenu = compositionLocalOf<() -> Unit> { {} }

/** Decorative artwork pinned to the top of a screen. Hidden in light mode, where it would be a dark slab. */
@Composable
internal fun TopArt(@DrawableRes art: Int, modifier: Modifier = Modifier) {
    if (!Nexus.palette.isDark) return
    Image(painterResource(art), contentDescription = null, modifier = modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
}

/** Menu button (or back arrow), then a large title and its subtitle. */
@Composable
internal fun ScreenHeader(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
) {
    val p = Nexus.palette
    val openMenu = LocalOpenMenu.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            NexusIconButton(
                icon = when {
                    onBack == null -> NexusIcons.Menu
                    rtl -> NexusIcons.ChevronRight
                    else -> NexusIcons.ChevronLeft
                },
                onClick = onBack ?: openMenu,
                tint = p.textPrimary,
                description = stringResource(if (onBack == null) R.string.cd_menu else R.string.cd_back),
                modifier = Modifier,
            )
            Box(Modifier.weight(1f))
            action?.invoke()
        }
        Column(Modifier.padding(start = 10.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp))
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
        }
    }
}

/** A scrolling screen with artwork behind its header. */
@Composable
internal fun Page(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    @DrawableRes art: Int = R.drawable.art_wave,
    action: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        TopArt(art)
        LazyColumn(
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp + LocalBottomBarPadding.current),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { ScreenHeader(title, subtitle, onBack, action) }
            content()
        }
    }
}

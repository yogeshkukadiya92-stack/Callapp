package com.callflow.app.ui.redesign

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.callflow.app.ui.permissions.missingCallPermissions
import com.callflow.app.ui.theme.Slate

val IncomingGreen = Color(0xFF22A447)
val OutgoingOrange = Color(0xFFF59E0B)
val MissedRed = Color(0xFFE5484D)

/** Large left-aligned page title used on every main tab. */
@Composable
fun PageHeader(title: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) = Row(
    modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    trailing()
}

/** ← Title [Excel] header for inner pages. */
@Composable
fun InnerHeader(title: String, onBack: () -> Unit, onExport: (() -> Unit)? = null, action: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    action()
    if (onExport != null) IconButton(onClick = onExport) { Icon(Icons.Outlined.TableChart, "Export to Excel", tint = IncomingGreen) }
}

/** Red banner shown on main tabs while call permissions are missing. */
@Composable
fun PermissionBanner(onFix: () -> Unit) {
    val missing = missingCallPermissions(LocalContext.current)
    if (missing.isEmpty()) return
    Surface(
        color = MaterialTheme.colorScheme.error,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clickable(onClick = onFix),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text("Some required permissions are missing. Please fix this for smooth functionality.", color = MaterialTheme.colorScheme.onError, style = MaterialTheme.typography.bodySmall)
            Text("Tap here", color = MaterialTheme.colorScheme.onError, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline)
        }
    }
}

/** Outlined pill used for Filter / Sort By / date chips. */
@Composable
fun PillChip(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, badge: Int = 0, filterIcon: Boolean = false, dropdown: Boolean = true, selected: Boolean = false) = Surface(
    onClick = onClick,
    shape = CircleShape,
    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = modifier.height(36.dp),
) {
    Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (filterIcon) Box {
            Icon(Icons.Outlined.FilterAlt, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurface)
            if (badge > 0) Box(Modifier.align(Alignment.TopEnd).size(13.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                Text(badge.toString(), color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelSmall.copy(fontSize = androidx.compose.ui.unit.TextUnit(8f, androidx.compose.ui.unit.TextUnitType.Sp)))
            }
        }
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        if (dropdown) Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(18.dp))
    }
}

/** Two-tab underline switcher (Summary | Analysis, Due | Scheduled | My Leads). */
@Composable
fun UnderlineTabs(tabs: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
    tabs.forEachIndexed { index, label ->
        Column(Modifier.weight(1f).clickable { onSelect(index) }.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, fontWeight = if (index == selected) FontWeight.Bold else FontWeight.Normal, color = if (index == selected) MaterialTheme.colorScheme.onSurface else Slate, style = MaterialTheme.typography.titleSmall, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Box(Modifier.size(6.dp).background(if (index == selected) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape))
        }
    }
}

/** Bottom sheet with a radio list, e.g. Select Duration or Sort By. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> RadioSheet(title: String, options: List<T>, selected: T, label: (T) -> String, onDismiss: () -> Unit, onSelect: (T) -> Unit, icon: ((T) -> ImageVector)? = null) =
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text(title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            options.forEach { option ->
                Row(Modifier.fillMaxWidth().clickable { onSelect(option) }.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    icon?.let { Icon(it(option), null, Modifier.size(20.dp), tint = Slate); Spacer(Modifier.width(12.dp)) }
                    Text(label(option), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    RadioButton(selected = option == selected, onClick = { onSelect(option) })
                }
            }
        }
    }

/** White rounded card with soft border, the base of every list item. */
@Composable
fun SoftCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) = Surface(
    modifier = modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    shape = RoundedCornerShape(18.dp),
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f)),
    shadowElevation = 2.dp,
) { content() }

/** Rounded tinted square behind an icon — the premium "badge" used on cards. */
@Composable
fun IconBadge(icon: ImageVector, tint: Color, size: androidx.compose.ui.unit.Dp = 36.dp) = Box(
    Modifier.size(size).background(tint.copy(alpha = .14f), RoundedCornerShape(11.dp)),
    contentAlignment = Alignment.Center,
) { Icon(icon, null, Modifier.size(size * .55f), tint = tint) }

/** Indigo → violet gradient card for headline numbers. */
@Composable
fun GradientHero(modifier: Modifier = Modifier, content: @Composable () -> Unit) = Box(
    modifier
        .background(
            androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF4F46E5), Color(0xFF7C3AED), Color(0xFFA855F7))),
            RoundedCornerShape(22.dp),
        )
) { content() }

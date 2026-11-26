package com.callflow.app.ui.theme

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.callflow.app.data.session.ThemeMode
import com.callflow.app.data.session.ThemePreferences

@Composable
fun AppearanceSettings() {
    val mode = rememberThemeMode()
    val context = LocalContext.current
    val preferences = remember(context.applicationContext) { ThemePreferences(context) }
    PremiumCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Appearance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Choose your app theme. Your choice is saved automatically.", color = Slate, style = MaterialTheme.typography.bodySmall)
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(ThemeMode.LIGHT, ThemeMode.DARK).forEach { option ->
                    val selected = option == mode
                    Surface(
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) Indigo else MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = { preferences.setMode(option) }).padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(if (option == ThemeMode.LIGHT) Icons.Outlined.LightMode else Icons.Outlined.DarkMode, null, tint = Indigo)
                            Column(Modifier.weight(1f)) {
                                Text(if (option == ThemeMode.LIGHT) "Light mode" else "Dark mode", fontWeight = FontWeight.SemiBold)
                                Text(if (option == ThemeMode.LIGHT) "Bright background, dark text" else "Dark background, light text", color = Slate, style = MaterialTheme.typography.bodySmall)
                            }
                            RadioButton(selected = selected, onClick = null)
                        }
                    }
                }
            }
        }
    }
}

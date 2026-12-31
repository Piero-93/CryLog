/*
 * CryLog — self-hosted baby monitor
 * Copyright (C) 2026 Piero Biagini
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <https://www.gnu.org/licenses/>.
 *
 * Additional permission under GNU GPL version 3 section 7
 *
 * If you modify this Program, or any covered work, by linking or combining it
 * with Google Play Services and the Firebase SDKs (or modified versions of
 * those libraries), the licensors of this Program grant you additional
 * permission to convey the resulting work. See LICENSE-EXCEPTION.txt.
 */


package it.biagini.crylog.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Text

/**
 * Le schede della barra in basso.
 *
 * Un enum condiviso fra i due ruoli: Parent Node e Nursery Node scelgono
 * quali mostrare, e "Impostazioni" è la stessa scheda per tutti e due.
 */
enum class AppTab(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    // Piena quando la scheda è scelta, a contorno quando no: l'indicatore
    // tonale da solo, su un telefono con poca luce, è facile da non vedere.
    LISTEN("Ascolta", Icons.Outlined.Hearing, Icons.Default.Hearing),
    MONITOR("Monitoraggio", Icons.Outlined.Mic, Icons.Default.Mic),
    ALERTS("Notifiche", Icons.Outlined.Notifications, Icons.Default.Notifications),
    EVENTS("Eventi", Icons.Outlined.History, Icons.Default.History),
    SETTINGS("Impostazioni", Icons.Outlined.Settings, Icons.Default.Settings),
}

/**
 * La barra di navigazione con il contenuto della scheda scelta.
 *
 * Niente navigation-compose: sono schede di pari livello, bastano uno stato e
 * un `when`. La scheda scelta si conserva con rememberSaveable, e ogni scheda
 * ha il suo contenitore di stato salvato: senza, uscire da una scheda ne
 * butterebbe via le sezioni aperte e i dialoghi, e tornarci la troverebbe
 * diversa da come era stata lasciata.
 *
 * Quello che vive più a lungo di una scheda (le scelte di ascolto, i permessi)
 * sta nella schermata che chiama questa funzione, non qui dentro.
 *
 * [badged] sono le schede con il puntino: dice "qui c'è qualcosa da fare"
 * senza dover aprire la scheda per scoprirlo.
 */
@Composable
fun AppScaffold(
    tabs: List<AppTab>,
    badged: Set<AppTab>,
    modifier: Modifier = Modifier,
    initialTab: AppTab = tabs.first(),
    content: @Composable (tab: AppTab, selectTab: (AppTab) -> Unit) -> Unit,
) {
    var selectedName by rememberSaveable { mutableStateOf(initialTab.name) }
    // Una scheda che non c'è più (cambio di ruolo con lo stato ripristinato)
    // riporta alla prima invece di mostrare una pagina vuota.
    val selected = tabs.firstOrNull { it.name == selectedName } ?: tabs.first()
    val holder = rememberSaveableStateHolder()

    Column(modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            holder.SaveableStateProvider(selected.name) {
                content(selected) { selectedName = it.name }
            }
        }

        // Gli inset in basso li gestisce la barra stessa, così il suo colore
        // arriva fino al bordo dello schermo: MainActivity non li mette per le
        // schermate con le schede.
        NavigationBar {
            tabs.forEach { tab ->
                NavigationBarItem(
                    selected = tab == selected,
                    onClick = { selectedName = tab.name },
                    icon = {
                        val icon = @Composable {
                            // Senza descrizione: l'etichetta c'è già, e TalkBack
                            // leggerebbe il nome della scheda due volte.
                            Icon(
                                imageVector = if (tab == selected) tab.selectedIcon else tab.icon,
                                contentDescription = null,
                            )
                        }
                        if (tab in badged) {
                            BadgedBox(
                                badge = {
                                    Badge(
                                        modifier = Modifier.semantics {
                                            contentDescription = "Da guardare"
                                        },
                                    )
                                },
                                content = { icon() },
                            )
                        } else {
                            icon()
                        }
                    },
                    // L'etichetta resta sempre visibile: l'icona da sola non
                    // dice abbastanza a chi usa l'app al buio e di fretta.
                    label = { Text(tab.label) },
                    alwaysShowLabel = true,
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    ),
                )
            }
        }
    }
}

/**
 * Il corpo di una scheda: colonna che scorre, con le distanze di sempre.
 *
 * Ogni scheda scorre per conto suo, perché la barra in basso deve restare ferma
 * mentre il contenuto non ci sta in altezza.
 */
@Composable
fun TabPage(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Space.Screen),
        verticalArrangement = Arrangement.spacedBy(Space.Section),
        content = content,
    )
}

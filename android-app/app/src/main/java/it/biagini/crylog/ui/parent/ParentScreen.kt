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


package it.biagini.crylog.ui.parent

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.biagini.crylog.MainViewModel
import it.biagini.crylog.UiState
import it.biagini.crylog.ui.canBeInstalled
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import it.biagini.crylog.core.ConnectionState
import it.biagini.crylog.core.Role
import it.biagini.crylog.parent.AlertState
import it.biagini.crylog.ui.NoticeCard
import it.biagini.crylog.ui.Space
import it.biagini.crylog.ui.AppScaffold
import it.biagini.crylog.ui.AppTab
import it.biagini.crylog.ui.EventsScreen
import it.biagini.crylog.ui.rememberIsMuted
import it.biagini.crylog.ui.settings.SettingsScreen
import it.biagini.crylog.ui.settings.rememberSystemChecks

private val PARENT_TABS = listOf(AppTab.LISTEN, AppTab.ALERTS, AppTab.EVENTS, AppTab.SETTINGS)

/**
 * La schermata del Parent Node: quattro schede e lo stato che le attraversa.
 *
 * Le scelte di ascolto, i permessi e le preferenze degli avvisi vivono qui e
 * non dentro le schede: una scheda esce dalla composizione quando se ne apre
 * un'altra, e chi stava parlando o ascoltando non deve perdere niente
 * passando a guardare gli eventi.
 */
@Composable
fun ParentScreen(
    viewModel: MainViewModel,
    state: UiState.Session,
    onReconnect: () -> Unit,
    onChangeRole: () -> Unit,
    onUnpair: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var wantVideo by rememberSaveable { mutableStateOf(false) }
    var wantTalkBack by rememberSaveable { mutableStateOf(false) }
    var talking by rememberSaveable { mutableStateOf(false) }
    var continuous by rememberSaveable { mutableStateOf(viewModel.continuousListening) }
    var vibrate by rememberSaveable { mutableStateOf(viewModel.vibrateOnAlert) }
    var flash by rememberSaveable { mutableStateOf(viewModel.flashOnAlert) }
    var insist by rememberSaveable { mutableStateOf(viewModel.insistOnAlert) }

    // Il Parent Node non ha mai avuto bisogno del microfono: il permesso si
    // chiede solo a chi sceglie di poter rispondere.
    val context = LocalContext.current
    // Il Parent Node non chiedeva mai POST_NOTIFICATIONS: lo chiedeva solo la
    // schermata del Nursery. Su un telefono nato Parent gli avvisi sarebbero
    // stati soppressi in silenzio — proprio sul dispositivo che esiste per
    // riceverli.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val notifyLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { }
        LaunchedEffect(Unit) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    var micGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> micGranted = granted; wantTalkBack = granted }

    val checks = rememberSystemChecks()
    val update by viewModel.update.collectAsStateWithLifecycle()
    val mutedUntil by viewModel.alertsMutedUntil.collectAsStateWithLifecycle()
    val muted = rememberIsMuted(mutedUntil)


    // Il puntino dice "qui c'è qualcosa da fare": un aggiornamento da
    // installare o una cosa di sistema da sistemare.
    val needsAttention = update.canBeInstalled || checks.needsAttention(Role.PARENT, continuous)

    // Un avviso partito mentre l'app è già aperta non ha una notifica da
    // scartare sotto gli occhi: senza questo comando l'unico modo di zittirlo
    // era aspettare il tetto dei cinque minuti. Sta sopra le schede perché
    // deve potersi zittire da qualunque scheda, non solo dalla prima.
    val alerting by AlertState.active.collectAsStateWithLifecycle()

    // Il puntino su Ascolta copre quello che altre schede non dicono: un
    // avviso in corso e l'Hub non raggiungibile, che lì ha il suo banner.
    val listenBadge = alerting || state.connection !is ConnectionState.Connected
    val badged = buildSet {
        if (needsAttention) add(AppTab.SETTINGS)
        if (listenBadge) add(AppTab.LISTEN)
    }

    Column(modifier.fillMaxSize()) {
        if (alerting) {
            NoticeCard(
                text = "Avviso in corso.",
                severe = true,
                modifier = Modifier.padding(horizontal = Space.Screen).padding(top = Space.Item),
            ) {
                FilledTonalButton(onClick = viewModel::silenceAlert) { Text("Silenzia") }
            }
        }

        AppScaffold(
            tabs = PARENT_TABS,
            badged = badged,
            modifier = Modifier.weight(1f),
        ) { tab, selectTab ->
            when (tab) {
                AppTab.LISTEN -> ListenTab(
                    viewModel = viewModel,
                    state = state,
                    onReconnect = onReconnect,
                    checks = checks,
                    muted = muted,
                    mutedUntil = mutedUntil,
                    onOpenAlerts = { selectTab(AppTab.ALERTS) },
                    onOpenSettings = { selectTab(AppTab.SETTINGS) },
                    continuous = continuous,
                    onContinuousChange = { on ->
                        continuous = on
                        viewModel.setContinuousListening(on)
                    },
                    wantVideo = wantVideo,
                    onWantVideoChange = { wantVideo = it },
                    wantTalkBack = wantTalkBack,
                    onWantTalkBackChange = { wanted ->
                        if (!wanted) {
                            wantTalkBack = false
                        } else if (micGranted) {
                            wantTalkBack = true
                        } else {
                            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    talking = talking,
                    onTalkingChange = { on -> talking = on; viewModel.setTalking(on) },
                    onStop = { talking = false; viewModel.stopListening() },
                )

                AppTab.ALERTS -> NotificationsTab(
                    mutedUntil = mutedUntil,
                    onSnooze = viewModel::snoozeAlerts,
                    onResume = viewModel::resumeAlerts,
                    vibrate = vibrate,
                    onVibrateChange = { vibrate = it; viewModel.setVibrate(it) },
                    flash = flash,
                    onFlashChange = { flash = it; viewModel.setFlash(it) },
                    insist = insist,
                    onInsistChange = { insist = it; viewModel.setInsist(it) },
                    onTest = viewModel::testAlert,
                )

                AppTab.EVENTS -> EventsScreen(state.events)

                AppTab.SETTINGS -> SettingsScreen(
                    checks = checks,
                    role = Role.PARENT,
                    continuousListening = continuous,
                    batteryNote = "Con l'ottimizzazione della batteria Android può interrompere " +
                        "l'ascolto continuo a schermo spento.",
                    update = update,
                    onInstallUpdate = viewModel::installUpdate,
                    updateWarning = null,
                    roleChangeWarning = null,
                    onChangeRole = onChangeRole,
                    unpairWarning = "Il dispositivo viene cancellato dall'Hub. Per ricollegarlo servirà " +
                        "un nuovo codice.",
                    onUnpair = onUnpair,
                )

                // Il Parent Node non ha la scheda del monitoraggio.
                AppTab.MONITOR -> Unit
            }
        }
    }
}

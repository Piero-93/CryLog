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

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * La palette di CryLog: una luce notturna calda.
 *
 * Il Parent Node si usa soprattutto al buio e fuori casa, quindi il tema scuro
 * è il caso principale: fondo antracite appena caldo, testo non bianco puro
 * per non abbagliare, un solo accento ambra per ciò che si tocca.
 *
 * Niente colori dinamici, che pure sarebbero gratis su Android 12 e piacciono.
 * In questa app il colore porta informazione: verde salvia vuol dire che
 * funziona, rosso morbido che nessuno sta ascoltando o che qualcosa va
 * sistemato, ambra (la stessa dell'accento, più scura) che serve un'occhiata.
 * Presi dallo sfondo del telefono quei significati cambiano da dispositivo a
 * dispositivo, e uno stato che non si riconosce a colpo d'occhio non serve a
 * niente.
 *
 * Il verde si usa solo per lo stato, mai come decorazione.
 */
private val LightColors = lightColorScheme(
    primary = Color(0xFF8A4F00),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDDB8),
    onPrimaryContainer = Color(0xFF2C1600),

    secondary = Color(0xFF6B5A45),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE0D0),
    onSecondaryContainer = Color(0xFF3B2F20),

    tertiary = Color(0xFF2F6B43),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFCBEBD2),
    onTertiaryContainer = Color(0xFF0B2E18),

    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFADBD6),
    onErrorContainer = Color(0xFF410E0B),

    background = Color(0xFFFBF6F0),
    onBackground = Color(0xFF2A2420),
    surface = Color(0xFFFBF6F0),
    onSurface = Color(0xFF2A2420),
    surfaceVariant = Color(0xFFEDE3D6),
    onSurfaceVariant = Color(0xFF675E54),

    // I livelli di contenitore danno profondità senza bordi: una casella dentro
    // una card dello stesso colore semplicemente sparirebbe. Qui sono tutti
    // "carta", un po' più scura a ogni gradino.
    surfaceContainerLowest = Color(0xFFFFFCF8),
    surfaceContainerLow = Color(0xFFF6EFE6),
    surfaceContainer = Color(0xFFF1E9DE),
    surfaceContainerHigh = Color(0xFFEBE2D6),
    surfaceContainerHighest = Color(0xFFE4DACD),
    surfaceBright = Color(0xFFFBF6F0),
    surfaceDim = Color(0xFFDDD3C6),

    outline = Color(0xFF857A6D),
    outlineVariant = Color(0xFFD9CEBF),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFF3B57A),
    onPrimary = Color(0xFF3B2200),
    primaryContainer = Color(0xFF4A3319),
    onPrimaryContainer = Color(0xFFFFDDB8),

    secondary = Color(0xFFCFC4B8),
    onSecondary = Color(0xFF2E2720),
    secondaryContainer = Color(0xFF30343F),
    onSecondaryContainer = Color(0xFFE0DAD4),

    tertiary = Color(0xFF8FD1A0),
    onTertiary = Color(0xFF0C3820),
    tertiaryContainer = Color(0xFF28402F),
    onTertiaryContainer = Color(0xFFC5EBCF),

    error = Color(0xFFF09A90),
    onError = Color(0xFF4A0F0A),
    errorContainer = Color(0xFF4D2623),
    onErrorContainer = Color(0xFFFFD9D4),

    background = Color(0xFF15171E),
    onBackground = Color(0xFFECE8E4),
    surface = Color(0xFF15171E),
    onSurface = Color(0xFFECE8E4),
    surfaceVariant = Color(0xFF30343F),
    onSurfaceVariant = Color(0xFF9A9AA5),

    surfaceContainerLowest = Color(0xFF101217),
    surfaceContainerLow = Color(0xFF1B1E26),
    surfaceContainer = Color(0xFF20232D),
    surfaceContainerHigh = Color(0xFF292D38),
    surfaceContainerHighest = Color(0xFF333745),
    surfaceBright = Color(0xFF383C49),
    surfaceDim = Color(0xFF15171E),

    outline = Color(0xFF7D7F8B),
    outlineVariant = Color(0xFF353947),
)

/**
 * L'ambra: il tono caldo dei rumori e di ciò che chiede attenzione senza
 * essere un guasto.
 *
 * Material 3 non ha un quarto colore di accento, e rosso e verde sono già
 * presi dai significati "non funziona" e "funziona". Un rumore in cameretta non
 * è né l'uno né l'altro: è una cosa da guardare, e l'ambra lo dice senza far
 * pensare a un errore. Le coppie sono scelte per tenere il contrasto del testo
 * sopra 4,5:1 in entrambi i temi.
 */
val ColorScheme.amberContainer: Color
    get() = if (background.luminance() > 0.5f) Color(0xFFFFE3B8) else Color(0xFF4B3A1D)

val ColorScheme.onAmberContainer: Color
    get() = if (background.luminance() > 0.5f) Color(0xFF3A2600) else Color(0xFFFFE0AE)

@Composable
fun CryLogTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        shapes = CryLogShapes,
        content = content,
    )
}

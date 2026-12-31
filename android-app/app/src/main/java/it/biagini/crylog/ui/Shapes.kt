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

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * La scala delle forme, una sola per tutta l'app.
 *
 * Prima ogni componente sceglieva il proprio raggio a mano e ne uscivano
 * cinque diversi sulla stessa schermata. Adesso i raggi sono tre e dipendono
 * da cosa è la cosa: i controlli piccoli (chip, campi, segmenti, il grafico)
 * 14dp, le card e i gruppi 24dp, e le azioni principali e le pillole di stato
 * sono a pillola; le icone nei badge sono cerchi.
 *
 * Le cinque taglie di Material puntano tutte a uno di quei due valori, perché
 * un componente di libreria che prende `extraLarge` o `medium` per conto suo
 * non possa tirare fuori un raggio fuori scala.
 */
val ControlRadius = 14.dp
val CardRadius = 24.dp

/** Pulsanti d'azione principali e pillole di stato. */
val PillShape = RoundedCornerShape(percent = 50)

val CryLogShapes = Shapes(
    extraSmall = RoundedCornerShape(ControlRadius),
    small = RoundedCornerShape(ControlRadius),
    medium = RoundedCornerShape(ControlRadius),
    large = RoundedCornerShape(CardRadius),
    extraLarge = RoundedCornerShape(CardRadius),
)

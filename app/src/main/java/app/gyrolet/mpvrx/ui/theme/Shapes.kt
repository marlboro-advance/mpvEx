/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * mpvRx expressive shape scale following Material 3 Expressive guidelines.
 * 8-level scale from 4dp (chips) to 48dp (high-emphasis expressive containers).
 */
val AppShapes =
  Shapes(
    extraSmall = AppShapeScale.extraSmall,
    small = AppShapeScale.small,
    medium = AppShapeScale.medium,
    large = AppShapeScale.large,
    largeIncreased = AppShapeScale.largeIncreased,
    extraLarge = AppShapeScale.extraLarge,
    extraLargeIncreased = AppShapeScale.extraLargeIncreased,
    extraExtraLarge = AppShapeScale.extraExtraLarge,
  )

/**
 * Expressive shape tokens for directional/asymmetric corner treatments.
 * These create visual directionality — a hallmark of M3 Expressive design.
 */
object AppShapeScale {
  val none = RoundedCornerShape(0.dp)
  val extraSmall = RoundedCornerShape(4.dp)
  val small = RoundedCornerShape(8.dp)
  val medium = RoundedCornerShape(12.dp)
  val large = RoundedCornerShape(16.dp)
  val largeIncreased = RoundedCornerShape(20.dp)
  val extraLarge = RoundedCornerShape(28.dp)
  val extraLargeIncreased = RoundedCornerShape(32.dp)
  val extraExtraLarge = RoundedCornerShape(48.dp)
  val full = RoundedCornerShape(50)
}

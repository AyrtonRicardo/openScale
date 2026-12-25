/*
 * openScale
 * Copyright (C) 2026 openScale contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.health.openscale.core.bluetooth.libs

import com.google.common.truth.Truth.assertThat
import com.health.openscale.core.bluetooth.libs.QnEightElectrodeLib.Segments
import org.junit.Test

/** Made-up people; the expected values are results of the GE app's library for a first weigh-in. */
class QnEightElectrodeLibTest {

    private fun check(
        isMale: Boolean, age: Int, heightCm: Float, weightKg: Float, fatPercent: Float,
        ohm20kHz: Segments, ohm100kHz: Segments, muscleKg: Segments, fatKg: Segments, visceralFat: Int,
    ) {
        fun Segments.list() = listOf(leftArm, rightArm, torso, leftLeg, rightLeg)
        val result = QnEightElectrodeLib.composition(
            weightKg, heightCm, age, isMale, fatPercent, ohm20kHz, ohm100kHz)!!
        result.muscleKg.list().zip(muscleKg.list()).forEach { (a, b) -> assertThat(a).isWithin(0.03f).of(b) }
        result.fatKg.list().zip(fatKg.list()).forEach { (a, b) -> assertThat(a).isWithin(0.03f).of(b) }
        val bmi = weightKg / (heightCm * heightCm) * 10000f
        assertThat(QnEightElectrodeLib.visceralFat(weightKg, bmi, fatPercent, isMale)).isEqualTo(visceralFat)
    }

    @Test
    fun `female with a normal BMI`() = check(
        isMale = false, age = 29, heightCm = 165f, weightKg = 57.50f, fatPercent = 21.8f,
        ohm20kHz = Segments(402.5f, 396.1f, 28.4f, 281.7f, 278.3f),
        ohm100kHz = Segments(357.8f, 351.9f, 24.9f, 246.6f, 243.2f),
        muscleKg = Segments(2.14f, 2.17f, 19.63f, 7.47f, 7.53f),
        fatKg = Segments(0.73f, 0.71f, 5.61f, 2.22f, 2.23f),
        visceralFat = 3,
    )

    @Test
    fun `lean male at the limit between two BMI ranges`() = check(
        isMale = true, age = 22, heightCm = 184f, weightKg = 64.00f, fatPercent = 8.1f,
        ohm20kHz = Segments(338.6f, 331.4f, 25.8f, 262.9f, 259.0f),
        ohm100kHz = Segments(300.7f, 294.0f, 22.3f, 232.1f, 229.4f),
        muscleKg = Segments(3.15f, 3.21f, 25.80f, 10.11f, 10.21f),
        fatKg = Segments(0.18f, 0.17f, 2.12f, 0.99f, 0.99f),
        visceralFat = 2,
    )

    @Test
    fun `obese female whose bone and torso muscle hit their limits`() = check(
        isMale = false, age = 55, heightCm = 160f, weightKg = 92.20f, fatPercent = 47.2f,
        ohm20kHz = Segments(330.2f, 338.9f, 22.7f, 228.4f, 233.0f),
        ohm100kHz = Segments(289.9f, 297.7f, 19.8f, 200.9f, 204.6f),
        muscleKg = Segments(2.85f, 2.79f, 23.38f, 7.76f, 7.73f),
        fatKg = Segments(3.61f, 3.76f, 22.57f, 5.70f, 5.70f),
        visceralFat = 17,
    )

    @Test
    fun `implausible torso resistance is pulled towards the expected one`() = check(
        isMale = true, age = 63, heightCm = 172f, weightKg = 82.90f, fatPercent = 26.1f,
        ohm20kHz = Segments(287.3f, 280.4f, 47.0f, 241.5f, 238.8f),
        ohm100kHz = Segments(253.0f, 247.1f, 41.2f, 212.6f, 210.5f),
        muscleKg = Segments(3.71f, 3.79f, 29.35f, 9.88f, 9.97f),
        fatKg = Segments(1.25f, 1.24f, 11.37f, 3.12f, 3.15f),
        visceralFat = 10,
    )

    @Test
    fun `no segments when a resistance is above 700 ohms`() {
        fun result(arm: Float) = QnEightElectrodeLib.composition(
            75f, 175f, 40, true, 18.5f,
            Segments(arm, 331.2f, 27.4f, 251.3f, 255.8f), Segments(290.1f, 296.4f, 23.6f, 222.0f, 224.9f))
        assertThat(result(700f)).isNotNull()
        assertThat(result(700.1f)).isNull()
    }
}

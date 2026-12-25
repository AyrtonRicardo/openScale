/*
 * openScale
 * Copyright (C) 2025 olie.xdev <olie.xdeveloper@googlemail.com>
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

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Result record (opcode 0xB1) of 8-electrode QN "VA" scales such as the GE CS 10 G with handlebar,
 * and an estimate of the segment masses, which the scale itself never sends.
 */
object QnEightElectrodeLib {

    /** One value per body segment, sides as the person on the scale sees them. */
    data class Segments(
        val leftArm: Float,
        val rightArm: Float,
        val torso: Float,
        val leftLeg: Float,
        val rightLeg: Float,
    ) {
        /** Mean of the left and right hand-to-foot path. */
        val wholeBodyPath: Float get() = (leftArm + rightArm + leftLeg + rightLeg) / 2f + torso
    }

    /** Resistances in ohms; null when the handlebar was not held. */
    data class Record(val weightKg: Float, val ohm20kHz: Segments?, val ohm100kHz: Segments?)

    data class Composition(val fatKg: Segments, val muscleKg: Segments)

    /**
     * [payload] is the record without header and checksum, little-endian: user index, weight
     * (0.01 kg), then a 20 kHz / 100 kHz pair (0.1 ohm) for each arm, each leg and the trunk.
     */
    fun parse(payload: ByteArray): Record? {
        if (payload.size < 23) return null
        fun u16(offset: Int) =
            (payload[offset].toInt() and 0xFF) or ((payload[offset + 1].toInt() and 0xFF) shl 8)

        // shortcut: first arm = right is inferred from how the GE app ranks both arms, confirm it
        // with a weigh-in where the difference between the arms is known.
        fun ohm(first: Int) = Segments(
            rightArm = u16(first) / 10f,
            leftArm = u16(first + 4) / 10f,
            leftLeg = u16(first + 8) / 10f,
            rightLeg = u16(first + 12) / 10f,
            torso = u16(first + 16) / 10f,
        ).takeIf { s -> listOf(s.leftArm, s.rightArm, s.torso, s.leftLeg, s.rightLeg).all { it > 0f } }

        val low = ohm(3)
        val high = ohm(5)
        val complete = low != null && high != null
        return Record(u16(1) / 100f, low.takeIf { complete }, high.takeIf { complete })
    }

    /**
     * Segment masses from the 100 kHz resistances and the whole-body fat percentage (above 0).
     *
     * Own power-law fit to results of the GE app's calculation for a single weigh-in, not a port
     * of it. For people not used for the fit the typical (RMS) error is 3 % or less for muscle;
     * for fat it is 7 % (arm), 9 % (torso) and 13 % (leg). The app's screen differs by a few more
     * percent because it smooths the resistances over earlier weigh-ins.
     * shortcut: above BMI 30 single torso fat values are off by up to 15 kg, refit for that range
     * if it matters.
     */
    fun composition(
        weightKg: Float, heightCm: Float, fatPercent: Float, isMale: Boolean, ohm: Segments
    ): Composition {
        val fatKg = weightKg * fatPercent / 100f
        // Height^2 / resistance: the usual stand-in for the conductive (lean) volume of a limb.
        fun index(resistance: Float) = heightCm * heightCm / resistance
        val arms = (index(ohm.leftArm) + index(ohm.rightArm)) / 2f
        val legs = (index(ohm.leftLeg) + index(ohm.rightLeg)) / 2f

        fun estimate(c: FloatArray) =
            exp(c[0] + c[1] * ln(weightKg - fatKg) + c[2] * ln(fatKg) + c[3] * ln(arms) + c[4] * ln(legs))

        fun segments(c: Array<FloatArray>, armSlope: Float, legSlope: Float): Segments {
            val arm = estimate(c[0])
            val leg = estimate(c[1])
            return Segments(
                leftArm = arm * (index(ohm.leftArm) / arms).pow(armSlope),
                rightArm = arm * (index(ohm.rightArm) / arms).pow(armSlope),
                torso = estimate(c[2]),
                leftLeg = leg * (index(ohm.leftLeg) / legs).pow(legSlope),
                rightLeg = leg * (index(ohm.rightLeg) / legs).pow(legSlope),
            )
        }

        return Composition(
            fatKg = segments(if (isMale) FAT_MALE else FAT_FEMALE, armSlope = -1.33f, legSlope = 0.25f),
            muscleKg = segments(if (isMale) MUSCLE_MALE else MUSCLE_FEMALE, armSlope = 0.83f, legSlope = 0.44f),
        )
    }

    /** Visceral fat rating as in the GE app, at most 1 off (own linear fit). */
    fun visceralFat(bmi: Float): Int = (0.923f * bmi - 15.71f).roundToInt().coerceAtLeast(1)

    /** Metabolic age. shortcut: linear in BMI, typically 2 years off the GE app's, at worst 10. */
    fun metabolicAge(bmi: Float, age: Int): Int = (age + 0.705f * bmi - 17.1f).roundToInt()

    // Rows: arm, leg, torso. Columns: constant, then the exponents of fat-free mass, fat mass, arm
    // index and leg index.
    private val MUSCLE_MALE = arrayOf(
        floatArrayOf(-3.1784f, 0.8400f, 0.0877f, 0.6254f, -0.4480f),
        floatArrayOf(-2.5097f, 1.0800f, -0.0348f, -0.2720f, 0.3537f),
        floatArrayOf(-0.1892f, 0.8981f, 0.0480f, 0.2724f, -0.3220f),
    )
    private val MUSCLE_FEMALE = arrayOf(
        floatArrayOf(-3.4152f, 1.0030f, 0.1503f, 0.4658f, -0.4355f),
        floatArrayOf(-2.9998f, 1.3041f, -0.0403f, -0.3787f, 0.3791f),
        floatArrayOf(-0.2456f, 1.1278f, 0.0552f, 0.0773f, -0.3271f),
    )
    private val FAT_MALE = arrayOf(
        floatArrayOf(-3.6628f, 0.6638f, 1.5190f, -0.9724f, 0.2426f),
        floatArrayOf(-1.5546f, -0.3953f, 0.7112f, -0.5728f, 0.9657f),
        floatArrayOf(-0.6375f, 0.2637f, 1.0665f, 0.4128f, -0.6563f),
    )
    private val FAT_FEMALE = arrayOf(
        floatArrayOf(-3.4265f, 0.3885f, 1.4434f, -0.5411f, 0.0568f),
        floatArrayOf(-2.9476f, 0.7334f, 0.6631f, -0.9984f, 0.7793f),
        floatArrayOf(0.3674f, -0.6737f, 1.1324f, 0.9200f, -0.6257f),
    )
}

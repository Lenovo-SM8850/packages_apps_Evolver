/*
 * SPDX-FileCopyrightText: 2026 kenway214
 * SPDX-License-Identifier: Apache-2.0
 */

package org.evolution.settings.fragments.lockscreen

import android.content.Context
import android.os.UserHandle
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.SoundEffectConstants
import android.view.View
import android.widget.Toast
import com.android.settings.R

object ClockUtils {

    /**
     * Applies a custom lock screen clock style.
     */
    @JvmStatic
    fun applyClockStyle(context: Context, clockStyle: Int) {
        Settings.Secure.putIntForUser(
            context.contentResolver,
            Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_STYLE,
            clockStyle,
            UserHandle.USER_CURRENT
        )
    }

    @JvmStatic
    fun showClockAppliedToast(context: Context, clockStyle: Int) {
        val name = clockNameForId(context, clockStyle) ?: return
        val appContext = context.applicationContext
        Toast.makeText(
            appContext,
            appContext.getString(R.string.lockscreen_custom_clock_applied, name),
            Toast.LENGTH_SHORT
        ).show()
    }

    @JvmStatic
    @JvmOverloads
    fun performClickFeedback(view: View, confirm: Boolean = false, playSound: Boolean = false) {
        if (playSound) view.playSoundEffect(SoundEffectConstants.CLICK)
        view.performHapticFeedback(
            if (confirm) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
        )
    }

    /**
     * A lockscreen clock style. The id is what gets stored in LOCK_SCREEN_CUSTOM_CLOCK_STYLE and is
     * the same id SystemUI's ClockStyle uses. It never changes and is never reused, so removing a
     * style retires its id instead of shifting the ones after it.
     *
     * Retired ids: 18 (Text clock, replaced by the Words clock plugin).
     */
    class ClockDef(val id: Int, val layout: Int)

    val CLOCKS: List<ClockDef> = listOf(
        ClockDef(0, R.layout.keyguard_clock_default),
        ClockDef(1, R.layout.keyguard_clock_oos),
        ClockDef(2, R.layout.keyguard_clock_oos2),
        ClockDef(3, R.layout.keyguard_clock_center),
        ClockDef(4, R.layout.keyguard_clock_simple),
        ClockDef(5, R.layout.keyguard_clock_miui),
        ClockDef(6, R.layout.keyguard_clock_ide),
        ClockDef(7, R.layout.keyguard_clock_moto),
        ClockDef(8, R.layout.keyguard_clock_stylish),
        ClockDef(9, R.layout.keyguard_clock_stylish2),
        ClockDef(10, R.layout.keyguard_clock_stylish3),
        ClockDef(11, R.layout.keyguard_clock_stylish4),
        ClockDef(12, R.layout.keyguard_clock_stylish5),
        ClockDef(13, R.layout.keyguard_clock_stylish6),
        ClockDef(14, R.layout.keyguard_clock_stylish7),
        ClockDef(15, R.layout.keyguard_clock_stylish8),
        ClockDef(16, R.layout.keyguard_clock_stylish9),
        ClockDef(17, R.layout.keyguard_clock_stylish10),
        ClockDef(19, R.layout.keyguard_clock_life),
        ClockDef(20, R.layout.keyguard_clock_a9),
        ClockDef(21, R.layout.keyguard_clock_nos1),
        ClockDef(22, R.layout.keyguard_clock_nos2),
        ClockDef(23, R.layout.keyguard_clock_num),
        ClockDef(24, R.layout.keyguard_clock_accent),
        ClockDef(25, R.layout.keyguard_clock_analog),
        ClockDef(26, R.layout.keyguard_clock_block),
        ClockDef(27, R.layout.keyguard_clock_bubble),
        ClockDef(28, R.layout.keyguard_clock_label),
        ClockDef(29, R.layout.keyguard_clock_ios),
        ClockDef(30, R.layout.keyguard_clock_taden),
        ClockDef(31, R.layout.keyguard_clock_mont),
        ClockDef(32, R.layout.keyguard_clock_encode),
        ClockDef(33, R.layout.keyguard_clock_nos3),
        ClockDef(34, R.layout.keyguard_anci_clock_outline),
        ClockDef(35, R.layout.keyguard_anci_clock_ovalium),
        ClockDef(36, R.layout.keyguard_anci_clock_rectangle),
        ClockDef(37, R.layout.keyguard_anci_clock_wallet),
        ClockDef(38, R.layout.keyguard_anci_clockdate_clavicula),
        ClockDef(39, R.layout.keyguard_anci_clockdate_kln),
        ClockDef(40, R.layout.keyguard_anci_clockdate_miring),
        ClockDef(41, R.layout.keyguard_anci_clockdate_scapula),
        ClockDef(42, R.layout.keyguard_anci_clockdate_sternum),
        ClockDef(43, R.layout.keyguard_sparkCircle),
        ClockDef(44, R.layout.keyguard_sparkList),
        ClockDef(45, R.layout.keyguard_clock_miui2),
        ClockDef(46, R.layout.keyguard_clock_ios2),
        ClockDef(47, R.layout.keyguard_clock_ios3),
        ClockDef(48, R.layout.keyguard_clock_ios4),
        ClockDef(49, R.layout.keyguard_clock_ios5),
        ClockDef(50, R.layout.keyguard_clock_ios6),
        ClockDef(51, R.layout.keyguard_clock_ios7),
        ClockDef(52, R.layout.keyguard_clock_ios8),
        ClockDef(53, R.layout.keyguard_clock_ios9),
        ClockDef(54, R.layout.keyguard_clock_ios10),
        ClockDef(55, R.layout.keyguard_clock_ios11),
        ClockDef(56, R.layout.keyguard_clock_ios12),
        ClockDef(57, R.layout.keyguard_clock_ios13),
        ClockDef(58, R.layout.keyguard_clock_ios14),
        ClockDef(59, R.layout.keyguard_clock_ios15),
        ClockDef(60, R.layout.keyguard_clock_ios16),
        ClockDef(61, R.layout.keyguard_clock_ios17),
        ClockDef(62, R.layout.keyguard_clock_ios18),
        ClockDef(63, R.layout.keyguard_clock_ios19),
        ClockDef(64, R.layout.keyguard_clock_big1),
        ClockDef(65, R.layout.keyguard_clock_big2),
        ClockDef(66, R.layout.keyguard_clock_big3),
        ClockDef(67, R.layout.keyguard_clock_big4),
        ClockDef(68, R.layout.keyguard_clock_sweet),
        ClockDef(69, R.layout.keyguard_clock_pixel),
        ClockDef(70, R.layout.keyguard_clock_samurai),
        ClockDef(71, R.layout.keyguard_clock_gateway),
        ClockDef(72, R.layout.keyguard_clock_tall),
        ClockDef(73, R.layout.keyguard_clock_gobold),
        ClockDef(74, R.layout.keyguard_clock_gobold2),
        ClockDef(75, R.layout.keyguard_clock_delirium),
        ClockDef(76, R.layout.keyguard_clock_deliriumdual),
        ClockDef(77, R.layout.keyguard_clock_skewrom),
        ClockDef(78, R.layout.keyguard_clock_skewrom2),
        ClockDef(79, R.layout.keyguard_clock_taller),
        ClockDef(80, R.layout.keyguard_clock_taller2),
        ClockDef(81, R.layout.keyguard_clock_taller3),
        ClockDef(82, R.layout.keyguard_clock_modak),
        ClockDef(83, R.layout.keyguard_clock_galada),
        ClockDef(84, R.layout.keyguard_clock_cos1),
        ClockDef(85, R.layout.keyguard_clock_cos2),
        ClockDef(86, R.layout.keyguard_clock_neu),
        ClockDef(87, R.layout.keyguard_clock_neu2),
        ClockDef(88, R.layout.keyguard_clock_neu3),
        ClockDef(89, R.layout.keyguard_clock_badeen),
        ClockDef(90, R.layout.keyguard_clock_space_age),
        ClockDef(91, R.layout.keyguard_clock_polyline),
        ClockDef(92, R.layout.keyguard_clock_oppo),
    )

    /** Position of the clock with this id in [CLOCKS], or -1 for an unknown or retired id. */
    @JvmStatic
    fun indexOfClock(id: Int): Int = CLOCKS.indexOfFirst { it.id == id }

    @JvmStatic
    fun clockNameForId(context: Context, id: Int): String? {
        if (indexOfClock(id) < 0) return null
        return context.resources.getStringArray(R.array.lockscreen_clock_style_names).getOrNull(id)
    }
}

package com.bruhascended.fitapp.ui.settings.cloud

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.PathShape
import androidx.core.graphics.PathParser
import kotlin.math.roundToInt

/**
 * Material icons for the Account & backup rows, drawn from their path data because res/drawable
 * has no cloud, account or info icon. Tinted with colorControlNormal, as the XML settings icons
 * (ic_settings_health and friends) are, so they sit in the same list without standing out.
 */
internal object CloudSettingsIcons {

    private const val VIEWPORT = 24f
    private const val SIZE_DP = 24

    /** Material "backup": a cloud with an upward arrow. */
    private const val BACKUP =
        "M19.35,10.04C18.67,6.59 15.64,4 12,4 9.11,4 6.6,5.64 5.35,8.04 2.34,8.36 0,10.91 0,14" +
            "c0,3.31 2.69,6 6,6h13c2.76,0 5,-2.24 5,-5 0,-2.64 -2.05,-4.78 -4.65,-4.96z" +
            "M14,13v4h-4v-4H7l5,-5 5,5h-3z"

    /** Material "account_circle". */
    private const val ACCOUNT =
        "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2z" +
            "M12,5c1.66,0 3,1.34 3,3s-1.34,3 -3,3 -3,-1.34 -3,-3 1.34,-3 3,-3z" +
            "M12,19.2c-2.5,0 -4.71,-1.28 -6,-3.22 0.03,-1.99 4,-3.08 6,-3.08 1.99,0 5.97,1.09 6,3.08" +
            " -1.29,1.94 -3.5,3.22 -6,3.22z"

    /** Material "info" (outlined). */
    private const val INFO =
        "M11,7h2v2h-2zM11,11h2v6h-2z" +
            "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2z" +
            "M12,20c-4.41,0 -8,-3.59 -8,-8s3.59,-8 8,-8 8,3.59 8,8 -3.59,8 -8,8z"

    fun backup(context: Context): Drawable = icon(context, BACKUP)

    fun account(context: Context): Drawable = icon(context, ACCOUNT)

    fun info(context: Context): Drawable = icon(context, INFO)

    private fun icon(context: Context, pathData: String): Drawable {
        val size = (SIZE_DP * context.resources.displayMetrics.density).roundToInt()
        val shape = PathShape(PathParser.createPathFromPathData(pathData), VIEWPORT, VIEWPORT)
        return ShapeDrawable(shape).apply {
            intrinsicWidth = size
            intrinsicHeight = size
            paint.color = Color.WHITE
            paint.isAntiAlias = true
            controlNormal(context)?.let { setTintList(it) }
        }
    }

    private fun controlNormal(context: Context): ColorStateList? {
        val attrs = context.obtainStyledAttributes(
            intArrayOf(androidx.appcompat.R.attr.colorControlNormal)
        )
        return try {
            attrs.getColorStateList(0)
        } finally {
            attrs.recycle()
        }
    }
}

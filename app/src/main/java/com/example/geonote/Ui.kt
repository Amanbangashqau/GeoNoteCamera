package com.example.geonote

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.util.TypedValue
import android.widget.ImageButton

val ACCENT = Color.rgb(15, 118, 110)
val AMBER = Color.rgb(251, 191, 36)

fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

/** Icon-only button; the label is read by screen readers and shown on long press. */
fun Context.iconButton(icon: Int, label: String, tint: Int = Color.WHITE, action: () -> Unit) =
    ImageButton(this).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(tint)
        contentDescription = label
        tooltipText = label
        val ripple = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)
        setBackgroundResource(ripple.resourceId)
        setPadding(dp(12), dp(12), dp(12), dp(12))
        setOnClickListener { action() }
    }

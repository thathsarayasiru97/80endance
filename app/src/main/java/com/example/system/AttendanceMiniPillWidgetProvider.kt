package com.example.system

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.DateUtils

/**
 * Lock-Screen Companion Widget (2×1 Mini Pill).
 * Ultra-compact 2×1 strip styled with Glance 1.2.0 Material You dynamic color tokens that shows
 * ONLY TWO THINGS:
 *   1. Your 80% Buffer (e.g., "+4 skips", "0 skips", or "-2d buffer" if below 80%)
 *   2. A single "✓" button for today (logs Present in 1 tap or indicates today is already logged)
 */
class AttendanceMiniPillWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (widgetId in appWidgetIds) {
            updateSingleMiniPillWidget(context, appWidgetManager, widgetId)
        }
    }

    companion object {
        fun refreshAll(context: Context) {
            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx) ?: return
            val component = ComponentName(appCtx, AttendanceMiniPillWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            for (id in ids) {
                updateSingleMiniPillWidget(appCtx, manager, id)
            }
        }

        /**
         * Formats the 80% buffer label for the 2×1 mini pill:
         * - Eligible with > 0 skips: "+4 skips" (or "+1 skip")
         * - Eligible with 0 skips: "0 skips"
         * - Below 80%: "-2d buffer"
         */
        internal fun formatMiniPillBufferLabel(snapshot: WidgetSnapshot): String {
            if (!snapshot.signedIn) return "Sign in"
            if (snapshot.totalCountedDays == 0) return "+0 skips"
            return when {
                snapshot.eligible && snapshot.safeSkipsRemaining == 1 -> "+1 skip"
                snapshot.eligible -> "+${snapshot.safeSkipsRemaining} skips"
                else -> "-${snapshot.daysNeededToRecover}d buffer"
            }
        }

        internal fun updateSingleMiniPillWidget(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int
        ) {
            val snapshot = AttendanceWidgetStore.load(context)
            val views = RemoteViews(context.packageName, R.layout.widget_attendance_mini_pill)

            // 1. Your 80% Buffer (+4 skips)
            val bufferText = formatMiniPillBufferLabel(snapshot)
            views.setTextViewText(R.id.mini_pill_buffer_text, bufferText)
            views.setTextColor(
                R.id.mini_pill_buffer_text,
                ContextCompat.getColor(context, R.color.widget_mini_pill_buffer_text)
            )

            // 2. Single ✓ button for today
            val todayIsWeekend = DateUtils.isWeekend(snapshot.todayDateKey)
            val todayIsNoSchool = !snapshot.todayNoSchoolTitle.isNullOrBlank()
            val todayAlreadyLogged = !snapshot.todayStatusLabel.isNullOrBlank()
            val isActionComplete = todayAlreadyLogged || todayIsWeekend || todayIsNoSchool

            views.setTextViewText(R.id.mini_pill_check_btn, "✓")
            views.setInt(
                R.id.mini_pill_check_btn,
                "setBackgroundResource",
                if (isActionComplete) {
                    R.drawable.widget_mini_pill_check_btn_done_bg
                } else {
                    R.drawable.widget_mini_pill_check_btn_bg
                }
            )

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPending = PendingIntent.getActivity(
                context,
                8600 + widgetId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.mini_pill_widget_root, openPending)

            if (snapshot.signedIn && !isActionComplete) {
                val quickYesIntent = Intent(context, DailyReminderReceiver::class.java).apply {
                    action = ReminderScheduler.ACTION_QUICK_YES
                    putExtra(ReminderScheduler.EXTRA_SOURCE, "mini_pill_widget")
                }
                val quickYesPending = PendingIntent.getBroadcast(
                    context,
                    8700 + widgetId,
                    quickYesIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.mini_pill_check_btn, quickYesPending)
            } else {
                views.setOnClickPendingIntent(R.id.mini_pill_check_btn, openPending)
            }

            manager.updateAppWidget(widgetId, views)
        }
    }
}

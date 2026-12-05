package com.youjin.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.Toast
import com.youjin.app.MainActivity
import com.youjin.app.R
import com.youjin.app.YoujinApp
import com.youjin.app.data.GoalRepository
import com.youjin.app.data.SettingsRepository
import com.youjin.app.domain.Goal
import com.youjin.app.domain.GoalStatus
import com.youjin.app.domain.WidgetQuickAction
import com.youjin.app.domain.quickActionFor
import com.youjin.app.domain.quickActionLabel
import com.youjin.app.domain.widgetProgressText
import com.youjin.app.domain.widgetSubtitleText
import com.youjin.app.util.Dates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 主屏小组件：展示一个目标（在 设置 → 桌面组件 里选择），按钮用于快速记录。
 *
 * 使用 RemoteViews 而非 Glance：不引入额外依赖，布局与点击行为都更可控。
 * 数据读写全部在 IO 线程完成，广播用 goAsync() 延长生命周期。
 */
class YoujinWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_RECORD -> runAsync { handleRecord(context, intent.getIntExtra(EXTRA_APP_WIDGET_ID, 0)) }
            ACTION_REFRESH -> runAsync { refreshAll(context) }
            AppWidgetManager.ACTION_APPWIDGET_UPDATE -> runAsync { refreshAll(context) }
            else -> super.onReceive(context, intent)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        // 框架的 UPDATE 广播由 onReceive 统一处理；这里直接刷新，兼容直接调用 onUpdate 的场景。
        runAsync { refreshAll(context) }
    }

    private fun runAsync(block: suspend () -> Unit) {
        val pending = goAsync()
        scope.launch {
            try {
                block()
            } finally {
                pending.finish()
            }
        }
    }

    // ---------- 数据 ----------

    private suspend fun currentGoal(context: Context): Goal? {
        val goalId = SettingsRepository(context).widgetGoalId.first() ?: return null
        return repository(context).getGoal(goalId)
    }

    private fun repository(context: Context): GoalRepository =
        (context.applicationContext as YoujinApp).container.goalRepository

    /** 刷新所有组件实例。 */
    private suspend fun refreshAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, YoujinWidgetProvider::class.java))
        if (ids.isEmpty()) return
        val goal = currentGoal(context)
        ids.forEach { id -> manager.updateAppWidget(id, buildViews(context, id, goal)) }
    }

    // ---------- 点击记录 ----------

    private suspend fun handleRecord(context: Context, appWidgetId: Int) {
        val goal = currentGoal(context)
        val action = quickActionFor(goal)
        val message = when (action) {
            WidgetQuickAction.ADD_ONE -> {
                val repo = repository(context)
                val unit = goal?.unit?.ifBlank { "次" } ?: "次"
                repo.addEntry(goal!!.id, delta = 1.0, occurDate = Dates.todayEpochDay(), note = null)
                "已记录 +1 $unit"
            }

            WidgetQuickAction.CHECK_IN -> {
                repository(context).checkIn(goal!!.id)
                "已打卡「${goal.name}」"
            }

            WidgetQuickAction.COMPLETE_STEP -> {
                val repo = repository(context)
                val step = repo.getSteps(goal!!.id).firstOrNull { !it.done }
                if (step != null) {
                    repo.toggleStep(step.id, true)
                    "已完成「${step.title}」"
                } else {
                    "没有待完成的步骤"
                }
            }

            WidgetQuickAction.OPEN_APP -> null
        }

        withContext(Dispatchers.Main) {
            if (message != null) {
                Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
            } else {
                openApp(context, goal?.id, settings = goal == null)
            }
        }
        refreshAll(context)
    }

    // ---------- 视图 ----------

    private fun buildViews(context: Context, appWidgetId: Int, goal: Goal?): RemoteViews {
        if (goal == null) return buildEmptyViews(context, appWidgetId)

        val views = RemoteViews(context.packageName, R.layout.youjin_widget)
        val action = quickActionFor(goal)
        val openSettings = action == WidgetQuickAction.OPEN_APP &&
            (goal.status != GoalStatus.ACTIVE && goal.status != GoalStatus.PAUSED)

        views.setTextViewText(R.id.widget_emoji, goal.iconEmoji())
        views.setTextViewText(R.id.widget_name, goal.name)
        views.setTextViewText(R.id.widget_subtitle, widgetSubtitleText(goal))
        views.setTextViewText(R.id.widget_progress_text, widgetProgressText(goal))
        views.setTextViewText(R.id.widget_percent, "${(goal.ratio * 100).toInt()}%")
        views.setProgressBar(R.id.widget_progress, PROGRESS_MAX, (goal.ratio * PROGRESS_MAX).toInt(), false)
        views.setTextViewText(R.id.widget_button, quickActionLabel(goal))

        // 标题区域：打开目标详情
        views.setOnClickPendingIntent(
            R.id.widget_content,
            activityIntent(context, appWidgetId + 100, goal.id, settings = false),
        )
        // 主按钮：可执行动作时发广播，否则打开 App
        views.setOnClickPendingIntent(
            R.id.widget_button,
            if (action == WidgetQuickAction.OPEN_APP) {
                activityIntent(context, appWidgetId + 200, goal.id, settings = openSettings)
            } else {
                recordIntent(context, appWidgetId)
            },
        )
        return views
    }

    private fun buildEmptyViews(context: Context, appWidgetId: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.youjin_widget_empty)
        views.setOnClickPendingIntent(
            R.id.widget_empty_root,
            activityIntent(context, appWidgetId + 300, goalId = null, settings = true),
        )
        views.setOnClickPendingIntent(
            R.id.widget_empty_button,
            activityIntent(context, appWidgetId + 400, goalId = null, settings = true),
        )
        return views
    }

    private fun recordIntent(context: Context, appWidgetId: Int): PendingIntent {
        val intent = Intent(context, YoujinWidgetProvider::class.java).apply {
            action = ACTION_RECORD
            putExtra(EXTRA_APP_WIDGET_ID, appWidgetId)
        }
        return PendingIntent.getBroadcast(
            context,
            appWidgetId + 200,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun activityIntent(
        context: Context,
        requestCode: Int,
        goalId: Long?,
        settings: Boolean,
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (goalId != null) putExtra(YoujinApp.EXTRA_GOAL_ID, goalId)
            if (settings) putExtra(YoujinApp.EXTRA_OPEN_SETTINGS, true)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private suspend fun openApp(context: Context, goalId: Long?, settings: Boolean) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (goalId != null) putExtra(YoujinApp.EXTRA_GOAL_ID, goalId)
            if (settings) putExtra(YoujinApp.EXTRA_OPEN_SETTINGS, true)
        }
        context.startActivity(intent)
    }

    companion object {
        const val ACTION_RECORD = "com.youjin.app.widget.RECORD"
        const val ACTION_REFRESH = "com.youjin.app.widget.REFRESH"
        private const val EXTRA_APP_WIDGET_ID = "app_widget_id"
        private const val PROGRESS_MAX = 1000

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** App 内数据变化后调用，让组件立即刷新。 */
        fun requestRefresh(context: Context) {
            val intent = Intent(context, YoujinWidgetProvider::class.java).apply {
                action = ACTION_REFRESH
            }
            context.sendBroadcast(intent)
        }
    }
}

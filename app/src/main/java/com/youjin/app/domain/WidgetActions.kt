package com.youjin.app.domain

import com.youjin.app.util.Dates
import com.youjin.app.util.formatNumber

/** 桌面组件主按钮要执行的动作（纯逻辑，便于单测）。 */
enum class WidgetQuickAction {
    /** 累计型：记录一次默认增量 */
    ADD_ONE,

    /** 打卡型：今天还没打卡 */
    CHECK_IN,

    /** 清单型：勾掉第一个未完成步骤 */
    COMPLETE_STEP,

    /** 没有可执行动作，或目标不可用：打开 App */
    OPEN_APP,
}

/**
 * 组件按钮的语义只取决于目标本身：
 * - 没有选目标 / 目标已归档完成 → 打开 App
 * - 打卡型：今天没打卡就打卡，打过了就打开详情
 * - 清单型：还有未完成步骤就完成一步
 * - 累计型：记录一次（默认 +1 单位）
 */
fun quickActionFor(goal: Goal?): WidgetQuickAction {
    if (goal == null) return WidgetQuickAction.OPEN_APP
    if (goal.status != GoalStatus.ACTIVE && goal.status != GoalStatus.PAUSED) {
        return WidgetQuickAction.OPEN_APP
    }
    return when (goal.type) {
        GoalType.CHECKIN ->
            if (goal.checkedToday()) WidgetQuickAction.OPEN_APP else WidgetQuickAction.CHECK_IN

        GoalType.CHECKLIST ->
            if (goal.stepsTotal > 0 && goal.currentValue >= goal.stepsTotal) {
                WidgetQuickAction.OPEN_APP
            } else {
                WidgetQuickAction.COMPLETE_STEP
            }

        GoalType.CUMULATIVE -> WidgetQuickAction.ADD_ONE
    }
}

/** 组件按钮文案。 */
fun quickActionLabel(goal: Goal?): String = when (quickActionFor(goal)) {
    WidgetQuickAction.ADD_ONE -> "＋ 记 1 ${goal?.unit?.ifBlank { "次" } ?: "次"}"
    WidgetQuickAction.CHECK_IN -> "打卡"
    WidgetQuickAction.COMPLETE_STEP -> "完成一步"
    WidgetQuickAction.OPEN_APP -> when {
        goal == null -> "选择目标"
        goal.type == GoalType.CHECKIN && goal.checkedToday() -> "今日已打卡"
        else -> "打开"
    }
}

/** 组件上的进度文字：12 / 30 公里、2 / 5 步、已打卡 8 / 30 天。 */
fun widgetProgressText(goal: Goal): String = when (goal.type) {
    GoalType.CUMULATIVE ->
        "${formatNumber(goal.currentValue)} / ${formatNumber(goal.targetValue)} ${goal.unit}"

    GoalType.CHECKLIST -> "${goal.currentValue.toInt()} / ${goal.stepsTotal} 步"

    GoalType.CHECKIN -> "已打卡 ${goal.currentValue.toInt()} / ${goal.targetValue.toInt()} 天"
}

/** 组件上的副标题：连续天数、完成比例或截止日期。 */
fun widgetSubtitleText(goal: Goal): String = when (goal.type) {
    GoalType.CHECKIN -> "连续 ${goal.checkinStreak} 天 · 最长 ${goal.checkinBestStreak} 天"

    GoalType.CHECKLIST -> "步骤清单 · 已完成 ${(goal.ratio * 100).toInt()}%"

    GoalType.CUMULATIVE -> {
        val percent = (goal.ratio * 100).toInt()
        val deadline = goal.deadline
        if (deadline != null) "截止 ${Dates.formatDay(deadline)} · ${percent}%" else "累计记录 · ${percent}%"
    }
}

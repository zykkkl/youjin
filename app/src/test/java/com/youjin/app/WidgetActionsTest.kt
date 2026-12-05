package com.youjin.app

import com.youjin.app.domain.Goal
import com.youjin.app.domain.GoalStatus
import com.youjin.app.domain.GoalType
import com.youjin.app.domain.WidgetQuickAction
import com.youjin.app.domain.quickActionFor
import com.youjin.app.domain.quickActionLabel
import com.youjin.app.domain.widgetProgressText
import com.youjin.app.util.Dates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 桌面组件按钮语义：只取决于目标类型与当天状态。 */
class WidgetActionsTest {

    private fun goal(
        type: GoalType,
        status: GoalStatus = GoalStatus.ACTIVE,
        unit: String = "次",
        current: Double = 0.0,
        target: Double = 10.0,
        stepsTotal: Int = 0,
        checkinDates: List<Long> = emptyList(),
    ) = Goal(
        id = 1L,
        name = "目标",
        type = type,
        category = null,
        status = status,
        unit = unit,
        targetValue = target,
        initialValue = 0.0,
        startDate = null,
        deadline = null,
        motivation = null,
        nextAction = null,
        pinned = false,
        pinOrder = 0,
        colorIndex = 0,
        iconIndex = 0,
        createdAt = 0L,
        updatedAt = 0L,
        completedAt = null,
        currentValue = current,
        ratio = 0.0,
        stepsTotal = stepsTotal,
        checkinDates = checkinDates,
    )

    @Test
    fun noGoalMeansOpenApp() {
        assertEquals(WidgetQuickAction.OPEN_APP, quickActionFor(null))
        assertEquals("选择目标", quickActionLabel(null))
    }

    @Test
    fun cumulativeGoalAddsOne() {
        val g = goal(GoalType.CUMULATIVE, unit = "公里")
        assertEquals(WidgetQuickAction.ADD_ONE, quickActionFor(g))
        assertTrue(quickActionLabel(g).contains("公里"))
    }

    @Test
    fun checkinGoalChecksInOnlyOncePerDay() {
        val notYet = goal(GoalType.CHECKIN)
        assertEquals(WidgetQuickAction.CHECK_IN, quickActionFor(notYet))

        val done = goal(GoalType.CHECKIN, checkinDates = listOf(Dates.todayEpochDay()))
        assertEquals(WidgetQuickAction.OPEN_APP, quickActionFor(done))
        assertEquals("今日已打卡", quickActionLabel(done))
    }

    @Test
    fun checklistGoalCompletesNextStepUntilNoneLeft() {
        val pending = goal(GoalType.CHECKLIST, current = 2.0, stepsTotal = 5)
        assertEquals(WidgetQuickAction.COMPLETE_STEP, quickActionFor(pending))

        val finished = goal(GoalType.CHECKLIST, current = 5.0, stepsTotal = 5)
        assertEquals(WidgetQuickAction.OPEN_APP, quickActionFor(finished))
    }

    @Test
    fun inactiveGoalOnlyOpensApp() {
        val archived = goal(GoalType.CUMULATIVE, status = GoalStatus.ARCHIVED)
        assertEquals(WidgetQuickAction.OPEN_APP, quickActionFor(archived))
    }

    @Test
    fun checkinProgressTextShowsDays() {
        val g = goal(GoalType.CHECKIN, current = 8.0, target = 30.0)
        assertTrue(widgetProgressText(g).contains("已打卡 8 / 30 天"))
    }
}

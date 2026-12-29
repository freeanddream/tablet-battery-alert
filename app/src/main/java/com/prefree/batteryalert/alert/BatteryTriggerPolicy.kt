package com.prefree.batteryalert.alert

/**
 * 태블릿 배터리가 기준(기본 15% 이하)에 도달했을 때 1회 발송하고,
 * 방치 시 10% / 5%에서 추가 재알림하며, 충전으로 (기준 + 5%) 이상 회복되면
 * 자동으로 다음 사이클을 위해 리셋하는 순수 정책 엔진.
 */
object BatteryTriggerPolicy {

    sealed class Decision {
        data object None : Decision()
        data object Reset : Decision()
        data class Trigger(val milestonePercent: Int, val isFollowUp: Boolean) : Decision()
    }

    fun evaluate(
        levelPercent: Int,
        isCharging: Boolean,
        thresholdPercent: Int,
        extraReminders: Boolean,
        lastNotifiedMilestone: Int?,
        recoveryMargin: Int = 5
    ): Decision {
        val threshold = thresholdPercent.coerceIn(5, 50)
        val resetLevel = (threshold + recoveryMargin).coerceAtMost(95)

        if (isCharging) {
            return if (levelPercent >= resetLevel && lastNotifiedMilestone != null) {
                Decision.Reset
            } else {
                Decision.None
            }
        }

        if (levelPercent >= resetLevel) {
            return if (lastNotifiedMilestone != null) Decision.Reset else Decision.None
        }

        if (levelPercent !in 1..threshold) {
            return Decision.None
        }

        if (lastNotifiedMilestone == null) {
            return Decision.Trigger(milestonePercent = threshold, isFollowUp = false)
        }

        if (extraReminders) {
            if (levelPercent <= 5 && lastNotifiedMilestone > 5) {
                return Decision.Trigger(milestonePercent = 5, isFollowUp = true)
            }
            if (levelPercent <= 10 && lastNotifiedMilestone > 10 && threshold > 10) {
                return Decision.Trigger(milestonePercent = 10, isFollowUp = true)
            }
        }

        return Decision.None
    }
}

package io.github.ryoko15.shukkinalarm.data

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * One severity level of one finding from the daily self-test.
 *
 * [BLOCKER] means an alarm will not ring, or will ring where it cannot be seen.
 * [ADVISORY] means it should still ring, but something makes it less certain.
 */
enum class HealthSeverity { BLOCKER, ADVISORY }

data class HealthFinding(
    val severity: HealthSeverity,
    val title: String,
    val fix: String,
)

/**
 * The result of one daily self-test.
 *
 * [probeDelivered] is the part that cannot be faked by reading a permission bit:
 * the checker arms a real alarm through the same `setAlarmClock` path the wake
 * alarms use and waits for it to come back. If the platform quietly stops
 * delivering them - which is exactly what an Android update could change - every
 * permission still reads "granted" and only this field goes false.
 *
 * null means the probe is still in flight. A report that stays null past its
 * timeout is treated as a failure, because a probe that never arrives is
 * indistinguishable from an alarm that would never ring.
 *
 * [alarmVolume] is null in reports saved before it was recorded.
 */
@Serializable
data class HealthReport(
    val checkedAtEpochMillis: Long,
    val notificationsPermitted: Boolean,
    val notificationsEnabled: Boolean,
    val alarmChannelEnabled: Boolean,
    val fullScreenIntent: Boolean,
    val exactAlarm: Boolean,
    val ignoringBatteryOptimizations: Boolean,
    val probeDelivered: Boolean? = null,
    val alarmVolume: AlarmVolumeLevel? = null,
) {
    val findings: List<HealthFinding>
        get() = buildList {
            if (probeDelivered == false) {
                add(
                    HealthFinding(
                        HealthSeverity.BLOCKER,
                        "テストアラームが発火しませんでした",
                        "OSがこのアプリのアラームを止めている可能性があります。" +
                            "電池の最適化を解除し、アプリを開き直してください。",
                    ),
                )
            }
            if (!exactAlarm) {
                add(
                    HealthFinding(
                        HealthSeverity.BLOCKER,
                        "正確なアラームが許可されていません",
                        "設定 → アプリ → 出勤アラーム → アラームとリマインダー を許可してください。",
                    ),
                )
            }
            if (!notificationsPermitted || !notificationsEnabled) {
                add(
                    HealthFinding(
                        HealthSeverity.BLOCKER,
                        "通知が許可されていません",
                        "通知が切れていると、鳴っていることに気づけません。設定で許可してください。",
                    ),
                )
            }
            if (!alarmChannelEnabled) {
                add(
                    HealthFinding(
                        HealthSeverity.BLOCKER,
                        "アラームの通知カテゴリがオフです",
                        "設定 → アプリ → 出勤アラーム → 通知 → アラーム をオンにしてください。",
                    ),
                )
            }
            if (!fullScreenIntent) {
                add(
                    HealthFinding(
                        HealthSeverity.BLOCKER,
                        "全画面通知が許可されていません",
                        "ロック画面に停止画面が出ません。設定で許可してください。",
                    ),
                )
            }
            alarmVolume?.let { volume ->
                when {
                    // It still "rings", but nobody wakes to it - the same outcome
                    // as not ringing at all.
                    volume.isAtMinimum -> add(
                        HealthFinding(
                            HealthSeverity.BLOCKER,
                            "アラームの音量が最小です（${volume.label}）",
                            "鳴っても聞こえません。端末の音量設定でアラームの音量を上げてください。",
                        ),
                    )
                    volume.isLow -> add(
                        HealthFinding(
                            HealthSeverity.ADVISORY,
                            "アラームの音量が小さくなっています（${volume.label}）",
                            "端末の音量設定でアラームの音量を上げてください。",
                        ),
                    )
                }
            }
            if (!ignoringBatteryOptimizations) {
                add(
                    HealthFinding(
                        HealthSeverity.ADVISORY,
                        "電池の最適化の対象になっています",
                        "鳴らなかったことがあるなら、最適化の対象から外してください。",
                    ),
                )
            }
        }

    val blockers: List<HealthFinding>
        get() = findings.filter { it.severity == HealthSeverity.BLOCKER }

    val advisories: List<HealthFinding>
        get() = findings.filter { it.severity == HealthSeverity.ADVISORY }

    /** Pending probes are not healthy yet - they are simply not known. */
    val isHealthy: Boolean get() = probeDelivered == true && blockers.isEmpty()

    val isPending: Boolean get() = probeDelivered == null

    val summary: String
        get() = when {
            isPending -> "確認中…"
            isHealthy && advisories.isEmpty() -> "アラームは正常に鳴らせます"
            isHealthy -> "鳴らせます（${advisories.size}件の注意）"
            else -> "アラームが鳴らない可能性があります"
        }

    /** One glyph for the verdict, shared by every place that shows it. */
    val icon: String
        get() = when {
            isHealthy -> "✅"
            isPending -> "…"
            else -> "⚠"
        }

    /** A failed check, as opposed to a passing or still-running one. */
    val isFailed: Boolean get() = !isHealthy && !isPending

    fun checkedAtLabel(zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(checkedAtEpochMillis).atZone(zone).format(CHECKED_AT)

    companion object {
        private val CHECKED_AT: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d(E) HH:mm")
    }
}

package kr.cheomdan.ai

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import java.time.Duration
import java.time.LocalDateTime

/** 새벽 2시가 지나고, 충전 중이고, 와이파이일 때 매일 공부를 한다. 안드로이드가 한 번에 10분까지만 허락해서 8분에 끊고 다음에 잇는다.
 * 부팅 자동 실행 권한은 쓰지 않는다. 휴대폰을 껐다 켜면 첨단 AI를 한 번 열 때 다시 예약된다. */
class Night : JobService() {
    private var running: JobParameters? = null
    override fun onStartJob(p: JobParameters): Boolean {
        val j = Home.ai(this); val main = Handler(Looper.getMainLooper())
        if (!j.dailyOn) return false
        running = p
        j.wake()
        j.daily(false, 8) { main.post {
            if (running === p) { running = null; if (Home.screen == null) j.rest(); jobFinished(p, false); plan(this, true) }
        } }
        return true
    }
    override fun onStopJob(p: JobParameters): Boolean { if (running?.jobId == p.jobId) { running = null; Home.ai(this).stop(); plan(this, true) }; return false }

    companion object {
        /** again: 방금 한 번 했으니 다음 날로 새로 잡는다. */
        fun plan(c: Context, again: Boolean = false) = runCatching {
            val s = c.getSystemService(JobScheduler::class.java)
            if (!again && s.getPendingJob(7) != null) return@runCatching
            val now = LocalDateTime.now(); var at = now.toLocalDate().atTime(2, 0); if (!at.isAfter(now)) at = at.plusDays(1)
            check(s.schedule(JobInfo.Builder(7, ComponentName(c, Night::class.java)).setMinimumLatency(Duration.between(now, at).toMillis()).setRequiresCharging(true).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).build()) == JobScheduler.RESULT_SUCCESS) { "연구 예약 등록 실패" }
        }
        fun cancel(c: Context) = c.getSystemService(JobScheduler::class.java).cancel(7)
    }
}

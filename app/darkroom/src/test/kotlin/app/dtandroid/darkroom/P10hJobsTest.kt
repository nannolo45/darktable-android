// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.ui.AiJobLine
import app.dtandroid.darkroom.ui.BgJob
import app.dtandroid.darkroom.ui.LplStrip
import app.dtandroid.darkroom.ui.LtDrag
import app.dtandroid.darkroom.ui.backgroundJobs
import app.dtandroid.darkroom.ui.jobsFraction
import app.dtandroid.darkroom.ui.jobsLine
import app.dtandroid.darkroom.ui.lplStatusParts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** P10h: the background jobs (which run, their words, the strip's line and bar), the swipe direction, the LPL status parts. */
class P10hJobsTest {
    @Test
    fun nothingRunsNothingShown() {
        assertEquals(emptyList<BgJob>(), backgroundJobs())
        assertNull(jobsLine(emptyList()))
        assertNull(jobsFraction(emptyList()))
        // ended jobs are left out
        val ended = backgroundJobs(export = ExportJob(ExportPhase.DONE, ExportTarget.DEVICE, total = 3, finished = 3),
            batch = LighttableBatch.Job("compress history", 4, done = 4, running = false))
        assertEquals(emptyList<BgJob>(), ended)
    }

    @Test
    fun anExportSeriesIsFirstWithItsStop() {
        var stopped = 0
        val jobs = backgroundJobs(
            export = ExportJob(ExportPhase.RUNNING, ExportTarget.DEVICE, total = 12, finished = 2, number = 3, fileName = "IMG_3.CR2"),
            onStopExport = { stopped++ },
            scanning = true,
        )
        assertEquals(2, jobs.size)
        assertEquals("exporting · photo 3 of 12", jobs[0].label)
        assertEquals(2f / 12f, jobs[0].fraction!!, 1e-4f)
        jobs[0].onStop!!()
        assertEquals(1, stopped)
        assertEquals("scanning folders…", jobs[1].label)
        assertNull("a scan has no known amount", jobs[1].fraction)
        assertNull("a scan cannot be stopped", jobs[1].onStop)
        assertEquals("exporting · photo 3 of 12 · + 1 more", jobsLine(jobs))
        assertEquals(2f / 12f, jobsFraction(jobs)!!, 1e-4f)
    }

    @Test
    fun oneExportedPhotoSaysItsName() {
        val j = backgroundJobs(export = ExportJob(ExportPhase.RUNNING, ExportTarget.SHARE, total = 1, fileName = "IMG_9.CR2", photoFraction = 0.5))
        assertEquals("exporting IMG_9.CR2", j.single().label)
        assertEquals(0.5f, j.single().fraction!!, 1e-4f)
    }

    @Test
    fun historyImportPasteCopyAiAndLpl() {
        val stops = ArrayList<String>()
        val jobs = backgroundJobs(
            batch = LighttableBatch.Job("compress history", 4, done = 1), onStopBatch = { stops += "batch" },
            importing = ImportJob.Job(10, done = 5), onStopImport = { stops += "import" },
            paste = CopyPaste.Job(3, done = 1, fileName = "IMG_2.CR2"), onStopPaste = { stops += "paste" },
            copying = "copying 4 files…",
            ai = listOf(AiJobLine(7, "raw denoise · A.CR2", "running", "tile 3 of 9", 0.3f), AiJobLine(8, "raw denoise · B.CR2", "waiting"),
                AiJobLine(9, "raw denoise · C.CR2", "done")),
            onStopAi = { stops += "ai $it" },
            lpl = LplStrip("↓ 3 of 12 from LPL", 0.25f),
        )
        assertEquals(listOf("compress history · photo 2 of 4", "import parameters · photo 6 of 10", "pasting the history · photo 2 of 3",
            "copying 4 files…", "raw denoise · A.CR2", "raw denoise · B.CR2", "↓ 3 of 12 from LPL"), jobs.map { it.label })
        assertEquals("tile 3 of 9", jobs[4].step)
        assertTrue(jobs.last().lpl)
        assertFalse(jobs.first().lpl)
        jobs.forEach { it.onStop?.invoke() }
        assertEquals(listOf("batch", "import", "paste", "ai 7", "ai 8"), stops)
    }

    @Test
    fun sidewaysIsMoreAcrossThanDown() {
        assertTrue(LtDrag.isSideways(30f, 10f))
        assertTrue(LtDrag.isSideways(-30f, 10f))
        assertFalse(LtDrag.isSideways(10f, 30f))
        assertFalse(LtDrag.isSideways(10f, -10f))
    }

    @Test
    fun lplStatusLeadsWithTheConnection() {
        assertEquals("connected" to listOf("this phone is \"Phone\"", "automatic sync is off", "20 photos not synced"),
            lplStatusParts("this phone is \"Phone\" · connected · automatic sync is off · 20 photos not synced"))
        assertEquals("server not set up" to emptyList<String>(), lplStatusParts("server not set up"))
    }
}

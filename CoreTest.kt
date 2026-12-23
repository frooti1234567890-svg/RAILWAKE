package com.railwake.core

import org.junit.Assert.*
import org.junit.Test

/** Simulated journeys on a synthetic straight 100 km line (test data only). */
class CoreTest {
    private val kmPerDeg = Geo.distanceKm(GeoPoint(10.0, 75.0), GeoPoint(11.0, 75.0))
    private fun at(km: Double) = GeoPoint(10.0 + km / kmPerDeg, 75.0)
    private fun st(id: String, km: Double) = Station(id, "Test $id", id, at(km))
    private val route = Route(
        "r", "Test line",
        listOf(Stop(st("A", 0.0), 0.0), Stop(st("B", 50.0), 50.0), Stop(st("C", 100.0), 100.0)),
        (0..100).map { TrackPoint(at(it.toDouble()), it.toDouble()) },
    )
    private val setting = AlarmSetting(AlarmMode.TIME, 30.0)
    private fun tracker(s: AlarmSetting = setting) = JourneyTracker(route, "A", "C", s, 0)

    /** Drives at [kmh] for [minutes] with a fix every 30 s; returns final (time, km). */
    private fun drive(t: JourneyTracker, from: Pair<Long, Double>, kmh: Double, minutes: Int): Pair<Long, Double> {
        var (time, km) = from
        repeat(minutes * 2) {
            time += 30_000; km += kmh / 120
            t.onFix(Fix(at(km), 10f, time, (kmh / 3.6).toFloat()), time)
            t.snapshot(time)
        }
        return time to km
    }

    @Test fun constantSpeed() {
        val t = tracker()
        val (now, _) = drive(t, 0L to 0.0, 80.0, 30)
        val s = t.snapshot(now)
        assertEquals(60.0, s.remainingKm, 0.5)
        assertEquals(45.0, s.etaMinutes!!, 1.0)
        assertEquals(Confidence.HIGH, s.confidence)
        assertEquals(Stage.NONE, s.stage)
    }

    @Test fun slowingRaisesEtaSpeedingLowersIt() {
        val t = tracker()
        val a = drive(t, 0L to 0.0, 80.0, 15)
        val before = t.snapshot(a.first).etaMinutes!!
        val b = drive(t, a, 30.0, 10)
        assertTrue(t.snapshot(b.first).etaMinutes!! > before - 10)
        val c = drive(t, b, 110.0, 10)
        assertTrue(t.snapshot(c.first).etaMinutes!! < 40)
    }

    @Test fun alarmStagesFireInOrderAndBeforeArrival() {
        val t = tracker()
        var pos = 0L to 0.0
        val firstKm = mutableMapOf<Stage, Double>()
        repeat(75) {
            pos = drive(t, pos, 80.0, 1)
            firstKm.putIfAbsent(t.stage, pos.second)
        }
        assertTrue(firstKm.getValue(Stage.GENTLE) < firstKm.getValue(Stage.WAKE))
        assertTrue(firstKm.getValue(Stage.WAKE) < firstKm.getValue(Stage.URGENT))
        assertTrue("30 min at 80 km/h is 40 km out", 100 - firstKm.getValue(Stage.GENTLE) >= 40)
    }

    @Test fun outerHaltDoesNotEscalate() {
        val t = tracker(AlarmSetting(AlarmMode.DISTANCE, 2.0))
        val a = drive(t, 0L to 0.0, 80.0, 72) // km 96
        val b = drive(t, a, 0.0, 10)
        val s = t.snapshot(b.first)
        assertEquals(Movement.OUTER_HALT, s.movement)
        assertEquals(Stage.NONE, s.stage)
    }

    @Test fun gpsLossExpandsUncertaintyAndStillAlarms() {
        val t = tracker()
        val (now, _) = drive(t, 0L to 0.0, 80.0, 30) // 60 km left
        val lost = t.snapshot(now + 15 * 60_000)
        assertEquals(Confidence.LOW, lost.confidence)
        assertEquals("position is not invented", 60.0, lost.remainingKm, 0.5)
        assertTrue(lost.earliestRemainingKm < 40)
        assertTrue(lost.stage >= Stage.GENTLE)
    }

    @Test fun gpsReturnsAfterTunnel() {
        val t = tracker()
        drive(t, 0L to 0.0, 80.0, 15) // km 20
        val later = drive(t, 25 * 60_000L to 33.3, 80.0, 1)
        val s = t.snapshot(later.first)
        assertEquals(34.6, s.km, 1.0)
        assertNotEquals(Confidence.LOW, s.confidence)
    }

    @Test fun deviationIsReported() {
        val t = tracker()
        var (now, _) = drive(t, 0L to 0.0, 80.0, 10)
        repeat(6) {
            now += 60_000
            t.onFix(Fix(GeoPoint(at(15.0 + it).lat, 75.1), 10f, now, 20f), now)
        }
        assertTrue(t.snapshot(now).offRoute)
        assertEquals(Confidence.LOW, t.snapshot(now).confidence)
    }

    @Test fun passingTheDestinationIsUrgent() {
        val t = tracker(AlarmSetting(AlarmMode.DISTANCE, 5.0))
        val short = Route("r", "x", route.stops, route.geometry + TrackPoint(at(110.0), 110.0))
        val j = JourneyTracker(short, "A", "B", setting, 0)
        val (now, _) = drive(j, 0L to 0.0, 80.0, 45) // km 60, destination km 50
        assertTrue(j.snapshot(now).passedDestination)
        assertEquals(Stage.URGENT, j.stage)
        assertEquals(Stage.NONE, t.stage)
    }

    @Test fun filterRejectsBadReadings() {
        val f = LocationFilter()
        assertTrue(f.accept(Fix(at(0.0), 10f, 1000), 1000))
        assertFalse(f.accept(Fix(at(50.0), 10f, 2000), 2000))
        assertFalse(f.accept(Fix(at(0.1), 900f, 3000), 3000))
        assertFalse(f.accept(Fix(at(0.1), 10f, 4000), 100_000))
    }

    @Test fun backupAlarmNeverMovesLaterOnUncertainData() {
        assertEquals(500_000, AlarmPolicy.backupTime(900_000, 500_000, Confidence.LOW, 0))
        assertEquals(900_000, AlarmPolicy.backupTime(900_000, 1_500_000, Confidence.LOW, 0))
        assertEquals(1_500_000, AlarmPolicy.backupTime(900_000, 1_500_000, Confidence.HIGH, 0))
    }

    @Test fun snoozeAndEscalation() {
        assertTrue(AlarmPolicy.canSnooze(Stage.GENTLE, 30.0, 5))
        assertFalse(AlarmPolicy.canSnooze(Stage.URGENT, 30.0, 1))
        assertFalse(AlarmPolicy.canSnooze(Stage.WAKE, 7.0, 3))
        assertEquals(Stage.WAKE, AlarmPolicy.escalateIfIgnored(Stage.GENTLE, 130_000))
    }

    @Test fun validatorCatchesBadData() {
        val s = listOf(st("A", 0.0), st("B", 50.0))
        val good = DataPack("p", "P", "1", "test", s,
            listOf(PackRoute("r", "R", listOf(PackStop("A", 0.0), PackStop("B", 51.0)), emptyList())))
        assertEquals(emptyList<String>(), PackValidator.validate(good))
        val bad = good.copy(routes = listOf(PackRoute("r", "R", listOf(PackStop("A", 0.0), PackStop("B", 10.0), PackStop("Z", 5.0)), emptyList())))
        assertEquals(3, PackValidator.validate(bad).size)
    }
}

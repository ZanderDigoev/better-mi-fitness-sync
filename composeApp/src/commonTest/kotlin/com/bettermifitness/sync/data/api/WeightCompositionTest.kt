package com.bettermifitness.sync.data.api

import com.bettermifitness.sync.data.parse.MiFitnessParsers
import com.bettermifitness.sync.data.parse.RawFitnessEntry
import com.bettermifitness.sync.health.HealthDataNormalizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WeightCompositionTest {
    @Test
    fun miReadbackKeepsKilogramsAndPercentageSeparate() {
        val timestamp = 1_700_000_000L
        val rateOnly = RawFitnessEntry(time = timestamp, value = """{"weight":80,"muscle_rate":75,"bone_mass":4}""")
        val parsed = MiFitnessParsers.parseWeightMeasurements(listOf(rateOnly))
        val measurement = HealthDataNormalizer.normalizeWeight(parsed, nowEpochSeconds = timestamp).single()

        assertNull(measurement.muscleMassKg)
        assertEquals(75.0, measurement.musclePercent)
        assertEquals(MiMuscleValues(60.0, 75.0), measurement.reportedMuscleValues())
        assertEquals(64.0, measurement.leanMassForHealth())
    }

    @Test
    fun derivesSoftLeanMassAndRateFromWeightFatAndBone() {
        val measurement = WeightMeasurement(
            timestamp = 1_700_000_000L,
            weightKg = 80.0,
            bodyFatPercent = 20.0,
            boneMassKg = 4.0,
        )

        val muscle = requireNotNull(measurement.muscleValuesForMi())
        assertEquals(60.0, muscle.massKg, 1e-9)
        assertEquals(75.0, muscle.percent, 1e-9)
    }

    @Test
    fun derivesFromMeasuredLeanMassBeforeEstimatingFromFat() {
        val measurement = WeightMeasurement(1, 80.0, bodyFatPercent = 20.0, boneMassKg = 3.0, leanBodyMassKg = 60.0)
        assertEquals(57.0, measurement.muscleValuesForMi()?.massKg)
        assertEquals(60.0, measurement.copy(boneMassKg = null).muscleValuesForMi()?.massKg)
    }

    @Test
    fun doesNotDeriveFromInvalidOrIncompleteComposition() {
        val measurement = WeightMeasurement(1, 80.0, bodyFatPercent = 20.0, boneMassKg = 4.0)
        for (invalid in listOf(
            measurement.copy(weightKg = 0.0),
            measurement.copy(weightKg = Double.POSITIVE_INFINITY),
            measurement.copy(bodyFatPercent = null),
            measurement.copy(bodyFatPercent = Double.NaN),
            measurement.copy(boneMassKg = null),
            measurement.copy(boneMassKg = 90.0),
            measurement.copy(bodyFatPercent = 70.0),
            measurement.copy(bodyFatPercent = 1.0, boneMassKg = 0.1),
        )) {
            assertNull(invalid.muscleValuesForMi())
        }
    }

    @Test
    fun backfillKeepsTheMiSampleIdentityAndReportedMuscle() {
        val mi = WeightMeasurement(1, 80.0, muscleMassKg = 50.0, boneMassKg = 3.0, tzIn15Min = 20)
        val health = WeightMeasurement(2, 80.01, bodyFatPercent = 20.0, leanBodyMassKg = 64.0)
        val merged = mi.mergeMatchingHealthComposition(health)

        assertEquals(1L, merged.timestamp)
        assertEquals(80.0, merged.weightKg)
        assertEquals(20, merged.tzIn15Min)
        assertEquals(20.0, merged.bodyFatPercent)
        assertEquals(3.0, merged.boneMassKg)
        assertEquals(MiMuscleValues(50.0, 62.5), merged.muscleValuesForMi())
    }

    @Test
    fun preservesReportedMuscleValuesAndConvertsMissingCounterpart() {
        val measurement = WeightMeasurement(1, 80.0, bodyFatPercent = 20.0, boneMassKg = 4.0)
        val measured = measurement.copy(muscleMassKg = 50.0, musclePercent = 62.4)
        assertEquals(MiMuscleValues(50.0, 62.4), measured.muscleValuesForMi())
        assertEquals(MiMuscleValues(50.0, 62.5), measured.copy(musclePercent = null).muscleValuesForMi())
        assertEquals(MiMuscleValues(48.0, 60.0), measured.copy(muscleMassKg = null, musclePercent = 60.0).muscleValuesForMi())
    }
}

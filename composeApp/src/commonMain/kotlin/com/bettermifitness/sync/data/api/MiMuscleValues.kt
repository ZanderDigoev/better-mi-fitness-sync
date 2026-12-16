package com.bettermifitness.sync.data.api

internal data class MiMuscleValues(val massKg: Double, val percent: Double)

internal fun WeightMeasurement.reportedMuscleValues(): MiMuscleValues? {
    if (!weightKg.isFinite() || weightKg <= 0.0) return null
    val mass = muscleMassKg?.takeIf { it > 0.0 && it <= weightKg }
    val percent = musclePercent?.takeIf { it in 1.0..100.0 }
    return when {
        mass != null -> MiMuscleValues(mass, percent ?: (mass / weightKg * 100.0))
        percent != null -> MiMuscleValues(weightKg * (percent / 100.0), percent)
        else -> null
    }
}

/** Mi's muscle chart uses soft lean mass: fat-free mass less bone mass. */
internal fun WeightMeasurement.muscleValuesForMi(): MiMuscleValues? {
    if (!weightKg.isFinite() || weightKg <= 0.0) return null
    reportedMuscleValues()?.let { return it }

    val bone = boneMassKg?.takeIf { it in 0.1..50.0 && it < weightKg }
    val lean = leanBodyMassKg?.takeIf { it > 0.0 && it <= weightKg }
    val mass = if (lean != null) {
        lean - (bone ?: 0.0)
    } else {
        // Unlike a direct lean reading, an estimate needs both fat and bone.
        val fat = bodyFatPercent?.takeIf { it in 1.0..70.0 } ?: return null
        if (bone == null) return null
        weightKg - weightKg * (fat / 100.0) - bone
    }
    val rate = mass / weightKg * 100.0
    return if (rate in 30.0..95.0) MiMuscleValues(mass, rate) else null
}

/** Health Connect needs fat-free mass rather than Mi's muscle percentage. */
internal fun WeightMeasurement.leanMassForHealth(): Double? {
    leanBodyMassKg?.takeIf { it > 0.0 && it <= weightKg }?.let { return it }
    val muscle = reportedMuscleValues()?.massKg ?: return null
    val bone = boneMassKg?.takeIf { it in 0.1..50.0 && it <= weightKg - muscle }
    return muscle + (bone ?: 0.0)
}

/** Preserve the matching Mi record's identity and reported muscle when augmenting it. */
internal fun WeightMeasurement.mergeMatchingHealthComposition(health: WeightMeasurement): WeightMeasurement {
    val muscle = reportedMuscleValues() ?: health.reportedMuscleValues()
    return copy(
        bodyFatPercent = health.bodyFatPercent ?: bodyFatPercent,
        boneMassKg = health.boneMassKg ?: boneMassKg,
        basalMetabolismKcal = health.basalMetabolismKcal ?: basalMetabolismKcal,
        waterPercent = health.waterPercent ?: waterPercent,
        leanBodyMassKg = health.leanBodyMassKg ?: leanBodyMassKg,
        muscleMassKg = muscle?.massKg,
        musclePercent = muscle?.percent,
        tzIn15Min = tzIn15Min ?: health.tzIn15Min,
    )
}

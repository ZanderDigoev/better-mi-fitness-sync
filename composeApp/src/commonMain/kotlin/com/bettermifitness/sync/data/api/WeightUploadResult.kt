package com.bettermifitness.sync.data.api

import com.mifitness.miclient.api.MiApiException
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal sealed interface WeightUploadResult {
    data object Accepted : WeightUploadResult

    /** Mi accepted the weight, but some or all composition fields were dropped. */
    data class AcceptedWithDroppedComposition(
        val droppedFields: Set<String>,
        val rejectionCode: Int,
    ) : WeightUploadResult

    data class Rejected(val code: Int) : WeightUploadResult
}

internal suspend fun uploadWeightWithFallback(
    measurement: WeightMeasurement,
    post: suspend (String) -> JsonElement,
): WeightUploadResult {
    val weightOnly = buildJsonObject {
        put("weight", measurement.weightKg)
        put("time", measurement.timestamp)
        measurement.tzIn15Min?.let { put("timezone", it) }
    }
    val weightAndFat = buildJsonObject {
        weightOnly.forEach { (key, value) -> put(key, value) }
        measurement.bodyFatPercent?.let { put("body_fat_rate", it) }
    }
    val full = buildJsonObject {
        weightAndFat.forEach { (key, value) -> put(key, value) }
        measurement.muscleValuesForMi()?.let {
            put("muscle_mass", it.massKg)
            put("muscle_rate", it.percent)
        }
        measurement.boneMassKg?.let { put("bone_mass", it) }
        // Mi's basal_metabolism is int32. roundToInt rounds ties toward +infinity.
        measurement.basalMetabolismKcal
            ?.takeIf { it > 0.0 && it <= Int.MAX_VALUE.toDouble() }
            ?.let { put("basal_metabolism", it.roundToInt()) }
        measurement.waterPercent?.let { put("water_rate", it) }
    }

    var firstRejectionCode: Int? = null
    var lastRejectionCode = 0
    for (payload in listOf(full, weightAndFat, weightOnly).distinct()) {
        val rejectionCode = try {
            rejectionCode(post(payload.toString()))
        } catch (e: MiApiException.Server) {
            // Auth, transport and server failures must not downgrade the data.
            if (e.httpOrBusinessCode !in 400..499) throw e
            e.httpOrBusinessCode
        }
        if (rejectionCode == null) {
            return firstRejectionCode?.let {
                WeightUploadResult.AcceptedWithDroppedComposition(full.keys - payload.keys, it)
            } ?: WeightUploadResult.Accepted
        }
        if (firstRejectionCode == null) firstRejectionCode = rejectionCode
        lastRejectionCode = rejectionCode
    }
    return WeightUploadResult.Rejected(lastRejectionCode)
}

private fun rejectionCode(response: JsonElement): Int? {
    val obj = response as? JsonObject ?: throw MiApiException.Unexpected("Invalid Mi weight upload response")
    val code = obj["code"]
    if (code == null || code == JsonNull) return null
    val number = (code as? JsonPrimitive)?.content?.toIntOrNull()
        ?: throw MiApiException.Unexpected("Invalid Mi weight upload status")
    return number.takeIf { it != 0 }
}

package com.bettermifitness.sync.data.api

import com.mifitness.miclient.api.MiApiException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class WeightUploadTest {
    private val measurement = WeightMeasurement(
        timestamp = 1_700_000_000L,
        weightKg = 80.0,
        bodyFatPercent = 20.0,
        boneMassKg = 4.0,
        basalMetabolismKcal = 2141.5,
        waterPercent = 55.0,
        tzIn15Min = 20,
    )

    @Test
    fun fullPayloadUsesMuscleUnitsAndRoundsBmrToInt() = runTest {
        val sent = mutableListOf<JsonObject>()
        val result = uploadWeightWithFallback(measurement) {
            sent += Json.parseToJsonElement(it).jsonObject
            response(0)
        }

        val full = sent.single()
        assertEquals(WeightUploadResult.Accepted, result)
        assertEquals(JsonPrimitive(60.0), full["muscle_mass"])
        assertEquals(JsonPrimitive(75.0), full["muscle_rate"])
        assertEquals(JsonPrimitive(2142), full["basal_metabolism"])
        assertEquals(JsonPrimitive(55.0), full["water_rate"])
    }

    @Test
    fun weightPlusFatSuccessReportsOnlyTheLostFields() = runTest {
        val sent = mutableListOf<JsonObject>()
        val result = uploadWeightWithFallback(measurement) {
            sent += Json.parseToJsonElement(it).jsonObject
            if (sent.size == 1) response(100) else response(0)
        }

        val partial = assertIs<WeightUploadResult.AcceptedWithDroppedComposition>(result)
        assertEquals(setOf("weight", "time", "timezone", "body_fat_rate"), sent.last().keys)
        assertEquals(sent.first().keys - sent.last().keys, partial.droppedFields)
        assertEquals(100, partial.rejectionCode)
    }

    @Test
    fun weightOnlySuccessReportsBothFatAndExtendedFieldsDropped() = runTest {
        val sent = mutableListOf<JsonObject>()
        val result = uploadWeightWithFallback(measurement) {
            sent += Json.parseToJsonElement(it).jsonObject
            when (sent.size) {
                1 -> throw MiApiException.Server(422, "composition rejected")
                2 -> response(100)
                else -> response(0)
            }
        }

        val partial = assertIs<WeightUploadResult.AcceptedWithDroppedComposition>(result)
        assertEquals(3, sent.size)
        assertEquals(setOf("weight", "time", "timezone", "body_fat_rate"), sent[1].keys)
        assertEquals(setOf("weight", "time", "timezone"), sent[2].keys)
        assertEquals(sent.first().keys - sent.last().keys, partial.droppedFields)
        assertEquals(422, partial.rejectionCode)
    }

    @Test
    fun reportsFinalRejectionWhenEvenWeightOnlyFails() = runTest {
        var attempts = 0
        val result = uploadWeightWithFallback(measurement) { response(100 + ++attempts) }
        assertEquals(3, attempts)
        assertEquals(WeightUploadResult.Rejected(103), result)
    }

    @Test
    fun doesNotRepeatIdenticalTiers() = runTest {
        val weightOnly = WeightMeasurement(1, 80.0)
        var attempts = 0
        val result = uploadWeightWithFallback(weightOnly) {
            attempts++
            response(100)
        }
        assertEquals(1, attempts)
        assertEquals(WeightUploadResult.Rejected(100), result)
    }

    @Test
    fun propagatesAuthFailureInsteadOfStrippingComposition() = runTest {
        var attempts = 0
        assertFailsWith<MiApiException.AuthExpired> {
            uploadWeightWithFallback(measurement) {
                attempts++
                throw MiApiException.AuthExpired()
            }
        }
        assertEquals(1, attempts)
    }

    private fun response(code: Int) = JsonObject(mapOf("code" to JsonPrimitive(code)))
}

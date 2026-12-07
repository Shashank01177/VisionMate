package com.visionmate

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

class OpenAiVisionClient(baseUrl: String) {
    private val endpoint = baseUrl.trimEnd('/') + "/v1/describe"
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun describe(imageFile: File, question: String, callback: (Result<String>) -> Unit) {
        val imageBody = imageFile.asRequestBody("image/jpeg".toMediaType())
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("question", question)
            .addFormDataPart("image", imageFile.name, imageBody)
            .build()
        val request = Request.Builder().url(endpoint).post(multipart).build()

        http.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                callback(Result.failure(e))
            }

            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                response.use {
                    val body = it.body?.string().orEmpty()
                    if (!it.isSuccessful) {
                        val detail = try {
                            JSONObject(body).optString("detail", "AI request failed (${it.code}).")
                        } catch (_: Exception) {
                            "AI request failed (${it.code})."
                        }
                        callback(Result.failure(IllegalStateException(detail)))
                        return
                    }
                    try {
                        val description = JSONObject(body).optString("description").trim()
                        if (description.isBlank()) callback(Result.failure(IllegalStateException("The AI returned no description.")))
                        else callback(Result.success(description))
                    } catch (e: Exception) {
                        callback(Result.failure(e))
                    }
                }
            }
        })
    }
}

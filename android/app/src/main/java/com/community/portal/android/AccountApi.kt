package com.community.portal.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

internal class ApiError(val status: Int, val code: String, message: String, val response: JSONObject? = null) : Exception(message)

internal class AccountApi(private val context: Context, internal val endpoint: String) {
    private val preferences = context.getSharedPreferences("portal_session", Context.MODE_PRIVATE)
    private val storageKey = endpoint
    private var cookie = loadCookie()
    val hasRestoredSession = cookie != null

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (store.getKey("portal-session-v1", null) as? SecretKey)
            ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder("portal-session-v1",
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
                generateKey()
            }
    }

    private fun loadCookie(): String? = runCatching {
        val encoded = preferences.getString(storageKey, null) ?: return null
        val (iv, encrypted) = encoded.split(".").map { Base64.decode(it, Base64.NO_WRAP) }
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            updateAAD(endpoint.toByteArray())
            doFinal(encrypted).decodeToString()
        }
    }.getOrNull()

    fun clear() {
        cookie = null
        preferences.edit().remove(storageKey).apply()
    }

    private fun persistAuthenticatedCookie() {
        val value = cookie ?: return
        runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            cipher.updateAAD(endpoint.toByteArray())
            val encrypted = cipher.doFinal(value.toByteArray())
            preferences.edit().putString(storageKey, listOf(cipher.iv, encrypted)
                .joinToString(".") { Base64.encodeToString(it, Base64.NO_WRAP) }).apply()
        }
    }

    suspend fun login(username: String, password: String): JSONObject = withContext(Dispatchers.IO) {
        val form = "username=" + URLEncoder.encode(username.trim(), "UTF-8") +
            "&password=" + URLEncoder.encode(password, "UTF-8")
        request("/login", "POST", form.toByteArray(), "application/x-www-form-urlencoded")
        val profile = json(request("/session"))
        persistAuthenticatedCookie()
        profile
    }

    suspend fun session(): JSONObject = withContext(Dispatchers.IO) { json(request("/session")) }
    suspend fun options(): JSONObject = withContext(Dispatchers.IO) { json(request("/registration/options")) }
    suspend fun workspace(profile: JSONObject) = withContext(Dispatchers.IO) {
        val role = profile.getString("role")
        json(request("/workspaces/${profile.getLong("communityId")}/$role"))
    }
    suspend fun send(path: String, method: String, values: JSONObject = JSONObject()): JSONObject =
        withContext(Dispatchers.IO) {
            val response = request(path, method, values.toString().toByteArray(), "application/json")
            if (response.isEmpty()) JSONObject() else json(response)
        }

    suspend fun uploadedAvatar(): Bitmap? = withContext(Dispatchers.IO) {
        val bytes = request("/profile/avatar")
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    suspend fun squareAvatar(accountId: Long, key: UUID): Bitmap? = withContext(Dispatchers.IO) {
        repairPreview(request("/square/avatars/$accountId/$key"), maxEdge = 160)
    }

    suspend fun squarePostPhoto(postId: Long, imageId: Long): Bitmap? = withContext(Dispatchers.IO) {
        repairPreview(request("/square/posts/$postId/images/$imageId"), maxEdge = 1080)
    }

    suspend fun submitSquarePost(
        title: String,
        body: String,
        category: String,
        tags: String,
        photoUris: List<Uri>,
    ): JSONObject = withContext(Dispatchers.IO) {
        val parts = photoUris.take(4).mapIndexed { index, uri ->
            UploadPart("photos", "post-photo-$index.jpg", readUploadImage(uri))
        }
        multipart(
            "/square/posts",
            mapOf("title" to title, "body" to body, "category" to category, "tags" to tags),
            parts,
        )
    }

    suspend fun reviseSquarePost(
        postId: Long,
        version: Int,
        title: String,
        body: String,
        category: String,
        tags: String,
        photoUris: List<Uri>,
        keepExisting: Boolean,
    ): JSONObject = withContext(Dispatchers.IO) {
        val parts = photoUris.take(4).mapIndexed { index, uri ->
            UploadPart("photos", "post-photo-$index.jpg", readUploadImage(uri))
        }
        multipart(
            "/square/posts/$postId/revise",
            mapOf(
                "version" to version.toString(),
                "title" to title,
                "body" to body,
                "category" to category,
                "tags" to tags,
                "keepExisting" to keepExisting.toString(),
            ),
            parts,
        )
    }

    suspend fun upload(uri: Uri): JSONObject = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
            val result = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            while (true) {
                val count = stream.read(chunk)
                if (count < 0) break
                if (result.size() + count > 5 * 1024 * 1024) {
                    throw ApiError(400, "VALIDATION", "照片大小须在 5 MB 以内。")
                }
                result.write(chunk, 0, count)
            }
            result.toByteArray()
        } ?: throw ApiError(400, "VALIDATION", "无法读取选中的图片。")
        multipart("/profile/avatar", emptyMap(), "image", "avatar", bytes)
    }

    fun openFamilyBusiness(path: String) {
        require(path.matches(Regex("/resident/(?:(?:meals/orders|pets|repairs|plans|bills)/[0-9]+|households/[0-9]+/handoffs)")))
        val url = URI.create(endpoint).resolve(path).toString()
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    suspend fun get(path: String): JSONObject = withContext(Dispatchers.IO) { json(request(path)) }

    suspend fun petPhoto(id: Long): Bitmap? = withContext(Dispatchers.IO) {
        repairPreview(request("/pets/$id/photo"))
    }

    suspend fun staffPetPhoto(id: Long): Bitmap? = withContext(Dispatchers.IO) {
        repairPreview(request("/staff/pets/$id/photo"))
    }

    suspend fun mealPhoto(restaurant: Long, dish: Long): Bitmap? = withContext(Dispatchers.IO) {
        repairPreview(request("/meals/restaurants/$restaurant/dishes/$dish/photo"))
    }

    suspend fun repairPhoto(id: Long, photoId: Long): Bitmap? = withContext(Dispatchers.IO) {
        repairPreview(request("/repairs/$id/photos/$photoId"))
    }

    suspend fun staffRepairPhoto(id: Long, photoId: Long): Bitmap? = withContext(Dispatchers.IO) {
        repairPreview(request("/staff/repairs/$id/photos/$photoId"))
    }

    suspend fun submitRepair(token: String, location: String, description: String, photo: ByteArray): JSONObject =
        withContext(Dispatchers.IO) {
            multipart("/repairs", mapOf("submissionId" to token, "location" to location, "description" to description),
                "photo", "repair-photo", photo)
        }

    suspend fun billReceipt(id: Long, feedback: Long, administrator: Boolean = false): Bitmap? = withContext(Dispatchers.IO) {
        val root = if (administrator) "/admin/bills" else "/bills"
        repairPreview(request("$root/$id/receipts/$feedback"))
    }

    suspend fun incidentAttachment(id: Long, administrator: Boolean = false): Bitmap? = withContext(Dispatchers.IO) {
        val root = if (administrator) "/admin/incidents" else "/incidents"
        repairPreview(request("$root/$id/attachment"))
    }

    suspend fun registerIncident(path: String, fields: Map<String, String>, photo: Uri?): JSONObject =
        withContext(Dispatchers.IO) {
            multipart(path, fields, "attachment", "incident-photo", photo?.let(::readUploadImage))
        }

    suspend fun submitBillPayment(id: Long, fields: Map<String, String>, photo: ByteArray?): JSONObject =
        withContext(Dispatchers.IO) { multipart("/bills/$id/payments", fields, "receipt", "payment-receipt", photo) }

    suspend fun staffDishPhoto(restaurant: Long, dish: Long): Bitmap? = withContext(Dispatchers.IO) {
        repairPreview(request("/staff/meals/menu/$restaurant/dishes/$dish/photo"))
    }

    suspend fun staffDishProof(restaurant: Long, dish: Long): Bitmap? = withContext(Dispatchers.IO) {
        repairPreview(request("/staff/meals/menu/$restaurant/dishes/$dish/proof"))
    }

    suspend fun mealProof(restaurant: Long, dish: Long): Bitmap? = withContext(Dispatchers.IO) {
        repairPreview(request("/meals/restaurants/$restaurant/dishes/$dish/proof"))
    }

    suspend fun careVisitQr(taskId: Long): Bitmap? = withContext(Dispatchers.IO) {
        val bytes = request("/care-visits/$taskId/code.png")
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    suspend fun careVisitPhoto(taskId: Long, proofId: Long, carer: Boolean): Bitmap? = withContext(Dispatchers.IO) {
        val root = if (carer) "/staff/care-visits" else "/care-visits"
        repairPreview(request("$root/$taskId/proofs/$proofId/photo"))
    }

    suspend fun submitCareCheckIn(taskId: Long, fields: Map<String, String>, photoUri: Uri): JSONObject =
        withContext(Dispatchers.IO) {
            multipart(
                "/staff/care-visits/$taskId/check-in",
                fields,
                "photo",
                "care-visit-photo",
                readUploadImage(photoUri),
            )
        }

    suspend fun submitStaffDish(path: String, fields: Map<String, String>, photoUri: Uri?,
        snapshotUri: Uri? = null): JSONObject = withContext(Dispatchers.IO) {
        val parts = buildList {
            photoUri?.let { add(UploadPart("photo", "dish-photo", readUploadImage(it))) }
            snapshotUri?.let { add(UploadPart("snapshot", "ingredient-snapshot", readUploadImage(it))) }
        }
        multipart(path, fields, parts)
    }

    private fun readUploadImage(uri: Uri): ByteArray =
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val buffer = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            while (true) {
                val count = stream.read(chunk)
                if (count < 0) break
                if (buffer.size() + count > 5 * 1024 * 1024) {
                    throw ApiError(400, "VALIDATION", "照片大小须在 5 MB 以内。")
                }
                buffer.write(chunk, 0, count)
            }
            buffer.toByteArray()
        } ?: throw ApiError(400, "VALIDATION", "无法读取选中的图片。")

    private data class UploadPart(val field: String, val filename: String, val bytes: ByteArray)

    private fun multipart(path: String, fields: Map<String, String>, part: String, filename: String,
        bytes: ByteArray?): JSONObject = multipart(path, fields,
        bytes?.let { listOf(UploadPart(part, filename, it)) }.orEmpty())

    private fun multipart(path: String, fields: Map<String, String>, parts: List<UploadPart>): JSONObject {
        val boundary = UUID.randomUUID().toString()
        val body = java.io.ByteArrayOutputStream()
        fields.forEach { (name, value) ->
            body.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n".toByteArray())
            body.write("Content-Type: text/plain; charset=UTF-8\r\n\r\n$value\r\n".toByteArray())
        }
        parts.forEach { part ->
            body.write("--$boundary\r\nContent-Disposition: form-data; name=\"${part.field}\"; filename=\"${part.filename}\"\r\n".toByteArray())
            body.write("Content-Type: application/octet-stream\r\n\r\n".toByteArray())
            body.write(part.bytes)
            body.write("\r\n".toByteArray())
        }
        body.write("--$boundary--\r\n".toByteArray())
        return json(request(path, "POST", body.toByteArray(), "multipart/form-data; boundary=$boundary"))
    }

    private fun json(bytes: ByteArray) = JSONObject(bytes.decodeToString())

    private fun request(path: String, method: String = "GET", body: ByteArray? = null,
        contentType: String = "application/json"): ByteArray {
        val csrf = if (method == "GET") null else json(request("/csrf"))
        if (endpoint.isBlank()) throw IOException("No server configured")
        val uri = URI.create(endpoint)
        if (uri.scheme != "https" && !((BuildConfig.DEBUG || BuildConfig.ALLOW_HTTP_ENDPOINT) && uri.scheme == "http")) throw IOException()
        val connection = uri.resolve("/api/mobile/v1$path").toURL().openConnection() as HttpURLConnection
        try {
            val image = method == "GET" && (path.endsWith("/photo") || path.endsWith("/proof") ||
                path.endsWith("/code.png") || path == "/profile/avatar" || path.startsWith("/square/avatars/") ||
                "/photos/" in path || "/receipts/" in path)
            connection.connectTimeout = 5000
            connection.readTimeout = if (image || contentType.startsWith("multipart/")) 25_000 else 10_000
            connection.instanceFollowRedirects = false
            connection.requestMethod = method
            connection.setRequestProperty("Accept", if (image) "image/*, application/json" else "application/json")
            cookie?.let { connection.setRequestProperty("Cookie", "JSESSIONID=$it") }
            csrf?.let { connection.setRequestProperty(it.getString("header"), it.getString("token")) }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", contentType)
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val status = connection.responseCode
            for ((header, values) in connection.headerFields) {
                if (!"Set-Cookie".equals(header, ignoreCase = true)) continue
                for (value in values) {
                    val pair = value.substringBefore(';')
                    if (!pair.startsWith("JSESSIONID=")) continue
                    val cookieVal = pair.substringAfter('=')
                    if (cookieVal.isBlank()) {
                        cookie = null
                        continue
                    }
                    if (connection is HttpsURLConnection && !value.split(';').any { it.trim().equals("Secure", true) }) {
                        throw IOException("HTTPS session cookie is missing Secure")
                    }
                    cookie = cookieVal
                }
            }
            if (status !in 200..299) {
                val problem = runCatching {
                    connection.errorStream?.bufferedReader()?.use { JSONObject(it.readText()) }
                }.getOrNull()
                throw ApiError(status, problem?.optString("code").orEmpty(),
                    problem?.optString("message")?.takeIf { it.isNotBlank() } ?: "服务器无法完成操作，请重试。", problem)
            }
            return if (status == 204) byteArrayOf() else connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }
}

package com.example.myapplication.data

import android.content.Context
import android.net.Uri
import android.text.format.DateUtils
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.storage.storage
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.OffsetDateTime
import java.util.UUID

// RestException.message also carries the request URL and headers, which is not meant for the UI
fun Throwable.readableMessage(): String = (this as? RestException)?.error ?: message ?: "Unknown error"

@Serializable
data class UserRow(
    val nim: String,
    @SerialName("full_name") val fullName: String,
    val campus: String? = null,
    val major: String? = null
)

@Serializable
data class PosterRow(
    @SerialName("full_name") val fullName: String,
    val campus: String? = null,
    val major: String? = null
)

@Serializable
data class CountRow(val count: Int)

// Fields left at their default value are not sent, so id, user_id, view_count and the joined rows
// never overwrite database values on insert/update. Lists use @EncodeDefault so they can be cleared.
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class ItemRow(
    val id: String? = null,
    @SerialName("user_id") val userId: String? = null,
    val code: String? = null,
    val title: String,
    val status: String,
    val category: String,
    @EncodeDefault val colors: List<String> = emptyList(),
    val shape: String? = null,
    @SerialName("item_type") val itemType: String? = null,
    val brand: String? = null,
    val description: String? = null,
    val marks: String? = null,
    val campus: String? = null,
    @SerialName("location_name") val locationName: String? = null,
    @SerialName("event_time_label") val eventTimeLabel: String? = null,
    @EncodeDefault @SerialName("image_urls") val imageUrls: List<String> = emptyList(),
    @SerialName("view_count") val viewCount: Int = 0,
    @SerialName("created_at") val createdAt: String? = null,
    val users: PosterRow? = null,
    val claims: List<CountRow> = emptyList()
)

@Serializable
data class ItemSecretRow(
    @SerialName("item_id") val itemId: String,
    @SerialName("hidden_detail") val hiddenDetail: String
)

@Serializable
data class ClaimRow(
    @SerialName("item_id") val itemId: String,
    @SerialName("proof_description") val proofDescription: String
)

object RemoteRepository {

    private const val ITEM_COLUMNS = "id, user_id, code, title, status, category, colors, shape, item_type, " +
        "brand, description, marks, campus, location_name, event_time_label, image_urls, view_count, " +
        "created_at, users(full_name, campus, major), claims(count)"

    private val client get() = SupabaseProvider.client
    private val myId: String? get() = client.auth.currentUserOrNull()?.id

    // --- Auth ---

    suspend fun hasSession(): Boolean {
        client.auth.awaitInitialization()
        return client.auth.currentSessionOrNull() != null
    }

    suspend fun signIn(email: String, password: String) {
        client.auth.signInWith(Email) {
            this.email = email
            this.password = password
        }
        try {
            loadAll()
        } catch (e: Exception) {
            signOut()
            throw e
        }
    }

    suspend fun signOut() {
        runCatching { client.auth.signOut() }.onFailure { client.auth.clearSession() }
    }

    // --- Profile + items cache ---

    suspend fun loadAll() {
        val uid = myId ?: error("Not signed in")
        val profile = client.from("users")
            .select(Columns.raw("nim, full_name, campus, major")) { filter { eq("id", uid) } }
            .decodeSingleOrNull<UserRow>()
        if (profile == null) {
            signOut()
            error("No profile found for this account")
        }
        val rows = client.from("items")
            .select(Columns.raw(ITEM_COLUMNS)) { order("created_at", Order.DESCENDING) }
            .decodeList<ItemRow>()
        val secrets = client.from("item_secrets").select().decodeList<ItemSecretRow>()
            .associate { it.itemId to it.hiddenDetail }

        AppRepository.currentUser.apply {
            name = profile.fullName
            nim = profile.nim
            campus = profile.campus ?: campus
            major = profile.major.orEmpty()
            isVerified = true
        }
        AppRepository.items.clear()
        AppRepository.items.addAll(rows.map { it.toReportItem(uid).copy(hiddenDetail = secrets[it.id].orEmpty()) })
    }

    suspend fun updateProfile(name: String, campus: String) {
        val uid = myId ?: error("Not signed in")
        client.from("users").update({
            set("full_name", name)
            set("campus", campus)
        }) { filter { eq("id", uid) } }
    }

    // --- Items ---

    suspend fun insertItem(item: ReportItem): ReportItem {
        val saved = client.from("items")
            .insert(item.toRow()) { select(Columns.raw(ITEM_COLUMNS)) }
            .decodeSingle<ItemRow>()
        if (item.hiddenDetail.isNotBlank()) {
            client.from("item_secrets").insert(ItemSecretRow(saved.id!!, item.hiddenDetail))
        }
        return saved.toReportItem(myId).copy(hiddenDetail = item.hiddenDetail)
    }

    suspend fun updateItem(item: ReportItem) {
        client.from("items").update(item.toRow()) { filter { eq("id", item.id) } }
        client.from("item_secrets").upsert(ItemSecretRow(item.id, item.hiddenDetail))
    }

    suspend fun updateStatus(itemId: String, status: ItemStatus) {
        client.from("items").update({ set("status", status.name) }) { filter { eq("id", itemId) } }
    }

    // Photos are not removed from the bucket yet when an item is deleted
    suspend fun deleteItem(itemId: String) {
        client.from("items").delete { filter { eq("id", itemId) } }
    }

    suspend fun incrementView(itemId: String) {
        client.postgrest.rpc("increment_item_view", buildJsonObject { put("p_item_id", itemId) })
    }

    suspend fun uploadPhoto(context: Context, uri: Uri): String {
        val uid = myId ?: error("Not signed in")
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Couldn't read the photo")
        val path = "$uid/${UUID.randomUUID()}.jpg"
        val bucket = client.storage.from("photos")
        bucket.upload(path, bytes)
        return bucket.publicUrl(path)
    }

    // --- Claims ---

    suspend fun submitClaim(itemId: String, proof: String) {
        try {
            client.from("claims").insert(ClaimRow(itemId, proof))
        } catch (e: RestException) {
            if ("claims_one_pending" in e.error) error("You already have a pending claim for this item")
            throw e
        }
    }

    private fun ReportItem.toRow() = ItemRow(
        code = code,
        title = title,
        status = status.name,
        category = category,
        colors = colors,
        shape = shape,
        itemType = itemType,
        brand = brand,
        description = description,
        marks = marks,
        campus = campus,
        locationName = location,
        eventTimeLabel = dateTimeLabel,
        imageUrls = photoUris
    )

    private fun ItemRow.toReportItem(myId: String?): ReportItem {
        val millis = createdAt?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() }
            ?: System.currentTimeMillis()
        return ReportItem(
            id = id.orEmpty(),
            code = code.orEmpty(),
            title = title,
            status = ItemStatus.valueOf(status),
            category = category,
            colors = colors,
            shape = shape.orEmpty(),
            itemType = itemType.orEmpty(),
            brand = brand.orEmpty(),
            description = description.orEmpty(),
            marks = marks.orEmpty(),
            campus = campus.orEmpty(),
            location = locationName.orEmpty(),
            locationNote = locationName.orEmpty(),
            // clamp: the server clock can run slightly ahead of the device and show "In 0 minutes"
            postedTime = DateUtils.getRelativeTimeSpanString(minOf(millis, System.currentTimeMillis())).toString(),
            dateTimeLabel = eventTimeLabel.orEmpty(),
            posterName = users?.fullName ?: "BINUS Student",
            posterInfo = listOfNotNull(users?.campus?.let { "BINUS $it" }, users?.major).joinToString(" · "),
            posterVerified = users != null,
            isMine = userId != null && userId == myId,
            views = viewCount,
            inquiries = claims.firstOrNull()?.count ?: 0,
            createdAtMillis = millis,
            photoUris = imageUrls
        )
    }
}

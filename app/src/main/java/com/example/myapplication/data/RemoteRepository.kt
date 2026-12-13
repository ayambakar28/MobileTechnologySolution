package com.example.myapplication.data

import android.content.Context
import android.net.Uri
import android.text.format.DateUtils
import android.util.Log
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.query.filter.FilterOperator
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.decodeRecord
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import io.github.jan.supabase.storage.storage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

// RestException.message also carries the request URL and headers, which is not meant for the UI
fun Throwable.readableMessage(): String {
    Log.e("CampusFindRemote", "Supabase error", this)
    if (this is RestException) {
        val desc = description?.takeIf { it.isNotBlank() }
        val err = error.takeIf { it.isNotBlank() && !it.equals("Unknown error", ignoreCase = true) }
        val firstLine = message?.lineSequence()?.firstOrNull()?.takeIf { it.isNotBlank() }
        return desc ?: err ?: firstLine ?: this::class.java.simpleName
    }
    return message?.takeIf { it.isNotBlank() }
        ?: cause?.message?.takeIf { it.isNotBlank() }
        ?: this::class.java.simpleName
}

@Serializable
data class UserRow(
    val nim: String,
    @SerialName("full_name") val fullName: String,
    val campus: String? = null,
    val major: String? = null
)

@Serializable
data class UserProfileInsertRow(
    val id: String,
    val nim: String,
    @SerialName("full_name") val fullName: String,
    val email: String,
    val campus: String,
    val major: String
)

enum class SignUpResult {
    SIGNED_IN,
    CONFIRMATION_REQUIRED
}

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

@Serializable
data class ChatItemSummaryRow(
    val title: String,
    val status: String,
    @SerialName("location_name") val locationName: String? = null,
    val campus: String? = null
)

@Serializable
data class ChatUserSummaryRow(
    @SerialName("full_name") val fullName: String
)

@Serializable
data class ChatRoomRow(
    val id: String,
    @SerialName("item_id") val itemId: String,
    @SerialName("owner_id") val ownerId: String,
    @SerialName("claimer_id") val claimerId: String,
    @SerialName("last_message") val lastMessage: String = "",
    @SerialName("last_message_at") val lastMessageAt: String? = null,
    @SerialName("owner_archived") val ownerArchived: Boolean = false,
    @SerialName("claimer_archived") val claimerArchived: Boolean = false,
    val items: ChatItemSummaryRow? = null,
    val owner: ChatUserSummaryRow? = null,
    val claimer: ChatUserSummaryRow? = null
)

@Serializable
data class ChatRoomInsertRow(
    @SerialName("item_id") val itemId: String,
    @SerialName("owner_id") val ownerId: String,
    @SerialName("claimer_id") val claimerId: String,
    @SerialName("last_message") val lastMessage: String
)

@Serializable
data class ChatMessageRow(
    val id: String,
    @SerialName("room_id") val roomId: String,
    @SerialName("sender_id") val senderId: String? = null,
    val type: String = "TEXT",
    val content: String = "",
    @SerialName("image_url") val imageUrl: String? = null,
    val filename: String? = null,
    @SerialName("is_read") val isRead: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null
)

@Serializable
data class ChatMessageInsertRow(
    @SerialName("room_id") val roomId: String,
    @SerialName("sender_id") val senderId: String? = null,
    val type: String = "TEXT",
    val content: String = "",
    @SerialName("image_url") val imageUrl: String? = null,
    val filename: String? = null
)

@Serializable
data class UnreadRoomRow(
    @SerialName("room_id") val roomId: String
)

@Serializable
data class SavedItemRow(
    @SerialName("user_id") val userId: String? = null,
    @SerialName("item_id") val itemId: String
)

@Serializable
data class NotificationRow(
    val id: String,
    @SerialName("user_id") val userId: String,
    val type: String,
    val title: String,
    val body: String,
    @SerialName("is_unread") val isUnread: Boolean = true,
    @SerialName("related_item_id") val relatedItemId: String? = null,
    @SerialName("related_chat_id") val relatedChatId: String? = null,
    @SerialName("created_at") val createdAt: String? = null
)

object RemoteRepository {

    private const val ITEM_COLUMNS = "id, user_id, code, title, status, category, colors, shape, item_type, " +
        "brand, description, marks, campus, location_name, event_time_label, image_urls, view_count, " +
        "created_at, users(full_name, campus, major), claims(count)"

    private const val CHAT_ROOM_COLUMNS = "id, item_id, owner_id, claimer_id, last_message, last_message_at, " +
        "owner_archived, claimer_archived, items(title, status, location_name, campus), " +
        "owner:users!chat_rooms_owner_id_fkey(full_name), claimer:users!chat_rooms_claimer_id_fkey(full_name)"

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val dateFormatter = DateTimeFormatter.ofPattern("dd MMM")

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

    suspend fun resolveEmailForNim(nim: String): String? {
        return client.postgrest
            .rpc("get_email_by_nim", buildJsonObject { put("p_nim", nim.trim()) })
            .decodeAsOrNull<String>()
            ?.takeIf { it.isNotBlank() }
    }

    suspend fun signUp(
        fullName: String,
        nim: String,
        email: String,
        campus: String,
        major: String,
        password: String
    ): SignUpResult {
        client.auth.signUpWith(Email) {
            this.email = email
            this.password = password
            data = buildJsonObject {
                put("full_name", fullName)
                put("nim", nim)
                put("campus", campus)
                put("major", major)
            }
        }

        val session = client.auth.currentSessionOrNull()
        val uid = myId
        if (session == null || uid == null) {
            return SignUpResult.CONFIRMATION_REQUIRED
        }

        try {
            runCatching {
                client.from("users").upsert(
                    UserProfileInsertRow(
                        id = uid,
                        nim = nim,
                        fullName = fullName,
                        email = email,
                        campus = campus,
                        major = major
                    )
                )
            }
            loadAll()
            return SignUpResult.SIGNED_IN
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
        val savedIds = runCatching {
            client.from("saved_items")
                .select(Columns.raw("item_id")) { filter { eq("user_id", uid) } }
                .decodeList<SavedItemRow>()
                .map { it.itemId }
                .toSet()
        }.getOrDefault(emptySet())

        AppRepository.currentUser.apply {
            name = profile.fullName
            nim = profile.nim
            campus = profile.campus ?: campus
            major = profile.major.orEmpty()
            isVerified = true
        }
        AppRepository.items.clear()
        AppRepository.items.addAll(
            rows.map {
                it.toReportItem(uid).copy(
                    hiddenDetail = secrets[it.id].orEmpty(),
                    isSaved = it.id in savedIds
                )
            }
        )
        runCatching { loadChatRooms() }
        runCatching { loadNotifications() }
    }

    suspend fun refreshItems() {
        val uid = myId ?: return
        val rows = client.from("items")
            .select(Columns.raw(ITEM_COLUMNS)) { order("created_at", Order.DESCENDING) }
            .decodeList<ItemRow>()
        val secrets = runCatching {
            client.from("item_secrets").select().decodeList<ItemSecretRow>()
                .associate { it.itemId to it.hiddenDetail }
        }.getOrDefault(emptyMap())
        val savedIds = runCatching {
            client.from("saved_items")
                .select(Columns.raw("item_id")) { filter { eq("user_id", uid) } }
                .decodeList<SavedItemRow>()
                .map { it.itemId }
                .toSet()
        }.getOrDefault(emptySet())

        AppRepository.items.clear()
        AppRepository.items.addAll(
            rows.map {
                it.toReportItem(uid).copy(
                    hiddenDetail = secrets[it.id].orEmpty(),
                    isSaved = it.id in savedIds
                )
            }
        )
        runCatching { loadNotifications() }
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

    suspend fun deleteItem(itemId: String) {
        val photoUrls = AppRepository.getItemById(itemId)?.photoUris.orEmpty()
        val storagePaths = photoUrls.mapNotNull { extractStoragePath(it, "photos") }
        if (storagePaths.isNotEmpty()) {
            runCatching { client.storage.from("photos").delete(storagePaths) }
        }
        client.from("items").delete { filter { eq("id", itemId) } }
    }

    suspend fun toggleSavedItem(itemId: String, save: Boolean) {
        val uid = myId ?: error("Not signed in")
        if (save) {
            client.from("saved_items").upsert(SavedItemRow(userId = uid, itemId = itemId))
        } else {
            client.from("saved_items").delete {
                filter {
                    eq("user_id", uid)
                    eq("item_id", itemId)
                }
            }
        }
    }

    // --- Notifications ---

    suspend fun loadNotifications(): List<NotificationItem> {
        val uid = myId ?: error("Not signed in")
        val rows = client.from("notifications")
            .select {
                filter { eq("user_id", uid) }
                order("created_at", Order.DESCENDING)
            }
            .decodeList<NotificationRow>()
        val list = rows.map { it.toNotificationItem() }
        AppRepository.notifications.clear()
        AppRepository.notifications.addAll(list)
        return list
    }

    suspend fun markNotificationRead(notificationId: String) {
        client.from("notifications").update({
            set("is_unread", false)
        }) {
            filter { eq("id", notificationId) }
        }
    }

    suspend fun markAllNotificationsRead() {
        val uid = myId ?: return
        client.from("notifications").update({
            set("is_unread", false)
        }) {
            filter {
                eq("user_id", uid)
                eq("is_unread", true)
            }
        }
    }

    suspend fun subscribeToNotifications(
        scope: CoroutineScope,
        onNewNotification: (NotificationItem) -> Unit
    ): RealtimeChannel {
        val uid = myId ?: error("Not signed in")
        val channel = client.realtime.channel("notifications-$uid-${UUID.randomUUID().toString().take(6)}")
        channel.postgresChangeFlow<PostgresAction.Insert>(schema = "public") {
            table = "notifications"
            filter("user_id", FilterOperator.EQ, uid)
        }.onEach { action ->
            runCatching { action.decodeRecord<NotificationRow>() }
                .onSuccess { row -> onNewNotification(row.toNotificationItem()) }
        }.launchIn(scope)
        channel.subscribe()
        return channel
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

    // --- Chat & Realtime Messaging ---

    suspend fun loadChatRooms(): List<ChatRoom> {
        val uid = myId ?: error("Not signed in")
        val rows = client.from("chat_rooms")
            .select(Columns.raw(CHAT_ROOM_COLUMNS)) {
                order("last_message_at", Order.DESCENDING)
            }
            .decodeList<ChatRoomRow>()

        val unreadCounts = runCatching {
            client.from("chat_messages")
                .select(Columns.raw("room_id")) {
                    filter {
                        eq("is_read", false)
                        neq("sender_id", uid)
                    }
                }
                .decodeList<UnreadRoomRow>()
                .groupingBy { it.roomId }
                .eachCount()
        }.getOrDefault(emptyMap())

        val existingMessages = AppRepository.chatRooms.associate { it.id to it.messages }
        val rooms = rows.map { row ->
            row.toChatRoom(
                myId = uid,
                unreadCount = unreadCounts[row.id] ?: 0,
                cachedMessages = existingMessages[row.id] ?: mutableListOf()
            )
        }
        AppRepository.chatRooms.clear()
        AppRepository.chatRooms.addAll(rooms)
        return rooms
    }

    suspend fun getOrCreateChatRoom(item: ReportItem): ChatRoom {
        val uid = myId ?: error("Not signed in")
        val ownerId = item.posterId.ifBlank { error("Item owner information is missing") }
        if (ownerId == uid) error("You cannot start a chat with yourself")

        val existing = client.from("chat_rooms")
            .select(Columns.raw(CHAT_ROOM_COLUMNS)) {
                filter {
                    eq("item_id", item.id)
                    eq("owner_id", ownerId)
                    eq("claimer_id", uid)
                }
            }
            .decodeSingleOrNull<ChatRoomRow>()

        val roomRow = existing ?: run {
            val created = client.from("chat_rooms")
                .insert(
                    ChatRoomInsertRow(
                        itemId = item.id,
                        ownerId = ownerId,
                        claimerId = uid,
                        lastMessage = "Conversation started for ${item.title}"
                    )
                ) {
                    select(Columns.raw(CHAT_ROOM_COLUMNS))
                }
                .decodeSingle<ChatRoomRow>()

            runCatching {
                sendSystemMessage(created.id, "Conversation started for ${item.title}")
            }
            created
        }

        val room = roomRow.toChatRoom(myId = uid)
        AppRepository.chatRooms.removeAll { it.id == room.id }
        AppRepository.chatRooms.add(0, room)
        return room
    }

    suspend fun loadMessages(roomId: String): List<ChatMessage> {
        val uid = myId
        val rows = client.from("chat_messages")
            .select {
                filter { eq("room_id", roomId) }
                order("created_at", Order.ASCENDING)
            }
            .decodeList<ChatMessageRow>()
        val messages = rows.map { it.toChatMessage(uid) }
        AppRepository.getChatById(roomId)?.let { room ->
            room.messages.clear()
            room.messages.addAll(messages)
        }
        return messages
    }

    suspend fun sendTextMessage(roomId: String, text: String): ChatMessage {
        val uid = myId ?: error("Not signed in")
        val saved = client.from("chat_messages")
            .insert(
                ChatMessageInsertRow(
                    roomId = roomId,
                    senderId = uid,
                    type = "TEXT",
                    content = text
                )
            ) { select() }
            .decodeSingle<ChatMessageRow>()
        return saved.toChatMessage(uid)
    }

    suspend fun sendImageMessage(
        context: Context,
        roomId: String,
        imageUri: Uri,
        filename: String,
        caption: String
    ): ChatMessage {
        val uid = myId ?: error("Not signed in")
        val publicUrl = uploadPhoto(context, imageUri)
        val saved = client.from("chat_messages")
            .insert(
                ChatMessageInsertRow(
                    roomId = roomId,
                    senderId = uid,
                    type = "IMAGE",
                    content = caption,
                    imageUrl = publicUrl,
                    filename = filename
                )
            ) { select() }
            .decodeSingle<ChatMessageRow>()
        return saved.toChatMessage(uid)
    }

    suspend fun sendSystemMessage(roomId: String, text: String): ChatMessage {
        val saved = client.from("chat_messages")
            .insert(
                ChatMessageInsertRow(
                    roomId = roomId,
                    senderId = null,
                    type = "SYSTEM",
                    content = text
                )
            ) { select() }
            .decodeSingle<ChatMessageRow>()
        return saved.toChatMessage(myId)
    }

    suspend fun markMessagesAsRead(roomId: String) {
        val uid = myId ?: return
        client.from("chat_messages").update({
            set("is_read", true)
        }) {
            filter {
                eq("room_id", roomId)
                eq("is_read", false)
                neq("sender_id", uid)
            }
        }
    }

    suspend fun setRoomArchived(room: ChatRoom, archived: Boolean) {
        val uid = myId ?: error("Not signed in")
        val column = if (uid == room.ownerId) "owner_archived" else "claimer_archived"
        client.from("chat_rooms").update({
            set(column, archived)
        }) {
            filter { eq("id", room.id) }
        }
        room.isArchived = archived
    }

    suspend fun subscribeToRoomMessages(
        scope: CoroutineScope,
        roomId: String,
        onNewMessage: (ChatMessage) -> Unit
    ): RealtimeChannel {
        val channel = client.realtime.channel("chat-room-$roomId-${UUID.randomUUID().toString().take(6)}")
        channel.postgresChangeFlow<PostgresAction.Insert>(schema = "public") {
            table = "chat_messages"
            filter("room_id", FilterOperator.EQ, roomId)
        }.onEach { action ->
            runCatching { action.decodeRecord<ChatMessageRow>() }
                .onSuccess { row -> onNewMessage(row.toChatMessage(myId)) }
        }.launchIn(scope)
        channel.subscribe()
        return channel
    }

    suspend fun subscribeToChatList(
        scope: CoroutineScope,
        onRoomsChanged: () -> Unit
    ): RealtimeChannel {
        val channel = client.realtime.channel("chat-list-${UUID.randomUUID().toString().take(6)}")
        channel.postgresChangeFlow<PostgresAction>(schema = "public") {
            table = "chat_rooms"
        }.onEach {
            onRoomsChanged()
        }.launchIn(scope)
        channel.subscribe()
        return channel
    }

    suspend fun unsubscribeChannel(channel: RealtimeChannel?) {
        if (channel != null) {
            runCatching { client.realtime.removeChannel(channel) }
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
            posterId = userId.orEmpty(),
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

    private fun ChatRoomRow.toChatRoom(
        myId: String,
        unreadCount: Int = 0,
        cachedMessages: MutableList<ChatMessage> = mutableListOf()
    ): ChatRoom {
        val isOwner = myId == ownerId
        val peerName = (if (isOwner) claimer?.fullName else owner?.fullName) ?: "BINUS Student"
        val itemStatus = runCatching { ItemStatus.valueOf(items?.status ?: "LOST") }
            .getOrDefault(ItemStatus.LOST)
        val location = items?.locationName?.takeIf { it.isNotBlank() }
            ?: items?.campus?.takeIf { it.isNotBlank() }?.let { "$it Campus" }
            ?: "BINUS Campus"
        return ChatRoom(
            id = id,
            ownerId = ownerId,
            claimerId = claimerId,
            peerName = peerName,
            peerVerified = true,
            isOnline = true,
            itemId = itemId,
            itemTitle = items?.title ?: "Item",
            itemStatus = itemStatus,
            itemLocation = location,
            lastMessage = lastMessage,
            lastTime = formatChatListTime(lastMessageAt),
            unreadCount = unreadCount,
            isArchived = if (isOwner) ownerArchived else claimerArchived,
            messages = cachedMessages
        )
    }

    private fun ChatMessageRow.toChatMessage(myId: String?): ChatMessage {
        val time = formatMessageTime(createdAt)
        val isOutgoing = senderId != null && senderId == myId
        return when (type.uppercase()) {
            "SYSTEM" -> ChatMessage.System(id = id, text = content, time = time)
            "IMAGE" -> ChatMessage.Image(
                id = id,
                filename = filename?.takeIf { it.isNotBlank() } ?: "photo.jpg",
                caption = content.ifBlank { "Photo attachment" },
                time = time,
                isOutgoing = isOutgoing,
                imageUri = imageUrl
            )
            else -> ChatMessage.Text(
                id = id,
                text = content,
                time = time,
                isOutgoing = isOutgoing
            )
        }
    }

    private fun formatMessageTime(iso: String?): String {
        val dt = iso?.let { runCatching { OffsetDateTime.parse(it).atZoneSameInstant(ZoneId.systemDefault()) }.getOrNull() }
            ?: return AppRepository.currentTimeString()
        return dt.format(timeFormatter)
    }

    private fun formatChatListTime(iso: String?): String {
        val dt = iso?.let { runCatching { OffsetDateTime.parse(it).atZoneSameInstant(ZoneId.systemDefault()) }.getOrNull() }
            ?: return AppRepository.currentTimeString()
        val today = LocalDate.now(ZoneId.systemDefault())
        return when (dt.toLocalDate()) {
            today -> dt.format(timeFormatter)
            today.minusDays(1) -> "Yesterday"
            else -> dt.format(dateFormatter)
        }
    }

    private fun NotificationRow.toNotificationItem(): NotificationItem {
        val millis = createdAt?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
            ?: System.currentTimeMillis()
        val notifType = runCatching { NotifType.valueOf(type.uppercase()) }.getOrDefault(NotifType.STATUS)
        return NotificationItem(
            id = id,
            type = notifType,
            title = title,
            body = body,
            time = DateUtils.getRelativeTimeSpanString(minOf(millis, System.currentTimeMillis())).toString(),
            isUnread = isUnread,
            relatedItemId = relatedItemId,
            relatedChatId = relatedChatId
        )
    }

    private fun extractStoragePath(publicUrl: String, bucket: String): String? {
        val marker = "/storage/v1/object/public/$bucket/"
        val idx = publicUrl.indexOf(marker)
        if (idx == -1) return null
        return publicUrl.substring(idx + marker.length).substringBefore("?").takeIf { it.isNotBlank() }
    }
}

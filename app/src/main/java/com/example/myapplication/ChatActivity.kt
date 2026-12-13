package com.example.myapplication

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.myapplication.data.AppRepository
import com.example.myapplication.data.ChatMessage
import com.example.myapplication.data.ChatRoom
import com.example.myapplication.data.ItemStatus
import com.example.myapplication.data.RemoteRepository
import com.example.myapplication.data.readableMessage
import com.example.myapplication.databinding.ActivityChatBinding
import com.example.myapplication.databinding.BottomSheetAttachBinding
import com.example.myapplication.ui.ChatMessageAdapter
import com.example.myapplication.ui.UiHelpers
import com.google.android.material.bottomsheet.BottomSheetDialog
import io.github.jan.supabase.realtime.RealtimeChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

class ChatActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_CHAT_ID = "extra_chat_id"
    }

    private lateinit var binding: ActivityChatBinding
    private lateinit var room: ChatRoom
    private lateinit var adapter: ChatMessageAdapter
    private var realtimeChannel: RealtimeChannel? = null
    private var isSending = false
    private var pendingPhotoUri: String? = null
    private var pendingPhotoName: String = "photo.jpg"

    private val galleryLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) {
                showPhotoPreview(uri.toString(), uri.lastPathSegment?.substringAfterLast('/') ?: "gallery_photo.jpg")
            }
        }

    private val cameraLauncher =
        registerForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap: Bitmap? ->
            if (bitmap != null) {
                val uri = saveBitmapToCache(bitmap)
                if (uri != null) {
                    showPhotoPreview(uri.toString(), "IMG_${System.currentTimeMillis()}.jpg")
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityChatBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        val chatId = intent.getStringExtra(EXTRA_CHAT_ID)
        room = AppRepository.getChatById(chatId) ?: AppRepository.chatRooms.firstOrNull() ?: run {
            finish()
            return
        }
        room.unreadCount = 0

        adapter = ChatMessageAdapter { imageMsg ->
            val intent = Intent(this, ImageViewerActivity::class.java).apply {
                putExtra(ImageViewerActivity.EXTRA_IMAGE_URI, imageMsg.imageUri)
                putExtra(ImageViewerActivity.EXTRA_CAPTION, "${imageMsg.caption} · ${imageMsg.time}")
            }
            startActivity(intent)
        }
        binding.rvMessages.adapter = adapter

        bindHeaderAndContext()
        setupListeners()
        renderMessages()
        loadAndSubscribeMessages()
    }

    private fun bindHeaderAndContext() {
        binding.tvPeerName.text = room.peerName
        binding.tvPeerStatus.setText(R.string.chat_status_active)

        binding.tvItemTitle.text = room.itemTitle
        binding.tvItemLocation.text = room.itemLocation
        UiHelpers.bindStatusBadge(binding.tvItemStatus, room.itemStatus)
        val relatedItem = AppRepository.getItemById(room.itemId)
        UiHelpers.loadPhotoOrPlaceholder(binding.ivItemPhoto, relatedItem?.photoUris?.firstOrNull())
    }

    private fun setupListeners() {
        binding.btnBack.setOnClickListener { finish() }

        val openItemDetail = View.OnClickListener {
            val intent = Intent(this, ItemDetailActivity::class.java).apply {
                putExtra(ItemDetailActivity.EXTRA_ITEM_ID, room.itemId)
            }
            startActivity(intent)
        }
        binding.cardItemContext.setOnClickListener(openItemDetail)
        binding.btnViewItem.setOnClickListener(openItemDetail)

        binding.btnMore.setOnClickListener { anchor ->
            val popup = PopupMenu(this, anchor)
            popup.menuInflater.inflate(R.menu.menu_chat, popup.menu)
            popup.setOnMenuItemClickListener { menuItem ->
                when (menuItem.itemId) {
                    R.id.action_view_item -> {
                        openItemDetail.onClick(anchor)
                        true
                    }
                    R.id.action_mark_returned -> {
                        lifecycleScope.launch {
                            runCatching {
                                RemoteRepository.updateStatus(room.itemId, ItemStatus.RETURNED)
                                RemoteRepository.sendSystemMessage(room.id, "Item marked as Returned")
                            }.onSuccess { sysMsg ->
                                AppRepository.updateItemStatus(room.itemId, ItemStatus.RETURNED)
                                room.itemStatus = ItemStatus.RETURNED
                                appendMessageIfNew(sysMsg)
                                UiHelpers.bindStatusBadge(binding.tvItemStatus, room.itemStatus)
                                Toast.makeText(this@ChatActivity, "Item marked as Returned!", Toast.LENGTH_SHORT).show()
                            }.onFailure {
                                Toast.makeText(this@ChatActivity, "Couldn't update status: ${it.readableMessage()}", Toast.LENGTH_LONG).show()
                            }
                        }
                        true
                    }
                    R.id.action_report_user -> {
                        Toast.makeText(this, "User reported to moderators.", Toast.LENGTH_SHORT).show()
                        true
                    }
                    R.id.action_block_user -> {
                        lifecycleScope.launch {
                            runCatching { RemoteRepository.setRoomArchived(room, true) }
                                .onSuccess {
                                    Toast.makeText(this@ChatActivity, "Conversation archived and user blocked.", Toast.LENGTH_SHORT).show()
                                    finish()
                                }
                                .onFailure {
                                    Toast.makeText(this@ChatActivity, "Couldn't archive chat: ${it.readableMessage()}", Toast.LENGTH_LONG).show()
                                }
                        }
                        true
                    }
                    else -> false
                }
            }
            popup.show()
        }

        binding.chipQuick1.setOnClickListener { sendTextMessage(binding.chipQuick1.text.toString()) }
        binding.chipQuick2.setOnClickListener { sendTextMessage(binding.chipQuick2.text.toString()) }
        binding.chipQuick3.setOnClickListener { sendTextMessage(binding.chipQuick3.text.toString()) }

        binding.btnAttach.setOnClickListener { showAttachSheet() }
        binding.btnRemovePreview.setOnClickListener { clearPhotoPreview() }

        binding.btnSend.setOnClickListener {
            val text = binding.etMessage.text?.toString()?.trim().orEmpty()
            val photoUri = pendingPhotoUri
            sendMessage(text, photoUri, pendingPhotoName)
        }
    }

    private fun loadAndSubscribeMessages() {
        lifecycleScope.launch {
            runCatching { RemoteRepository.loadMessages(room.id) }
                .onSuccess { renderMessages() }
            runCatching { RemoteRepository.markMessagesAsRead(room.id) }
            runCatching {
                realtimeChannel = RemoteRepository.subscribeToRoomMessages(lifecycleScope, room.id) { msg ->
                    runOnUiThread {
                        appendMessageIfNew(msg)
                        val isIncoming = (msg is ChatMessage.Text && !msg.isOutgoing) ||
                            (msg is ChatMessage.Image && !msg.isOutgoing)
                        if (isIncoming) {
                            lifecycleScope.launch { runCatching { RemoteRepository.markMessagesAsRead(room.id) } }
                        }
                    }
                }
            }
        }
    }

    private fun sendTextMessage(text: String) {
        sendMessage(text, null, "photo.jpg")
    }

    private fun sendMessage(text: String, photoUri: String?, photoName: String) {
        if (isSending) return
        val cleanText = text.trim()
        if (photoUri == null && cleanText.isEmpty()) return

        isSending = true
        binding.btnSend.isEnabled = false
        lifecycleScope.launch {
            val result = runCatching {
                if (photoUri != null) {
                    val caption = cleanText.ifBlank { "Photo attachment" }
                    RemoteRepository.sendImageMessage(
                        context = this@ChatActivity,
                        roomId = room.id,
                        imageUri = Uri.parse(photoUri),
                        filename = photoName,
                        caption = caption
                    )
                } else {
                    RemoteRepository.sendTextMessage(room.id, cleanText)
                }
            }
            isSending = false
            binding.btnSend.isEnabled = true

            result.onSuccess { savedMsg ->
                if (photoUri != null) clearPhotoPreview()
                binding.etMessage.setText("")
                appendMessageIfNew(savedMsg)
            }.onFailure {
                Toast.makeText(this@ChatActivity, "Couldn't send message: ${it.readableMessage()}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun appendMessageIfNew(msg: ChatMessage) {
        if (room.messages.none { it.id == msg.id }) {
            room.messages.add(msg)
        }
        room.lastMessage = when (msg) {
            is ChatMessage.Text -> msg.text
            is ChatMessage.Image -> "Photo: ${msg.caption}"
            is ChatMessage.System -> msg.text
        }
        if (msg.time.isNotBlank()) room.lastTime = msg.time
        renderMessages()
    }

    override fun onDestroy() {
        val channelToClose = realtimeChannel
        realtimeChannel = null
        if (channelToClose != null) {
            CoroutineScope(Dispatchers.IO).launch {
                RemoteRepository.unsubscribeChannel(channelToClose)
            }
        }
        super.onDestroy()
    }

    private fun renderMessages() {
        adapter.submitList(room.messages)
        if (room.messages.isNotEmpty()) {
            binding.rvMessages.scrollToPosition(room.messages.lastIndex)
        }
    }

    private fun showAttachSheet() {
        val dialog = BottomSheetDialog(this)
        val b = BottomSheetAttachBinding.inflate(LayoutInflater.from(this))
        dialog.setContentView(b.root)

        b.cardAttachCamera.setOnClickListener {
            dialog.dismiss()
            try {
                cameraLauncher.launch(null)
            } catch (_: Exception) {
                galleryLauncher.launch("image/*")
            }
        }
        b.cardAttachGallery.setOnClickListener {
            dialog.dismiss()
            galleryLauncher.launch("image/*")
        }

        dialog.show()
    }

    private fun showPhotoPreview(uriString: String, filename: String) {
        pendingPhotoUri = uriString
        pendingPhotoName = filename
        binding.tvPreviewName.text = filename
        UiHelpers.loadPhotoOrPlaceholder(binding.ivPreview, uriString)
        binding.groupPhotoPreview.visibility = View.VISIBLE
    }

    private fun clearPhotoPreview() {
        pendingPhotoUri = null
        binding.groupPhotoPreview.visibility = View.GONE
    }

    private fun saveBitmapToCache(bitmap: Bitmap): Uri? {
        return try {
            val file = File(cacheDir, "chat_${System.currentTimeMillis()}.jpg")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
            }
            Uri.fromFile(file)
        } catch (_: Exception) {
            null
        }
    }
}
